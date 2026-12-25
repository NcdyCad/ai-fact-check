package tw.v2t.app

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * 更新 yt-dlp（1.0.4 起）。下載核心函式庫內建的更新不做任何檢查，所以自己做，一關一關過了才換上去：
 * 1. 只從 yt-dlp 官方 GitHub 的 release 下載
 * 2. SHA2-256SUMS 要有 yt-dlp 官方的 GPG 簽章，公鑰固定寫在 App 裡（[KEY_FPR]）
 * 3. 下載的 yt-dlp 要和簽過的 SHA2-256SUMS 一致
 * 4. 不降級：只裝比現在、也比曾經裝過的版本還新的
 * 5. 發布滿 [MIN_AGE_DAYS] 天才裝：簽章是在 yt-dlp 的 GitHub 自動化流程裡簽的，
 *    萬一流程本身被入侵，簽章擋不住；這種事通常幾天內就會被發現、撤下
 * 任何一關沒過都保留原本的版本。裝的位置、記版本的方式和函式庫一樣，函式庫照樣讀得到。
 */
object YtdlpUpdate {
    /** 最近幾版（不只最新版：最新版還太新時，改裝發布夠久的上一版） */
    const val API = "https://api.github.com/repos/yt-dlp/yt-dlp/releases?per_page=5"
    /**
     * 同一份版本清單的網頁版。API 每個網路位址每小時只能問 60 次，行動網路很多人共用一個位址，
     * 常常一開始就被拒絕（HTTP 403），更新就一直失敗；這個沒有這種限制。
     */
    const val FEED = "https://github.com/yt-dlp/yt-dlp/releases.atom"
    /** 檔案只能從這裡下載（官方 release），不接受其他網址 */
    const val DL_PREFIX = "https://github.com/yt-dlp/yt-dlp/releases/download/"
    private const val BIN = "yt-dlp"
    private const val SUMS = "SHA2-256SUMS"
    private const val SIG = "SHA2-256SUMS.sig"
    /** yt-dlp 目前約 3MB，超過這個大小就當作不對、不下載 */
    private const val MAX_BIN = 50L * 1024 * 1024
    /** 發布滿幾天才裝 */
    const val MIN_AGE_DAYS = 2
    /** cfg 裡記曾經裝過的最高版本（「修復下載核心」會清掉函式庫的紀錄，這個不會），用來防止降級 */
    private const val MAX_SEEN = "dlpMax"

    /**
     * yt-dlp 官方的簽章公鑰：https://github.com/yt-dlp/yt-dlp/blob/master/public.key
     * 「Simon Sawicki (yt-dlp signing key)」，RSA 4096，2023-02-26 建立、沒有到期日。
     * yt-dlp 換金鑰時要跟著更新這裡（不然更新會一直顯示簽章驗證失敗，原本的版本照常能用）。
     */
    const val KEY_FPR = "AC0CBBE6848D6A873464AF4E57CF65933B5A7581"
    private const val KEY_HEX =
            "0463FBF02E011000F4AC5F738C63C0B74B6196DE42D5E6F371C0155FB35BD6FF9EA908E4F961197531135428375803399E002B947766FDF66ACD480E" +
            "FA9018AC1EB418A7A0EDF7D40DFF92D1714A11975E44B61E01AAAA2A14A26D56A50E3BCE04ECEDBB75BAD3B1CB113400A80EF04CFB88B765AA9A92FA" +
            "D0D21CCABDBB2F1AA681D37798DBD9DA22CEF9B3F49CA47F0BE3E013D1F8CADCB00DAD76CCCC7A3E66429D538E3AEE97644166754C71750F5F143A9D" +
            "F4B701298D8B0CE712628D6C698D185A26561EDCD5A19BB590ECE39D2E458EAFF204724B2260C7EE93711E6EECFCF9DABABA66405B4316BBA4B7EDA5" +
            "8439E9294986AFF23FDC81EA1FF5FEF673E84B8BA2A90E47A5B941F012BEE167E96A2120EF92E7BEE38F7D920F298C976BFD00ED0A2333080EAC3F3C" +
            "A334FE54290A92427E8A35D9EE01CD8E670169474A2BB7C320439823ADCBC9CE905A41904E28057DF4945D61C308EF5A5CD84FDDE8EA15680632D094" +
            "B2B6E4709916B9663BAB9011CBFD391DB48CDCAE0353D7AAB67C66895D5643C9D7B88F49809411BE1E4F4E49F2E4BB71AB3726AAF58EF538C705BAEC" +
            "D7804F10EF5F717C4A2FF08505BCD70D2BEF02002B76AAA53289DC43FCA271395F2FAAB327C10A162A96D7840C4DD027E92BAE653A1D5C24E2227C28" +
            "4FB5A38EE14F28A76F7C7D463F86E7A9DCD39F32F10920C812D7F27CFB085FEF4623B26493FCD98D0011010001"

