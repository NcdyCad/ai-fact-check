package tw.v2t.app

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import java.io.File

/**
 * 從下載好的影片檔抽畫面：每隔幾秒取一張小縮圖打分數，挑法都在 [FrameScore.choose]，這裡只負責讀影片、存檔。
 * 只取關鍵影格（OPTION_CLOSEST_SYNC）：快很多，時間差個一兩秒不影響。
 * 有畫面文字辨識（[Ocr]）的話：候選畫面取原尺寸讀字，字也一起交給 AI。
 */
object FrameGrab {
    /** text：畫面上讀到的字（有開文字辨識才有） */
    data class Frame(val path: String, val sec: Int, val said: String, val text: String = "")

    /** 送給 AI 的圖片最長邊（和 [AiClient.encodeImage] 一樣） */
    private const val MAX_SIDE = 1568

    fun run(video: File, outDir: File, durHint: Double, cues: List<FrameScore.Cue>, max: Int,
            progress: (Int) -> Unit, cancelled: () -> Boolean, log: (String) -> Unit,
            ocr: ((Bitmap) -> List<FrameScore.Line>?)? = null, reading: (Int, Int) -> Unit = { _, _ -> }): List<Frame> {
        val mmr = MediaMetadataRetriever()
        val files = HashMap<Double, File>()   // 讀過字的候選畫面（原尺寸），挑中的直接改名
        try {
            mmr.setDataSource(video.absolutePath)
            val ms = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val dur = if (ms > 0) ms / 1000.0 else durHint
            if (dur <= 0) { log("影片畫面：讀不到影片長度"); return emptyList() }
            val step = FrameScore.step(dur)
            val times = FrameScore.times(dur)
            val t0 = System.currentTimeMillis()
            val samples = ArrayList<FrameScore.Sample>(times.size)
            for ((i, t) in times.withIndex()) {
                if (cancelled()) throw InterruptedException("cancelled")
                val bmp = small(mmr, t) ?: continue
                try {
                    samples.add(FrameScore.Sample(t, FrameScore.look(pixels(bmp), bmp.width, bmp.height)))
                } finally { bmp.recycle() }
                if (i % 5 == 0) progress(i * 100 / times.size)
            }
            val chrome = FrameScore.chrome(samples)
            val scenes = FrameScore.scenes(samples, step, chrome)
            log("影片畫面：${"%.0f".format(dur)}s，每 ${"%.1f".format(step)}s 取一張，取到 ${samples.size}/${times.size} 張，" +
                "${scenes.size} 個場景，固定外框 ${java.lang.Long.bitCount(chrome)} 格，" +
                "分數夠的 ${scenes.count { it.score >= FrameScore.MIN_SCORE }} 個，${(System.currentTimeMillis() - t0) / 1000.0}s")
            for (sc in scenes.sortedByDescending { it.score }.take(8))
                log("  場景 ${FrameScore.mmss(sc.start.toInt())}～${FrameScore.mmss(sc.end.toInt())} 分數 ${"%.2f".format(sc.score)}" +
                    "（文字格 ${java.lang.Long.bitCount(sc.look.dense and chrome.inv())}，整張 ${"%.2f".format(sc.look.graphic)}）")
            val stamp = System.currentTimeMillis()
            val read = ocr?.let { o ->
                { k: Int, n: Int, sc: FrameScore.Scene ->
                    if (cancelled()) throw InterruptedException("cancelled")
                    reading(k, n)
                    runCatching { big(mmr, sc.best) }.getOrNull()?.let { b ->
                        try {
                            val lines = o(b)
                            val f = File(outDir, "cand_${stamp}_$k.jpg")
                            if (runCatching { save(b, f) }.getOrDefault(false)) files[sc.best] = f
                            FrameScore.Read(lines)
                        } finally { b.recycle() }
                    }
                }
            }
            val picks = FrameScore.choose(scenes, chrome, cues, max, dur, read, log)
            return picks.mapIndexedNotNull { k, p ->
                if (cancelled()) throw InterruptedException("cancelled")
                val f = File(outDir, "frame_${stamp}_${k + 1}.jpg")
                val ok = files.remove(p.t)?.renameTo(f) == true ||
                    runCatching { big(mmr, p.t)?.let { b -> try { save(b, f) } finally { b.recycle() } } ?: false }
                        .getOrElse { log("存畫面失敗：${it.message}"); false }
                log("  挑中 ${FrameScore.mmss(p.t.toInt())}，分數 ${"%.2f".format(p.score)}" +
                    (if (p.text.isEmpty()) "" else "，畫面「${p.text.take(30)}」") + "，旁白「${p.said.take(30)}」" +
                    if (ok) "" else "（存檔失敗）")
                if (ok) Frame(f.absolutePath, p.t.toInt(), p.said, p.text) else null
            }
        } finally {
            files.values.forEach { it.delete() }   // 沒挑中的候選
            runCatching { mmr.release() }
        }
    }

    internal fun pixels(b: Bitmap): IntArray =
        IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    /** 小縮圖（長邊 320，看得出資訊框裡的字）：只用來打分數 */
    internal fun small(mmr: MediaMetadataRetriever, t: Double): Bitmap? = runCatching {
        val us = (t * 1_000_000).toLong()
        if (Build.VERSION.SDK_INT >= 27)
            mmr.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 320)
        else mmr.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { scale(it, 320) }
    }.getOrNull()

    /** 原尺寸（最長邊 [MAX_SIDE]）：存檔、讀字用 */
    internal fun big(mmr: MediaMetadataRetriever, t: Double): Bitmap? =
        mmr.getFrameAtTime((t * 1_000_000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { scale(it, MAX_SIDE) }

    private fun scale(b: Bitmap, side: Int): Bitmap {
        val big = maxOf(b.width, b.height)
        if (big <= side) return b
        val r = side.toDouble() / big
        val s = Bitmap.createScaledBitmap(b, (b.width * r).toInt().coerceAtLeast(1), (b.height * r).toInt().coerceAtLeast(1), true)
        if (s !== b) b.recycle()
        return s
    }

    /** 存成 JPEG（不回收 [b]，呼叫的人自己回收） */
    internal fun save(b: Bitmap, f: File, q: Int = 90): Boolean {
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, q, it) }
        return f.length() > 0
    }
}
