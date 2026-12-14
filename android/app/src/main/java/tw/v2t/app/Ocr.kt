package tw.v2t.app

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.util.concurrent.TimeUnit

/**
 * 畫面文字辨識（Google ML Kit 中文＋英文）：模型內建在 APK 裡，全部在手機上跑，畫面不會上傳，
 * 也不需要 Google Play 服務。挑影片畫面時讀出畫面上的字：有字、有數字的畫面挑得更準，字也一起交給 AI。
 */
object Ocr {
    fun client(): TextRecognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())

    /** 讀一張圖：每一行字和位置（換成 0～1 的比例）；失敗回傳 null。要在背景執行緒呼叫 */
    fun read(rec: TextRecognizer, bmp: Bitmap): List<FrameScore.Line>? = runCatching {
        val t = Tasks.await(rec.process(InputImage.fromBitmap(bmp, 0)), 30, TimeUnit.SECONDS)
        val w = bmp.width.toDouble(); val h = bmp.height.toDouble()
        t.textBlocks.flatMap { it.lines }.mapNotNull { ln ->
            val b = ln.boundingBox ?: return@mapNotNull null
            FrameScore.Line(ln.text, b.top / h, b.bottom / h, b.left / w, b.right / w, ln.confidence.toDouble())
        }
    }.getOrNull()
}
