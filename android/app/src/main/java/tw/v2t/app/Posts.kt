package tw.v2t.app

import org.json.JSONObject
import java.net.URLEncoder

/**
 * X（Twitter）貼文。X 不讓一般 App 直接讀網頁，所以：
 * 1. FxTwitter（開源服務 api.fxtwitter.com，可在進階設定關掉）：全文、圖片、影片、引用貼文、社群筆記
 * 2. X 官方的 oEmbed（publish.x.com）：只有文字、作者、日期
 * 3. 都不行才交給 yt-dlp（影片）或只給網址讓 AI 自己查
 */
object XPost {
    data class Post(
        val text: String, val author: String, val handle: String, val time: Long, val date: String,
        val photos: List<String>, val hasVideo: Boolean, val maybeMedia: Boolean,
        val quote: String, val quoteAuthor: String, val note: String, val viaFx: Boolean
    )

    private val statusRe = Regex("(?i)^https?://(?:www\\.|mobile\\.|m\\.)?(?:x|twitter|fxtwitter|vxtwitter|fixupx|fixvx)\\.com/" +
        "(?:[^/?#]+|i(?:/web)?)/status(?:es)?/(\\d+)")

    /** 貼文編號；不是 X 貼文網址就回 null */
    fun id(u: String): String? = statusRe.find(u.trim())?.groupValues?.get(1)

    fun fxUrl(id: String) = "https://api.fxtwitter.com/status/$id"
    fun oembedUrl(id: String) = "https://publish.x.com/oembed?omit_script=1&dnt=true&url=" +
        URLEncoder.encode("https://x.com/i/status/$id", "UTF-8")

    private fun noteText(o: Any?): String = when (o) {
        is JSONObject -> o.optString("text")
        is String -> o
        else -> ""
    }.trim()

    fun parseFx(json: String): Post? {
        val j = runCatching { JSONObject(json) }.getOrNull() ?: return null
        if (j.optInt("code", 200) != 200) return null
        val t = j.optJSONObject("tweet") ?: return null
        val a = t.optJSONObject("author")
        val media = t.optJSONObject("media")
        val photos = media?.optJSONArray("photos")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("url")?.ifEmpty { null } }
        }.orEmpty().map { it.replace("name=orig", "name=large") }
        val hasVideo = (media?.optJSONArray("videos")?.length() ?: 0) > 0
        val q = t.optJSONObject("quote")
        val text = t.optString("text").trim()
        if (text.isEmpty() && photos.isEmpty() && !hasVideo) return null
        return Post(text, a?.optString("name").orEmpty(), a?.optString("screen_name").orEmpty(),
            t.optLong("created_timestamp", 0), "", photos, hasVideo, photos.isNotEmpty() || hasVideo,
            q?.optString("text").orEmpty().trim(), q?.optJSONObject("author")?.optString("name").orEmpty(),
            noteText(t.opt("community_note")), true)
    }

    /** 官方 oEmbed：html 是一段 blockquote，裡面的 <p> 是內文，最後一個連結的文字是日期 */
    fun parseOembed(json: String): Post? {
        val j = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val html = j.optString("html")
        val p = Regex("(?is)<p[^>]*>(.*?)</p>").find(html)?.groupValues?.get(1) ?: return null
        val media = Regex("(?i)pic\\.(?:twitter|x)\\.com/").containsMatchIn(p)
        val body = p.replace(Regex("(?is)<a[^>]*>\\s*pic\\.(?:twitter|x)\\.com/\\S*?</a>"), "")
        val text = TextTools.htmlText(body)
        val after = html.substringAfter("</p>", "")
        val handle = Regex("\\(@(\\w+)\\)").find(after)?.groupValues?.get(1).orEmpty()
        val date = Regex("(?is)<a[^>]*>([^<]+)</a>\\s*</blockquote>").find(after)?.groupValues?.get(1)?.trim().orEmpty()
        if (text.isEmpty() && !media) return null
        return Post(text, j.optString("author_name"), handle, 0, TextTools.decodeEntities(date), emptyList(), false, media,
            "", "", "", false)
    }
}
