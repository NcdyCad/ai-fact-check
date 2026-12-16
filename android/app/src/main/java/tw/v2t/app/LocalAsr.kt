package tw.v2t.app

import android.content.Context
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineOmnilingualAsrCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * 可以另外下載的本地辨識模型（用 sherpa-onnx 在手機上跑，不用網路、不用帳號）。
 * SENSEVOICE：阿里巴巴 FunAudioLLM，中英日韓粵，有標點、最快最準。
 *   用 2024-07-17 版：2025-09-09 版在這個 sherpa-onnx 版本上語言判斷和標點都會壞掉（實測）。
 * OMNI：Meta Omnilingual ASR 300M（Apache-2.0），1600 多種語言（法、泰、越、孟加拉…），沒有標點。
 *   實測比 Whisper small 快 3 倍，泰文、孟加拉文也不會卡在重複字。
 */
enum class LocalModel(val dirName: String, private val repo: String, val rev: String, val files: List<ModelFile>) {
    SENSEVOICE("sensevoice", "csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17", "2365baeacb507f821a0c8120fcee3d484dba7a07",
        listOf(ModelFile("model.int8.onnx", 239_233_841L, "c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51"),
            ModelFile("tokens.txt", 315_894L, "f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc"))),
    OMNI("omni", "csukuangfj/sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-int8-2025-11-12", "6abf1ece20cd2308bdb7d13cd78ec1c44fa4c094",
        listOf(ModelFile("model.int8.onnx", 365_352_120L, "e7c4e54ee4c4c47829cc6667d5d00ed8ea7bef1dcfeef0fce766f77752a2726c"),
            ModelFile("tokens.txt", 86_423L, "a7a044c52cb29cbe8b0dc1953e92cefd4ca16b0ed968177b6beab21f9a7d0b31")));

    val total = files.sumOf { it.size }
    /** 固定在某個版本（commit），上游之後改了檔案也不會下載到不一樣的東西 */
    fun url(name: String) = "https://huggingface.co/$repo/resolve/$rev/$name"
}

/**
 * 模型裡的一個檔案：檔名、大小、SHA-256。
 * 雜湊是 Hugging Face 上那個版本的 LFS 紀錄；tokens.txt 不是 LFS，是下載後自己算的（git blob 雜湊和 HF 上的一致）。
 */
data class ModelFile(val name: String, val size: Long, val sha256: String)

object LocalAsr {

    private fun dir(c: Context, m: LocalModel) = File(c.filesDir, m.dirName)

    fun isReady(c: Context, m: LocalModel) = m.files.all { (n, s) -> File(dir(c, m), n).length() == s }
    fun anyReady(c: Context) = LocalModel.entries.any { isReady(c, it) }

    /** 檔案已經和公布的雜湊比對過的記號（換版本時檔名跟著換） */
    private fun okMark(c: Context, m: LocalModel) = File(dir(c, m), ".ok-" + m.rev.take(12))

    /** 檔案的雜湊不對（壞掉或被換掉），已經刪掉，要重新下載 */
    class BadModel : Exception("model checksum mismatch")

    /**
     * 用之前確認模型檔和公布的雜湊一樣。舊版下載的檔案沒比對過，第一次用時比對一次（多花幾秒），
     * 通過就留下記號、之後不再重算；不一樣就整個刪掉、不拿來用。
     */
    private fun verified(c: Context, m: LocalModel, log: (String) -> Unit): Boolean {
        if (!isReady(c, m)) return false
        if (okMark(c, m).exists()) return true
        val t = System.currentTimeMillis()
        if (m.files.all { SafeInput.sha256(File(dir(c, m), it.name)) == it.sha256 }) {
            okMark(c, m).createNewFile()
            log("本地模型 ${m.name} 檔案比對雜湊通過：${System.currentTimeMillis() - t}ms")
            return true
        }
        log("本地模型 ${m.name} 檔案雜湊不對，已刪除")
        dir(c, m).deleteRecursively()
        return false
    }

