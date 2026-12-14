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

/**
 * Google 事實查核工具（Fact Check Tools API）：搜尋全球查核機構（台灣事實查核中心、MyGoPen、
 * 法新社、路透、Snopes…）發表過的查核報告。要使用者自己的免費 Google API Key。
 */
object FactCheck {
    data class Review(val claim: String, val publisher: String, val rating: String, val title: String, val url: String, val date: String)

    fun url(query: String, key: String) = "https://factchecktools.googleapis.com/v1alpha1/claims:search?pageSize=5&query=" +
        URLEncoder.encode(query, "UTF-8") + "&key=" + URLEncoder.encode(key, "UTF-8")

    fun parse(json: String): List<Review> {
        val arr = runCatching { JSONObject(json).optJSONArray("claims") }.getOrNull() ?: return emptyList()
        val out = ArrayList<Review>()
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val r = c.optJSONArray("claimReview")?.optJSONObject(0) ?: continue
            val u = r.optString("url")
            if (!u.startsWith("http")) continue
            val pub = r.optJSONObject("publisher")
            out.add(Review(c.optString("text").trim(), pub?.optString("name")?.ifEmpty { null } ?: pub?.optString("site").orEmpty(),
                r.optString("textualRating").trim(), r.optString("title").trim(), u, r.optString("reviewDate").take(10)))
        }
        return out.distinctBy { it.url }
    }

    /** 搜尋用的關鍵句：拿掉網址、表情符號，取前面一小段（太長的句子查不到東西） */
    fun query(t: String, max: Int = 80): String {
        var q = t.replace(Regex("https?://\\S+"), " ")
            .replace(Regex("[\\p{So}\\p{Cn}#@＃]"), " ")
            .replace(Regex("[「」『』《》【】\"“”…|｜]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        if (q.length > max) {
            q = q.take(max)
            // 英文之類有空格的語言：不要切在單字中間
            val sp = q.lastIndexOf(' ')
            if (sp > max / 2) q = q.substring(0, sp)
        }
        return q.trim()
    }

    /**
     * 有設定 AI API Key 時：先請 AI 從全文挑出 2～3 句最值得查的說法，再拿這幾句去搜尋
     * （只看標題的話，影片中段才講的說法搜不到）。提示用英文寫，AI 會照內容的語言回答。
     */
    fun pickPrompt(content: String) =
        "Below is content that someone wants to fact-check. Pick the 2-3 most important checkable factual claims in it " +
            "and write each one as a short search query (at most 12 words, or 25 characters for Chinese/Japanese/Korean), " +
            "in the same language as the content. One per line, no numbering, no quotes, no explanation. " +
            "If there is no checkable factual claim, reply only NONE.\n\n---\n" + sample(content)

    /** 很長的內容（長影片）只取開頭、中段、結尾，省 AI 用量 */
    fun sample(t: String, max: Int = 20_000): String {
        if (t.length <= max) return t
        val head = max / 2; val part = max / 4
        val mid = (t.length - part) / 2
        return t.take(head) + "\n…\n" + t.substring(mid, mid + part) + "\n…\n" + t.takeLast(part)
    }

    /** AI 回的關鍵說法：一行一句，拿掉編號、項目符號、引號，最多 3 句 */
    fun parseClaims(text: String): List<String> = text.lines()
        .map { it.trim().replace(Regex("^(\\d+[.)、．]|[-•*・])\\s*"), "").trim('"', '「', '」', '“', '”', '\'', '*', ' ') }
        .filter { it.length >= 4 && !it.equals("NONE", true) && !it.endsWith(":") && !it.endsWith("：") }
        .map { query(it) }.filter { it.length >= 4 }
        .distinct().take(3)

    /** 如果第一次沒查到：改用第一個子句再查一次 */
    fun shorter(q: String): String? {
        val first = q.split(Regex("[，,。.!！?？;；:：、]")).map { it.trim() }.firstOrNull { it.length >= 6 } ?: return null
        return if (first.length < q.length) first else null
    }
}
