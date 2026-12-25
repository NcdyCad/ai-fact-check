package tw.v2t.app

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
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
        val quote: String, val quoteAuthor: String, val note: String, val viaFx: Boolean,
        /** 引用的那則貼文的圖片（重點常常在被引用的截圖裡） */
        val quotePhotos: List<String> = emptyList()
    )

    private val statusRe = Regex("(?i)^https?://(?:www\\.|mobile\\.|m\\.)?(?:x|twitter|fxtwitter|vxtwitter|fixupx|fixvx)\\.com/" +
        "(?:[^/?#]+|i(?:/web)?)/status(?:es)?/(\\d+)")

    /** 貼文編號；不是 X 貼文網址就回 null */
    fun id(u: String): String? = statusRe.find(u.trim())?.groupValues?.get(1)

    fun fxUrl(id: String) = "https://api.fxtwitter.com/status/$id"
    fun oembedUrl(id: String) = "https://publish.x.com/oembed?omit_script=1&dnt=true&url=" +
        URLEncoder.encode("https://x.com/i/status/$id", "UTF-8")

    private fun noteText(o: Any?): String = when (o) {
        is JSONObject -> o.str("text")
        is String -> o
        else -> ""
    }.trim()

    fun parseFx(json: String): Post? {
        val j = runCatching { JSONObject(json) }.getOrNull() ?: return null
        if (j.optInt("code", 200) != 200) return null
        val t = j.optJSONObject("tweet") ?: return null
        val a = t.optJSONObject("author")
        val media = t.optJSONObject("media")
        fun photosOf(m: JSONObject?) = m?.optJSONArray("photos")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.str("url")?.ifEmpty { null } }
        }.orEmpty().map { it.replace("name=orig", "name=large") }
        val photos = photosOf(media)
        val hasVideo = (media?.optJSONArray("videos")?.length() ?: 0) > 0
        val q = t.optJSONObject("quote")
        val text = t.str("text").trim()
        if (text.isEmpty() && photos.isEmpty() && !hasVideo) return null
        return Post(text, a?.str("name").orEmpty(), a?.str("screen_name").orEmpty(),
            t.optLong("created_timestamp", 0), "", photos, hasVideo, photos.isNotEmpty() || hasVideo,
            q?.str("text").orEmpty().trim(), q?.optJSONObject("author")?.str("name").orEmpty(),
            noteText(t.opt("community_note")), true, photosOf(q?.optJSONObject("media")))
    }

    /** 官方 oEmbed：html 是一段 blockquote，裡面的 <p> 是內文，最後一個連結的文字是日期 */
    fun parseOembed(json: String): Post? {
        val j = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val html = j.str("html")
        val p = Regex("(?is)<p[^>]*>(.*?)</p>").find(html)?.groupValues?.get(1) ?: return null
        val media = Regex("(?i)pic\\.(?:twitter|x)\\.com/").containsMatchIn(p)
        val body = p.replace(Regex("(?is)<a[^>]*>\\s*pic\\.(?:twitter|x)\\.com/\\S*?</a>"), "")
        val text = TextTools.htmlText(body)
        val after = html.substringAfter("</p>", "")
        val handle = Regex("\\(@(\\w+)\\)").find(after)?.groupValues?.get(1).orEmpty()
        val date = Regex("(?is)<a[^>]*>([^<]+)</a>\\s*</blockquote>").find(after)?.groupValues?.get(1)?.trim().orEmpty()
        if (text.isEmpty() && !media) return null
        return Post(text, j.str("author_name"), handle, 0, TextTools.decodeEntities(date), emptyList(), false, media,
            "", "", "", false)
    }
}

/**
 * YouTube 社群貼文（youtube.com/post/…）。yt-dlp 不支援貼文（會把它當成頻道而失敗），所以直接讀貼文頁：
 * 頁面裡的 ytInitialData 有全文、作者、圖片、附帶的影片和投票選項，公開貼文不用登入。
 */
