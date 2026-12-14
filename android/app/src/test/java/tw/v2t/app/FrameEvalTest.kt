package tw.v2t.app

import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.math.min

/**
 * 開發用：拿手機傾印的真實影片取樣（androidTest 的 FrameDump）重跑 [FrameScore.choose]，對照人工標記算準確度。
 * 平常跳過；設環境變數 FRAME_EVAL=<傾印資料夾> 才跑，結果寫在 <資料夾>/report.txt。
 * 另外寫 runs.tsv（每個不同影格的時間和分數），給 sheets.py 拼成總覽圖，方便人工標記。
 *
 * 每支影片一個資料夾：meta.json、s_*.gz、k*.jpg（FrameDump 產生）、sub.json3（字幕，可無）、labels.txt（可無）。
 * labels.txt 一行一段：開始秒 結束秒 等級 編號 說明。
 * 等級 A = 該挑（圖表、數據、表格、文件、新聞截圖）；B = 挑了也可以（字卡、標題、地圖）；沒標到的 = 不該挑。
 */
class FrameEvalTest {
    class Label(val a: Double, val b: Double, val grade: Char, val id: String, val note: String)

    class Video(val name: String, val dir: File, val dur: Double, val step: Double, val samples: List<FrameScore.Sample>,
                val keyAt: Map<Double, String>, val ocr: Map<String, List<FrameScore.Line>?>,
                val cues: List<FrameScore.Cue>, val labels: List<Label>?)