    /** 固定的公鑰；指紋對不上就不用（防止這裡被改錯） */
    val key: Pgp.RsaKey by lazy { Pgp.RsaKey(Pgp.hex(KEY_HEX)).also { check(it.fingerprint == KEY_FPR) } }

    class BadChecksum : Exception("checksum mismatch")
    class BadSignature : Exception("signature mismatch")

    /** 一版的資訊：版本、名稱、三個檔案的網址、發布時間（毫秒） */
    data class Release(val tag: String, val name: String, val bin: String, val sums: String, val sig: String, val published: Long)

    enum class Outcome { UPDATED, UP_TO_DATE, WAITING }
    /** waiting：有更新的版本，但發布還沒滿 [MIN_AGE_DAYS] 天，這次先不裝 */
    data class Result(val outcome: Outcome, val waiting: String? = null)

    /** 要裝哪一版（null＝不用裝）；waiting 同上 */
    data class Pick(val release: Release?, val waiting: String?)

    /** 從 GitHub API 的一版找出三個檔案的網址；網址不是官方 release 的就不用 */
    fun parseRelease(json: String) = parseRelease(JSONObject(json))

    fun parseRelease(j: JSONObject): Release {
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
        return Release(tag, j.optString("name", tag), url(BIN), url(SUMS), url(SIG), time(j.optString("published_at")))
    }