object YtPost {
    data class Post(
        val text: String, val author: String, val date: String, val images: List<String>,
        val videoId: String, val videoTitle: String, val poll: List<String>, val shared: Post? = null
    )

    private val postRe = Regex("(?i)^https?://(?:www\\.|m\\.)?youtube\\.com/post/([\\w-]{10,})")
    /** 舊格式：頻道的社群分頁加 lb=貼文編號 */
    private val lbRe = Regex("(?i)^https?://(?:www\\.|m\\.)?youtube\\.com/(?:channel/|c/|user/|@)[^/?#]+/(?:community|posts)/?\\?(?:[^#]*&)?lb=([\\w-]{10,})")

    /** 貼文編號；不是 YouTube 貼文網址就回 null */
    fun id(u: String): String? = (postRe.find(u.trim()) ?: lbRe.find(u.trim()))?.groupValues?.get(1)

    /** 乾淨的貼文網址（分享時加的 si= 追蹤參數不帶） */
    fun pageUrl(id: String) = "https://www.youtube.com/post/$id"

    /** 頁面裡的 ytInitialData：電腦版是 JSON 物件，手機版（m.youtube.com）是用 \xNN 跳脫的 JS 字串 */
    fun initialData(html: String): JSONObject? {
        val m = Regex("ytInitialData\\s*=\\s*(?=[{'\"])").find(html) ?: return null
        val i = m.range.last + 1
        return runCatching {
            if (html[i] == '{') JSONTokener(html.substring(i)).nextValue() as? JSONObject
            else JSONObject(jsString(html, i) ?: return null)
        }.getOrNull()
    }

    /** 從 html[start]（引號）讀一個 JS 字串並解開跳脫字元 */
    private fun jsString(html: String, start: Int): String? {
        val q = html[start]
        val sb = StringBuilder()
        var i = start + 1
        while (i < html.length) {
            val c = html[i]
            if (c == q) return sb.toString()
            if (c != '\\') { sb.append(c); i++; continue }
            if (i + 1 >= html.length) return null
            when (val e = html[i + 1]) {
                'x' -> { sb.append(html.substring(i + 2, i + 4).toIntOrNull(16)?.toChar() ?: return null); i += 4 }
                'u' -> { sb.append(html.substring(i + 2, i + 6).toIntOrNull(16)?.toChar() ?: return null); i += 6 }
                'n' -> { sb.append('\n'); i += 2 }
                'r' -> { sb.append('\r'); i += 2 }
                't' -> { sb.append('\t'); i += 2 }
                else -> { sb.append(e); i += 2 }   // \\ \' \" \/
            }
        }
        return null
    }

    /** 文字欄位：simpleText 或 runs 接起來 */
    private fun txt(o: JSONObject?): String {
        if (o == null) return ""
        o.str("simpleText").let { if (it.isNotEmpty()) return it }
        val runs = o.optJSONArray("runs") ?: return ""
        return (0 until runs.length()).joinToString("") { runs.optJSONObject(it)?.str("text").orEmpty() }
    }

    /**
     * yt3.ggpht.com 的貼文圖片：網址最後的 =s512-c-… 是縮圖大小和裁切（多張圖的貼文會裁成正方形），
     * 換成 =s1080 拿完整、不裁切的圖（最長邊 1080）
     */
    fun fullImage(u: String): String {
        if (!Regex("(?i)^https://yt3\\.(?:ggpht|googleusercontent)\\.com/[^?#]+=[^/?#]*$").matches(u)) return u
        // 參數裡也可能有「=」（fcrop64=1,…），從最後一段路徑的第一個「=」切
        return u.substring(0, u.indexOf('=', u.lastIndexOf('/'))) + "=s1080"
    }

    private fun bestImage(img: JSONObject?): String? {
        val th = img?.optJSONObject("image")?.optJSONArray("thumbnails") ?: return null
        var best: JSONObject? = null
        for (i in 0 until th.length()) {
            val t = th.optJSONObject(i) ?: continue
            if (best == null || t.optInt("width") >= best.optInt("width")) best = t
        }
        return best?.str("url")?.ifEmpty { null }?.let { if (it.startsWith("//")) "https:$it" else it }?.let(::fullImage)
    }