    private fun load(dir: File): Video {
        val m = JSONObject(File(dir, "meta.json").readText())
        val arr = m.getJSONArray("samples")
        val samples = ArrayList<FrameScore.Sample>()
        val keyAt = HashMap<Double, String>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (!o.has("s")) continue
            val t = o.getDouble("t")
            DataInputStream(GZIPInputStream(File(dir, o.getString("s")).inputStream()).buffered()).use { inp ->
                val w = inp.readInt(); val h = inp.readInt()
                val px = IntArray(w * h) { inp.readInt() }
                samples.add(FrameScore.Sample(t, FrameScore.look(px, w, h)))
            }
            keyAt[t] = o.getString("k")
        }
        val oo = m.getJSONObject("ocr")
        val ocr = HashMap<String, List<FrameScore.Line>?>()
        for (k in oo.keys()) ocr[k] = if (oo.isNull(k)) null else oo.getJSONArray(k).let { a ->
            (0 until a.length()).map { a.getJSONArray(it) }.map {
                FrameScore.Line(it.getString(0), it.getDouble(1), it.getDouble(2), it.getDouble(3), it.getDouble(4), it.optDouble(5, 1.0))
            }
        }
        val cues = ArrayList<FrameScore.Cue>()
        File(dir, "sub.json3").takeIf { it.exists() }?.let { TextTools.parseSubs(it.name, it.readText(), cues) }
        val labels = File(dir, "labels.txt").takeIf { it.exists() }?.readLines()?.mapNotNull { l ->
            val p = l.trim().split(Regex("\\s+"), limit = 5)
            if (p.size < 4 || l.trim().startsWith("#")) null
            else Label(sec(p[0]), sec(p[1]), p[2][0], p[3], p.getOrElse(4) { "" })
        }
        return Video(dir.name, dir, m.getDouble("dur"), m.getDouble("step"), samples, keyAt, ocr, cues, labels)
    }

    /** 「1:05」或秒數 */
    private fun sec(s: String) = if (':' in s) s.split(':').fold(0.0) { acc, x -> acc * 60 + x.toDouble() } else s.toDouble()

    private val split = System.getenv("FRAME_EVAL_SPLIT")?.toDouble() ?: FrameScore.SPLIT

    private fun run(v: Video, max: Int, useOcr: Boolean, log: (String) -> Unit = {}): List<FrameScore.Pick> {
        val chrome = FrameScore.chrome(v.samples)
        val scenes = FrameScore.scenes(v.samples, v.step, chrome, split)
        val read = if (!useOcr) null else { _: Int, _: Int, sc: FrameScore.Scene ->
            v.keyAt[sc.best]?.takeIf { it in v.ocr }?.let { FrameScore.Read(v.ocr[it]) }
        }
        return FrameScore.choose(scenes, chrome, v.cues, max, v.dur, read, log)
    }

    /** 標記的時間照總覽圖寫（每段第一張、最後一張取樣的秒數，捨去小數） */
    private fun labelOf(v: Video, t: Double) = v.labels?.firstOrNull { t >= it.a && t < it.b + 1 }

    @Test fun eval() {
        val root = System.getenv("FRAME_EVAL")?.let { File(it) }
        assumeTrue(root != null && root.isDirectory)
        val dirs = root!!.listFiles { f -> File(f, "meta.json").exists() }.orEmpty().sortedBy { it.name }
        val only = System.getenv("FRAME_EVAL_ONLY")?.split(',')?.toSet()
        val rep = StringBuilder()
        val tot = HashMap<String, IntArray>()   // 設定 → [A, B, 不該挑, 重複, 該挑的總數(上限內), 挑到的]
        for (d in dirs) {
            if (only != null && d.name !in only) continue
            val v = load(d)
            runs(v)
            rep.append("\n==== ${v.name}  ${"%.0f".format(v.dur)}s  step ${"%.1f".format(v.step)}  字幕 ${v.cues.size} 句  標記 ${v.labels?.size ?: "無"}\n")
            for ((cfg, max, useOcr) in listOf(Triple("ocr4", 4, true), Triple("ocr8", 8, true), Triple("plain4", 4, false))) {
                val dbg = StringBuilder()
                val picks = run(v, max, useOcr) { dbg.append("    | ").append(it).append('\n') }
                val t = tot.getOrPut(cfg) { IntArray(6) }
                val seen = HashSet<String>()
                rep.append("  [$cfg]\n")
                if (cfg == "ocr4" && System.getenv("FRAME_EVAL_DEBUG") == "1") {
                    rep.append(dbg)
                    val chrome = FrameScore.chrome(v.samples)
                    val scenes = FrameScore.scenes(v.samples, v.step, chrome, split)
                    val cands = FrameScore.candidates(scenes, v.cues, FrameScore.candidateCount(max), v.dur)
                    if (System.getenv("FRAME_EVAL_SCENES") == "1") rep.append("    場景：" + scenes.joinToString(" ") {
                        "${FrameScore.mmss(it.start.toInt())}-${FrameScore.mmss(it.end.toInt())}@${FrameScore.mmss(it.best.toInt())}=${"%.2f".format(it.score)}${if (it in cands) "*" else ""}"
                    } + "\n")
                    for (sc in cands) {
                        val l = sc.look
                        rep.append("    # ${FrameScore.mmss(sc.best.toInt())} ${labelOf(v, sc.best)?.let { it.grade + it.id } ?: "-"} " +
                            "score=${"%.2f".format(sc.score)} g=${"%.2f".format(l.graphic)} colors=${l.colors} " +
                            "edges=${"%.3f".format(l.edges)} skin=${"%.2f".format(l.skin)} dense=${java.lang.Long.bitCount(l.dense and chrome.inv())}\n")
                    }
                }
                for (p in picks) {
                    val lb = labelOf(v, p.t)
                    val g = lb?.grade ?: 'X'
                    val dup = lb != null && !seen.add(lb.id)
                    if (v.labels != null) when { dup -> t[3]++; g == 'A' -> t[0]++; g == 'B' -> t[1]++; else -> t[2]++ }
                    rep.append("    ${FrameScore.mmss(p.t.toInt()).padStart(5)} ${if (dup) "dup" else g.toString().padEnd(3)} " +
                        "${"%.2f".format(p.score)} ${lb?.id ?: "-"}  畫面「${p.text.take(50)}」\n")
                }
                v.labels?.let { ls ->
                    val ids = ls.filter { it.grade == 'A' }.map { it.id }.toSet()
                    val got = picks.mapNotNull { labelOf(v, it.t) }.filter { it.grade == 'A' }.map { it.id }.toSet()
                    t[4] += min(max, ids.size); t[5] += got.size
                    rep.append("    → 該挑的 ${ids.size} 個，挑到 ${got.size}（上限 ${min(max, ids.size)}）\n")
                }
            }
        }
        rep.append("\n==== 總計（只算有標記的影片；A 該挑、B 可以、X 不該挑、dup 重複；召回 = 挑到的該挑項目 ÷ 上限內該挑的數量）\n")
        for ((cfg, t) in tot.toSortedMap()) {
            val n = t[0] + t[1] + t[2] + t[3]
            rep.append("  $cfg: 挑 $n 張，A ${t[0]}、B ${t[1]}、X ${t[2]}、dup ${t[3]}；" +
                "不該挑的比例 ${if (n == 0) "-" else "%.0f%%".format(100.0 * (t[2] + t[3]) / n)}；" +
                "召回 ${t[5]}/${t[4]}${if (t[4] == 0) "" else "（%.0f%%）".format(100.0 * t[5] / t[4])}\n")
        }
        File(root, "report.txt").writeText(rep.toString())
    }

    /** 每個不同的影格（連續出現的合成一段）：時間範圍、分數、標記，給 sheets.py 拼總覽圖 */
    private fun runs(v: Video) {
        val chrome = FrameScore.chrome(v.samples)
        val sb = StringBuilder()
        var key = ""; var a = 0.0; var b = 0.0; var best = 0.0
        fun flush() {
            if (key.isEmpty()) return
            val lb = labelOf(v, (a + b) / 2)
            sb.append("$key\t$a\t$b\t${"%.2f".format(best)}\t${lb?.let { "${it.grade}${it.id}" } ?: ""}\n")
        }
        for (s in v.samples) {
            val k = v.keyAt[s.t] ?: continue
            val sc = FrameScore.score(s.look, chrome)
            if (k == key) { b = s.t; best = maxOf(best, sc) } else { flush(); key = k; a = s.t; b = s.t; best = sc }
        }
        flush()
        File(v.dir, "runs.tsv").writeText(sb.toString())
    }
}
