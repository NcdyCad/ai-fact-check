package tw.v2t.app

import android.content.ContentResolver
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.InputStream

/** 從外面進來的東西（別的 App 分享的圖片、網路下載）先檢查過才用 */
object SafeInput {
    /** 分享進來的一張圖片最多幾 MB */
    const val MAX_IMAGE_MB = 30
    const val MAX_IMAGE_BYTES = MAX_IMAGE_MB * 1024L * 1024L

    /** 超過大小上限 */
    class TooBig : Exception()

    /**
     * 別的 App 分享過來的圖片網址能不能讀：
     * - 只收 content://。file:// 會用本 App 的權限去讀，可能讀到 App 自己的私有檔案（設定、API Key）
     * - 不收本 App 自己的 content provider（同樣的理由）
     * - 有標類型的話一定要是圖片
     */
    fun imageUriOk(c: Context, u: Uri): Boolean {
        if (u.scheme != ContentResolver.SCHEME_CONTENT) return false
        val auth = u.authority ?: return false
        if (auth == c.packageName || auth.startsWith(c.packageName + ".")) return false
        val owner = runCatching { c.packageManager.resolveContentProvider(auth, 0)?.packageName }.getOrNull()
        if (owner == c.packageName) return false
        val type = runCatching { c.contentResolver.getType(u) }.getOrNull()
        return type == null || type.startsWith("image/")
    }

    /** 邊讀邊算大小，超過 max 就停下來、刪掉寫到一半的檔案，丟出 TooBig */
    fun copyLimited(input: InputStream, f: File, max: Long) {
        try {
            input.use { i ->
                f.outputStream().use { o ->
                    val buf = ByteArray(1 shl 16)
                    var total = 0L
                    while (true) {
                        val n = i.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > max) throw TooBig()
                        o.write(buf, 0, n)
                    }
                }
            }
        } catch (e: Exception) {
            f.delete()
            throw e
        }
    }

    /** 檔案的 SHA-256（小寫十六進位），邊讀邊算，不會整個讀進記憶體 */
    fun sha256(f: File): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i ->
            val buf = ByteArray(1 shl 16)
            while (true) { val n = i.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** 檔案真的是解得開的圖片的話，回傳該用的副檔名；不是圖片回傳 null（只讀尺寸，不把整張解開） */
    fun imageExt(f: File): String? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(f.absolutePath, o) }
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        val m = o.outMimeType.orEmpty()
        return when { "png" in m -> "png"; "webp" in m -> "webp"; "gif" in m -> "gif"; else -> "jpg" }
    }
}