    private fun parsePost(r: JSONObject): Post {
        val att = r.optJSONObject("backstageAttachment")
        val images = mutableListOf<String>()
        bestImage(att?.optJSONObject("backstageImageRenderer"))?.let(images::add)
        att?.optJSONObject("postMultiImageRenderer")?.optJSONArray("images")?.let { arr ->
            for (i in 0 until arr.length()) bestImage(arr.optJSONObject(i)?.optJSONObject("backstageImageRenderer"))?.let(images::add)
        }
        // 附帶的影片：電腦版是 videoRenderer，手機版是 compactVideoRenderer
        val v = att?.optJSONObject("videoRenderer") ?: att?.optJSONObject("compactVideoRenderer")
        val choices = (att?.optJSONObject("pollRenderer") ?: att?.optJSONObject("quizRenderer"))?.optJSONArray("choices")
        val poll = choices?.let { arr -> (0 until arr.length()).map { txt(arr.optJSONObject(it)?.optJSONObject("text")).trim() } }
            .orEmpty().filter { it.isNotEmpty() }
        return Post(txt(r.optJSONObject("contentText")).trim(), txt(r.optJSONObject("authorText")).trim(),
            txt(r.optJSONObject("publishedTimeText")).trim(), images.distinct(),
            v?.str("videoId").orEmpty(), txt(v?.optJSONObject("title")).trim(), poll)
    }

    /** 頁面裡所有的貼文（轉貼的 sharedPostRenderer 算一則，它包著的原貼文不另外算） */
    private fun posts(o: Any?, out: MutableList<JSONObject>) {
        when (o) {
            is JSONObject -> {
                (o.optJSONObject("sharedPostRenderer") ?: o.optJSONObject("backstagePostRenderer"))?.let { out += o; return }
                for (k in o.keys()) posts(o.opt(k), out)
            }
            is JSONArray -> for (i in 0 until o.length()) posts(o.opt(i), out)
        }
    }

    private fun postId(holder: JSONObject) =
        (holder.optJSONObject("sharedPostRenderer") ?: holder.optJSONObject("backstagePostRenderer"))?.str("postId").orEmpty()

    /**
     * 從貼文頁讀出編號是 [id] 的那一則。讀不到（已刪除、要登入、頁面改版）或編號對不上就回 null：
     * 頁面上可能還有推薦的、同頻道的其他貼文，拿錯貼文去查證比讀不到更糟。
     */
    fun parse(html: String, id: String): Post? {
        val all = ArrayList<JSONObject>()
        initialData(html)?.let { posts(it, all) }
        val holder = all.firstOrNull { postId(it) == id }
        val p = holder?.optJSONObject("sharedPostRenderer")?.let { s ->
            val orig = s.optJSONObject("originalPost")?.optJSONObject("backstagePostRenderer")?.let(::parsePost)
            Post(txt(s.optJSONObject("content")).trim(), txt(s.optJSONObject("displayName")).trim(),
                txt(s.optJSONObject("publishedTimeText")).replace(Regex("^[^:：]{1,20}[:：]\\s*"), "").trim(), emptyList(), "", "", emptyList(), orig)
        } ?: holder?.optJSONObject("backstagePostRenderer")?.let(::parsePost)
        if (p != null && (p.text.isNotEmpty() || p.images.isNotEmpty() || p.videoId.isNotEmpty() || p.poll.isNotEmpty() || p.shared != null)) return p
        // 頁面改版、讀不到資料：至少用分享預覽的摘要（og:description 是貼文的文字），og:url 也要是同一則
        val desc = TextTools.meta(html, "og:description")
        val same = Regex("(?:/post/|[?&]lb=)" + Regex.escape(id) + "(?![\\w-])").containsMatchIn(TextTools.meta(html, "og:url"))
        return if (desc.isNotEmpty() && same) Post(desc, "", "", emptyList(), "", "", emptyList()) else null
    }
}
