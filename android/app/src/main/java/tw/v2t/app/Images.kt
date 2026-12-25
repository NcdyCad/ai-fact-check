package tw.v2t.app

import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File

/** 圖片共用的小工具：照片方向、長截圖怎麼切 */
object Images {
    /** 照片要轉幾度才是正的（手機直拍的照片，檔案裡常是橫的，方向另外記在 EXIF） */
    fun rotation(f: File): Int = runCatching {
        when (ExifInterface(f.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
            else -> 0
        }
    }.getOrDefault(0)

    fun upright(b: Bitmap, deg: Int): Bitmap =
        if (deg == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg.toFloat()) }, true)

    /** 一張長截圖最多切幾張 */
    const val MAX_SLICES = 6

    /**
     * 高超過寬 2.5 倍的長截圖要切成幾段（從上到下，每段的上下邊界）；一般比例的圖回一整段。
     * 前後重疊 6%，字不會剛好切在邊界上。[max]：最多幾段（圖很多時每張少切一點）。
     */
    fun slices(w: Int, h: Int, max: Int = MAX_SLICES): List<IntRange> {
        if (w <= 0 || h <= w * 5 / 2 || h <= 1568 || max <= 1) return listOf(0..h)
        var part = maxOf(w * 8 / 5, 1568)
        var over = part * 6 / 100
        var n = (h - over + part - over - 1) / (part - over)
        if (n > max) { n = max; part = (h / (n - 0.06 * (n - 1))).toInt() + 1; over = part * 6 / 100 }
        if (n <= 1) return listOf(0..h)
        // 平均分配：最後一段不會只剩窄窄一條
        val step = (h - part).toDouble() / (n - 1)
        return (0 until n).map { i -> (step * i).toInt().let { t -> t..minOf(h, t + part) } }
    }
}