    // ───── 下載（可以暫停、下次接著下載；兩個模型可以同時下載） ─────

    private val downloading = HashSet<LocalModel>()
    private val stop = HashSet<LocalModel>()
    private val errors = HashMap<LocalModel, String>()
    /** 設定頁登記的更新函式（在背景執行緒呼叫） */
    @Volatile var listener: (() -> Unit)? = null

    fun isDownloading(m: LocalModel) = synchronized(this) { m in downloading }
    fun error(m: LocalModel) = synchronized(this) { errors[m] }

    private class Stopped : Exception()

    fun downloadedBytes(c: Context, m: LocalModel) = m.files.sumOf { (n, s) ->
        val done = File(dir(c, m), n)
        if (done.length() == s) s else File(dir(c, m), "$n.part").length()
    }

    fun startDownload(c: Context, m: LocalModel) {
        synchronized(this) {
            if (m in downloading) return
            downloading.add(m); stop.remove(m); errors.remove(m)
        }
        val app = c.applicationContext
        listener?.invoke()
        Thread {
            try {
                val d = dir(app, m).apply { mkdirs() }
                d.listFiles()?.forEach { f -> if (m.files.none { f.name == it.name || f.name == it.name + ".part" }) f.delete() }
                var allChecked = true   // 這次每個檔案都比對過雜湊
                for ((n, size, sha) in m.files) {
                    val out = File(d, n)
                    if (out.length() == size) { allChecked = false; continue }
                    val part = File(d, "$n.part")
                    // 上次下載到一半的檔案比應有的大小還大：壞掉了，重新下載
                    if (part.length() > size) part.delete()
                    fetch(m, m.url(n), part, size)
                    if (part.length() != size) { part.delete(); throw Exception("size mismatch") }
                    // 和公布的雜湊不一樣（下載壞掉或被換掉）：刪掉，不拿來用
                    if (!SafeInput.sha256(part).equals(sha, true)) { part.delete(); throw Exception("checksum mismatch") }
                    out.delete()
                    if (!part.renameTo(out)) throw Exception("cannot save (storage full?)")
                }
                if (allChecked) okMark(app, m).createNewFile()
            } catch (_: Stopped) {
            } catch (e: Exception) {
                synchronized(this) { errors[m] = e.message ?: e.javaClass.simpleName }
            } finally {
                synchronized(this) { downloading.remove(m) }
                listener?.invoke()
            }
        }.start()
    }

    fun pauseDownload(m: LocalModel) { synchronized(this) { stop.add(m) } }

    fun delete(c: Context, m: LocalModel) { if (!isDownloading(m)) dir(c, m).deleteRecursively() }

