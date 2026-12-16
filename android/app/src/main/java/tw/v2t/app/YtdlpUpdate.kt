package tw.v2t.app

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 更新 yt-dlp：從 yt-dlp 官方 GitHub 的最新版下載，和同一版公布的 SHA2-256SUMS 比對一致才換上去。
 * （下載核心函式庫內建的更新不比對雜湊，所以自己做；裝的位置、記版本的方式和函式庫一樣，函式庫照樣讀得到。）
 */
object YtdlpUpdate {
    const val API = "https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest"
    /** 檔案只能從這裡下載（官方 release），不接受其他網址 */
    const val DL_PREFIX = "https://github.com/yt-dlp/yt-dlp/releases/download/"
    private const val BIN = "yt-dlp"
    private const val SUMS = "SHA2-256SUMS"
    /** yt-dlp 目前約 3MB，超過這個大小就當作不對、不下載 */
    private const val MAX_BIN = 50L * 1024 * 1024

    class BadChecksum : Exception("checksum mismatch")

    /** 最新版的資訊 */
    data class Release(val tag: String, val name: String, val bin: String, val sums: String)

    /** 從 GitHub API 的回應找出版本和兩個檔案的網址；網址不是官方 release 的就不用 */
    fun parseRelease(json: String): Release {
        val j = JSONObject(json)
        val assets = j.getJSONArray("assets")
        fun url(name: String): String {
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name") == name) {
                    val u = a.optString("browser_download_url")
                    if (!u.startsWith(DL_PREFIX)) throw Exception("unexpected download url")
                    return u
                }
            }
            throw Exception("$name not found in release")
        }
        val tag = j.getString("tag_name")
        return Release(tag, j.optString("name", tag), url(BIN), url(SUMS))
    }

    /** 從 SHA2-256SUMS 找出某個檔案的雜湊（格式：「雜湊  檔名」一行一個） */
    fun hashFor(sums: String, name: String = BIN): String? = sums.lineSequence()
        .map { it.trim().split(Regex("\\s+"), limit = 2) }
        .firstOrNull { it.size == 2 && it[1].removePrefix("*") == name && it[0].matches(Regex("[0-9a-fA-F]{64}")) }
        ?.get(0)?.lowercase()

    /** 回傳 true＝更新了、false＝已經是最新版。不比對成功就丟例外，原本的 yt-dlp 不動 */
    fun run(c: Context): Boolean {
        val app = c.applicationContext
        val rel = parseRelease(String(get(API, 1_000_000), Charsets.UTF_8))
        val prefs = app.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE)
        if (prefs.getString("dlpVersion", null) == rel.tag) return false

        val want = hashFor(String(get(rel.sums, 64_000), Charsets.UTF_8)) ?: throw Exception("$BIN not in $SUMS")
        val dir = File(app.noBackupFilesDir, "youtubedl-android/yt-dlp")
        val tmp = File(dir.parentFile, "yt-dlp.new")
        try {
            open(rel.bin).let { conn -> conn.inputStream.use { SafeInput.copyLimited(it, tmp, MAX_BIN) }; conn.disconnect() }
            if (SafeInput.sha256(tmp) != want) throw BadChecksum()
            // 比對過了才換：和函式庫一樣把整個資料夾清掉再放新檔
            dir.deleteRecursively(); dir.mkdirs()
            if (!tmp.renameTo(File(dir, BIN))) throw Exception("cannot save (storage full?)")
        } finally { tmp.delete() }
        YoutubeDL.getInstance().init_ytdlp(app, dir)
        prefs.edit().putString("dlpVersion", rel.tag).putString("dlpVersionName", rel.name).apply()
        return true
    }

    /** 讀小檔案（版本資訊、雜湊清單），有大小上限 */
    private fun get(url: String, max: Long): ByteArray {
        val conn = open(url)
        return try { Net.readLimited(conn.inputStream, max) } finally { conn.disconnect() }
    }

    /** 自己跟著轉址（GitHub 下載會轉到它的檔案伺服器），但只接受 https */
    private fun open(url0: String): HttpURLConnection {
        var url = url0
        repeat(6) {
            if (!url.startsWith("https://")) throw InsecureUrl(url)
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20_000; conn.readTimeout = 60_000
            conn.setRequestProperty("User-Agent", "AIFactCheck-App")
            val code = conn.responseCode
            if (code in 300..399) {
                url = URL(URL(url), conn.getHeaderField("Location") ?: throw Exception("HTTP $code")).toString()
                conn.disconnect(); return@repeat
            }
            if (code != 200) { conn.disconnect(); throw Exception("HTTP $code") }
            return conn
        }
        throw Exception("too many redirects")
    }
}