    /** GitHub 的時間（2026-12-13T00:16:44Z）→ 毫秒；看不懂回 0 */
    private fun time(s: String): Long = runCatching {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s)?.time
    }.getOrNull() ?: 0L

    /** 版本號（2026.12.12、2026.12.12.1）→ 數字串；不是這種格式回 null */
    fun version(tag: String?): List<Int>? {
        val p = tag?.trim()?.removePrefix("v")?.split('.') ?: return null
        if (p.size < 3) return null
        return p.map { it.toIntOrNull() ?: return null }
    }

    /** a 比 b 新（b 是 null 或看不懂就當作沒有） */
    fun newer(a: String, b: String?): Boolean {
        val x = version(a) ?: return false
        val y = version(b) ?: return true
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    /** 從最近幾版挑出要裝的：比 have 新、不是草稿或預覽版、網址正確、發布滿 [MIN_AGE_DAYS] 天的最新一版 */
    fun pick(json: String, now: Long, have: String?): Pick {
        val a = JSONArray(json)
        return pick((0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") }
            .mapNotNull { runCatching { parseRelease(it) }.getOrNull() }, now, have)
    }

    /** 從 [FEED] 讀出各版本。檔案網址由版本號組成，一樣要通過簽章和雜湊才會裝 */
    fun parseFeed(xml: String): List<Release> = Regex("(?s)<entry>.*?</entry>").findAll(xml).mapNotNull { m ->
        val tag = Regex("href=\"https://github\\.com/yt-dlp/yt-dlp/releases/tag/([0-9.]+)\"").find(m.value)?.groupValues?.get(1)
        val at = Regex("<updated>([^<]+)</updated>").find(m.value)?.groupValues?.get(1).orEmpty()
        if (version(tag) == null) null
        else Release(tag!!, "yt-dlp $tag", "$DL_PREFIX$tag/$BIN", "$DL_PREFIX$tag/$SUMS", "$DL_PREFIX$tag/$SIG", time(at))
    }.toList()

    fun pick(list: List<Release>, now: Long, have: String?): Pick {
        val rels = list.filter { it.published > 0 && newer(it.tag, have) }
            .sortedWith { x, y -> if (newer(x.tag, y.tag)) -1 else if (newer(y.tag, x.tag)) 1 else 0 }
        val ok = rels.firstOrNull { now - it.published >= MIN_AGE_DAYS * 24 * 3600_000L }
        val newest = rels.firstOrNull()
        return Pick(ok, if (newest != null && newest != ok) newest.tag else null)
    }

    /** 從 SHA2-256SUMS 找出某個檔案的雜湊（格式：「雜湊  檔名」一行一個） */
    fun hashFor(sums: String, name: String = BIN): String? = sums.lineSequence()
        .map { it.trim().split(Regex("\\s+"), limit = 2) }
        .firstOrNull { it.size == 2 && it[1].removePrefix("*") == name && it[0].matches(Regex("[0-9a-fA-F]{64}")) }
        ?.get(0)?.lowercase()

    /** 簽章驗過的 SHA2-256SUMS 裡 yt-dlp 的雜湊；簽章不對丟出 [BadSignature] */
    fun verifiedHash(sums: ByteArray, sig: ByteArray): String {
        if (!Pgp.verify(sums, sig, key)) throw BadSignature()
        return hashFor(String(sums, Charsets.UTF_8)) ?: throw Exception("$BIN not in $SUMS")
    }

    /** 不比對成功就丟例外，原本的 yt-dlp 不動 */
    fun run(c: Context): Result {
        val app = c.applicationContext
        val prefs = app.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE)
        val cfg = Core.prefs(app)
        val have = listOfNotNull(prefs.getString("dlpVersion", null), cfg.getString(MAX_SEEN, null))
            .fold(null as String?) { m, v -> if (newer(v, m)) v else m }
        val now = System.currentTimeMillis()
        val p = try { pick(String(get(API, 2_000_000), Charsets.UTF_8), now, have) }
            catch (_: Exception) { pick(parseFeed(String(get(FEED, 4_000_000), Charsets.UTF_8)), now, have) }
        val rel = p.release ?: return Result(if (p.waiting != null) Outcome.WAITING else Outcome.UP_TO_DATE, p.waiting)

        val want = verifiedHash(get(rel.sums, 64_000), get(rel.sig, 16_000))
        val dir = File(app.noBackupFilesDir, "youtubedl-android/yt-dlp")
        val tmp = File(dir.parentFile, "yt-dlp.new")
        val bak = File(dir.parentFile, "yt-dlp.bak")
        try {
            open(rel.bin).let { conn -> conn.inputStream.use { SafeInput.copyLimited(it, tmp, MAX_BIN) }; conn.disconnect() }
            if (SafeInput.sha256(tmp) != want) throw BadChecksum()
            // 比對過了才換：舊版先改名留著，新版放好了才刪；放不進去就把舊版放回去
            bak.deleteRecursively()
            if (dir.exists() && !dir.renameTo(bak)) throw Exception("cannot save (storage full?)")
            try {
                dir.mkdirs()
                if (!tmp.renameTo(File(dir, BIN))) throw Exception("cannot save (storage full?)")
            } catch (e: Exception) {
                dir.deleteRecursively(); bak.renameTo(dir)
                throw e
            }
            bak.deleteRecursively()
        } finally { tmp.delete() }
        YoutubeDL.getInstance().init_ytdlp(app, dir)
        prefs.edit().putString("dlpVersion", rel.tag).putString("dlpVersionName", rel.name).apply()
        cfg.edit().putString(MAX_SEEN, rel.tag).apply()
        return Result(Outcome.UPDATED, p.waiting)
    }

    /** 讀小檔案（版本資訊、雜湊清單、簽章），有大小上限 */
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