    /** 下載到 part（可以續傳）；超過應有的大小 max 就停下來、刪掉，不會一直寫到手機滿 */
    private fun fetch(m: LocalModel, url0: String, part: File, max: Long) {
        var have = part.length()
        var url = url0
        var c: HttpURLConnection
        var hops = 0
        while (true) {  // 自己處理轉址，續傳用的 Range 才不會掉
            if (!url.startsWith("https://")) throw InsecureUrl(url)
            c = URL(url).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 30_000; c.readTimeout = 60_000
            c.setRequestProperty("User-Agent", "AIFactCheck-App")
            if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
            val code = c.responseCode
            if (code in 300..399 && hops++ < 8) {
                url = URL(URL(url), c.getHeaderField("Location")).toString(); c.disconnect(); continue
            }
            if (code == 416) { part.delete(); have = 0; c.disconnect(); url = url0; hops = 0; continue }
            if (code != 200 && code != 206) throw Exception("HTTP $code")
            if (code == 200) have = 0
            break
        }
        var last = 0L
        FileOutputStream(part, have > 0).use { o ->
            c.inputStream.use { i ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    if (synchronized(this) { m in stop }) throw Stopped()
                    val n = i.read(buf)
                    if (n < 0) break
                    have += n
                    if (have > max) { o.close(); part.delete(); throw Exception("size mismatch") }
                    o.write(buf, 0, n)
                    val now = System.currentTimeMillis()
                    if (now - last > 400) { last = now; listener?.invoke() }
                }
            }
        }
    }

    // ───── 辨識 ─────

    /** engine：實際用的模型；weak：疑似本地模型不支援的語言（只有 SenseVoice、又沒有多國語言模型時） */
    /** segs：每一塊辨識結果的開始秒數和文字（挑影片畫面時對照旁白用） */
    data class Result(val text: String, val engine: LocalModel, val langs: Map<String, Int>, val weak: Boolean,
                      val segs: List<FrameScore.Cue> = emptyList())

    private fun recognizer(c: Context, m: LocalModel, threads: Int): OfflineRecognizer {
        val d = dir(c, m)
        val model = File(d, "model.int8.onnx").absolutePath
        val tokens = File(d, "tokens.txt").absolutePath
        val mc = when (m) {
            LocalModel.SENSEVOICE -> OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(model = model, language = "auto", useInverseTextNormalization = true),
                tokens = tokens, numThreads = threads, debug = false, provider = "cpu")
            LocalModel.OMNI -> OfflineModelConfig(
                omnilingual = OfflineOmnilingualAsrCtcModelConfig(model = model),
                tokens = tokens, numThreads = threads, debug = false, provider = "cpu")
        }
        return OfflineRecognizer(null, OfflineRecognizerConfig(featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80), modelConfig = mc))
    }

    /**
     * SenseVoice 遇到不支援的語言（法文、泰文…）不會報錯，而是只吐出幾個字或亂碼韓文。
     * 判斷方法：這段有人聲，但每秒辨識出的字數少得不合理。
     * 回傳 true＝正常、false＝可疑、null＝看不出來（沒有人聲的片段）。
     */
    fun svLooksRight(text: String, lang: String, event: String, activeSec: Double): Boolean? {
        if (activeSec < 2.0) return null
        val letters = text.count { it.isLetterOrDigit() }
        val speech = event.contains("Speech", true)
        if (!speech && (lang.contains("nospeech") || lang.isEmpty())) return null
        val rate = letters / activeSec
        val need = if (lang.contains("en")) 3.0 else 1.0
        return rate >= need
    }

    /**
     * 把 16kHz 單聲道 WAV 轉成文字。每 15～25 秒切一段（切在最安靜的地方）。
     * 有 SenseVoice 時先用它聽前幾段；看起來是它不支援的語言、而且有多國語言模型，就整部改用多國語言模型。
     * 不用人聲偵測（VAD）：實測背景很吵時 VAD 會把開頭的人聲整段漏掉。
     */
    /** SenseVoice 聽得懂的語言（其他語言要用多國語言模型） */
    val SV_LANGS = setOf("zh", "en", "ja", "ko", "yue")

    /** hint：影片自己標示的語言（兩碼）。知道是 SenseVoice 不懂的語言、又有多國語言模型時，直接用多國語言模型，不用先試聽 */
    fun transcribe(c: Context, wav: File, hint: String?, progress: (Int) -> Unit, cancelled: () -> Boolean, log: (String) -> Unit): Result {
        val had = anyReady(c)
        val sv = verified(c, LocalModel.SENSEVOICE, log)
        val om = verified(c, LocalModel.OMNI, log)
        if (!sv && !om) throw if (had) BadModel() else IllegalStateException("no local model")
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        val t0 = System.currentTimeMillis()
        val skipSv = om && hint != null && hint !in SV_LANGS
        if (skipSv) log("影片標示的語言 $hint 不是 SenseVoice 支援的，直接用多國語言模型")
        var engine = if (sv && !skipSv) LocalModel.SENSEVOICE else LocalModel.OMNI
        var rec = recognizer(c, engine, threads)
        log("本地模型 ${engine.name} 載入：${System.currentTimeMillis() - t0}ms，$threads 執行緒（兩個模型都有：${sv && om}）")
        val sr = 16000
        val max = 25 * sr; val min = 15 * sr; val frame = sr / 5
        val out = ArrayList<String>()
        val starts = ArrayList<Double>()   // out 每一塊的開始秒數
        var done = 0L   // pend[0] 是整段音訊的第幾個取樣
        val langs = LinkedHashMap<String, Int>()
        var chunks = 0; var skipped = 0
        // 判斷語言用：前幾段有聲音的片段（音訊、在 out 裡的位置）
        var deciding = engine == LocalModel.SENSEVOICE
        val probes = ArrayList<Pair<FloatArray, Int>>()
        var good = 0; var bad = 0
        var weak = false

        fun run(a: FloatArray): Triple<String, String, String> {
            val s = rec.createStream()
            try {
                s.acceptWaveform(a, sr)
                rec.decode(s)
                val r = rec.getResult(s)
                return Triple(r.text.trim(), r.lang.trim('<', '|', '>'), r.event.trim('<', '|', '>'))
            } finally { s.release() }
        }

        fun decide() {
            deciding = false
            log("語言判斷：正常 $good 段、可疑 $bad 段")
            if (bad == 0 || bad <= good) { probes.clear(); return }
            if (!om) { weak = true; probes.clear(); log("⚠️ 疑似 SenseVoice 不支援的語言，又沒有多國語言模型"); return }
            log("疑似 SenseVoice 不支援的語言，改用多國語言模型重聽")
            rec.release()
            engine = LocalModel.OMNI
            rec = recognizer(c, engine, threads)
            langs.clear()
            for ((a, idx) in probes) out[idx] = run(a).first
            probes.clear()
        }

        try {
            WavStream(wav).use { w ->
                if (w.sampleRate != sr) throw Exception("sample rate ${w.sampleRate}")
                log("音訊：${w.totalSamples / sr} 秒")
                val pend = FloatArray(max + sr * 5)
                var n = 0
                var read = 0L
                fun decode(len: Int) {
                    if (len < sr * 3 / 10 || Chunker.rms(pend, 0, len) < 0.003) { skipped++; return }   // 太短或幾乎沒聲音
                    chunks++
                    val a = pend.copyOf(len)
                    val (t, l, e) = run(a)
                    out.add(t); starts.add(done.toDouble() / sr)
                    if (engine == LocalModel.SENSEVOICE && t.isNotEmpty()) langs.merge(l, 1, Int::plus)
                    if (deciding) {
                        val active = Chunker.activeSeconds(a, sr)
                        when (svLooksRight(t, l, e, active)) { true -> good++; false -> bad++; null -> {} }
                        log("試聽第 $chunks 段：$l/$e，有聲 ${"%.1f".format(active)}s，${t.length} 字「${t.take(30)}」")
                        probes.add(a to out.size - 1)
                        if (probes.size >= 4 || good + bad >= 3) decide()
                    }
                }
                while (true) {
                    if (cancelled()) throw InterruptedException("cancelled")
                    val got = w.read(pend, n, pend.size - n)
                    n += got
                    read += got
                    while (n > max || (got == 0 && n > 0)) {
                        val cut = if (n > max) Chunker.findCut(pend, min, max, frame) else n
                        decode(cut)
                        System.arraycopy(pend, cut, pend, 0, n - cut)
                        n -= cut
                        done += cut
                        if (cancelled()) throw InterruptedException("cancelled")
                        progress(if (w.totalSamples > 0) ((read - n) * 100 / w.totalSamples).toInt() else 0)
                    }
                    if (got == 0) break
                }
                if (deciding) decide()
            }
        } finally {
            rec.release()
        }
        log("本地辨識完成（${engine.name}）：${(System.currentTimeMillis() - t0) / 1000.0}s，辨識 $chunks 段、跳過 $skipped 段安靜的，語言 $langs")
        val segs = out.indices.filter { out[it].isNotBlank() }.map { FrameScore.Cue(starts[it], out[it]) }
        return Result(out.filter { it.isNotBlank() }.joinToString("\n"), engine, langs, weak, segs)
    }
}
