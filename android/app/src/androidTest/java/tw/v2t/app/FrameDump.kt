package tw.v2t.app

import android.app.Activity
import android.app.Instrumentation
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Bundle
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 開發用（不在 App 裡）：調「也查影片畫面」的準確度。
 * 照 App 的方式取樣（[FrameGrab.small]、[FrameGrab.big]），把每張縮圖、原尺寸畫面和 ML Kit 讀到的字存下來，
 * 拿到電腦上用 FrameEvalTest 重跑 [FrameScore.choose]，不用每改一次門檻就重跑手機。
 *
 * 影片放在 /sdcard/Android/data/tw.v2t.app/files/eval/（*.mp4），然後
 * adb shell am instrument -w tw.v2t.app.test/tw.v2t.app.FrameDump
 * 每支影片的結果在 eval/<檔名>/（已經有 meta.json 的跳過）。
 *
 * 加 -e run <檔名,檔名>：改成照 App 的完整流程（[FrameGrab.run]，含文字辨識）挑畫面，印出除錯紀錄和花的時間。
 */
class FrameDump : Instrumentation() {
    private var only: List<String>? = null

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        only = arguments?.getString("run")?.split(',')
        start()
    }

    override fun onStart() {
        super.onStart()
        val res = Bundle()
        try {
            // 資料夾要由 App 自己建：adb 建的 App 讀不到
            val dir = File(targetContext.getExternalFilesDir(null), "eval").apply { mkdirs() }
            only?.let { names ->
                for (n in names) runLikeApp(File(dir, "$n.mp4"))
                res.putString(REPORT_KEY_STREAMRESULT, "OK\n")
                finish(Activity.RESULT_OK, res)
                return
            }
            val rec = Ocr.client()
            try {
                for (v in dir.listFiles { f -> f.name.endsWith(".mp4") }.orEmpty().sortedBy { it.name }) {
                    val out = File(dir, v.nameWithoutExtension)
                    if (File(out, "meta.json").exists()) continue
                    out.mkdirs()
                    val t0 = System.currentTimeMillis()
                    val n = dump(v, out) { Ocr.read(rec, it) }
                    status("${v.name}: $n frames, ${(System.currentTimeMillis() - t0) / 1000}s")
                }
            } finally { rec.close() }
            res.putString(REPORT_KEY_STREAMRESULT, "OK\n")
            finish(Activity.RESULT_OK, res)
        } catch (e: Throwable) {
            res.putString(REPORT_KEY_STREAMRESULT, "FAIL $e\n${e.stackTraceToString().take(2000)}\n")
            finish(Activity.RESULT_CANCELED, res)
        }
    }

    /** 跟 App 一樣的呼叫（MainActivity.grabFrames），只是影片已經在手機上、沒有字幕時間 */
    private fun runLikeApp(v: File) {
        val out = File(targetContext.cacheDir, "e2e").apply { deleteRecursively(); mkdirs() }
        val rec = Ocr.client()
        val t0 = System.currentTimeMillis()
        val fr = try {
            FrameGrab.run(v, out, 0.0, emptyList(), 4, {}, { false }, { status("  $it") },
                ocr = { b -> Ocr.read(rec, b) })
        } finally { rec.close() }
        status("${v.name}: 挑了 ${fr.size} 張，共 ${(System.currentTimeMillis() - t0) / 1000.0}s，" +
            fr.joinToString("；") { "${FrameScore.mmss(it.sec)}「${it.text.take(30)}」" + if (File(it.path).length() > 0) "" else "（檔案空的）" })
        status("  留下的檔案：${out.listFiles()?.size}")
    }

    private fun status(s: String) = sendStatus(0, Bundle().apply { putString(REPORT_KEY_STREAMRESULT, s + "\n") })

    /** 一支影片：s_<i>.gz 縮圖的原始像素（和手機上打分數用的一樣）；每個不同的影格一張 <key>.jpg 和讀到的字 */
    private fun dump(v: File, out: File, ocr: (Bitmap) -> List<FrameScore.Line>?): Int {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(v.absolutePath)
            val dur = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
            val samples = JSONArray()
            val reads = JSONObject()
            val keys = HashMap<Int, String>()
            var msSmall = 0L; var msBig = 0L; var msOcr = 0L
            for ((i, t) in FrameScore.times(dur).withIndex()) {
                var a = System.currentTimeMillis()
                val b = FrameGrab.small(mmr, t)
                msSmall += System.currentTimeMillis() - a
                if (b == null) { samples.put(JSONObject().put("t", t)); continue }
                try {
                    val h = FrameGrab.pixels(b).contentHashCode()
                    // 縮圖存原始像素（gzip）：電腦上的單元測試沒有圖片解碼器
                    java.io.DataOutputStream(java.util.zip.GZIPOutputStream(File(out, "s_$i.gz").outputStream()).buffered()).use { o ->
                        o.writeInt(b.width); o.writeInt(b.height)
                        for (c in FrameGrab.pixels(b)) o.writeInt(c)
                    }
                    val key = keys.getOrPut(h) {
                        val k = "k$i"
                        a = System.currentTimeMillis()
                        val big = FrameGrab.big(mmr, t)
                        msBig += System.currentTimeMillis() - a
                        if (big != null) try {
                            FrameGrab.save(big, File(out, "$k.jpg"), 85)
                            a = System.currentTimeMillis()
                            val lines = ocr(big)
                            msOcr += System.currentTimeMillis() - a
                            reads.put(k, lines?.let { ls ->
                                JSONArray(ls.map { JSONArray().put(it.text).put(it.top).put(it.bottom).put(it.left).put(it.right).put(it.conf) })
                            } ?: JSONObject.NULL)
                        } finally { big.recycle() }
                        k
                    }
                    samples.put(JSONObject().put("t", t).put("s", "s_$i.gz").put("k", key).put("w", b.width).put("h", b.height))
                } finally { b.recycle() }
            }
            File(out, "meta.json").writeText(JSONObject().put("dur", dur).put("step", FrameScore.step(dur))
                .put("samples", samples).put("ocr", reads)
                .put("ms", JSONObject().put("small", msSmall).put("big", msBig).put("ocr", msOcr).put("unique", keys.size))
                .toString())
            return keys.size
        } finally {
            runCatching { mmr.release() }
        }
    }
}
