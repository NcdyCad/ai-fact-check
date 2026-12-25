package tw.v2t.app

import org.json.JSONObject
import org.json.JSONTokener
import org.json.JSONArray

/** 純文字處理（不碰 Android 介面），方便單獨測試 */
object TextTools {

    /**
     * Whisper 沒人說話時常編出來的句子片段。單獨的「點贊」不算（「這篇貼文有十萬人點贊」是正常內容），
     * 要和訂閱、轉發、打賞連在一起才算。
     */
    private val junkRe = Regex("Amara\\.org|明鏡與點點|明镜与点点|字幕由|社區提供|社区提供|字幕志願者|字幕志愿者|字幕by|" +
        "感謝觀看|感谢观看|請不吝|请不吝|打賞|打赏|[點点][贊赞讚].{0,4}[訂订][閱阅]|[訂订][閱阅].{0,4}[轉转][發发]", RegexOption.IGNORE_CASE)

    private fun norm(t: String) = t.replace(Regex("[\\p{P}\\p{S}\\s]"), "")

    /**
     * 字幕檔（YouTube 的 json3，或 vtt）→ 一行一句的文字，連續重複的句子只留一次。
     * cues 有給的話，順便記下每句的開始秒數（挑影片畫面時對照旁白用）。
     */
    fun parseSubs(name: String, raw: String, cues: MutableList<FrameScore.Cue>? = null): String {
        val lines = ArrayList<Pair<Double, String>>()
        if (name.endsWith(".json3")) {
            val ev = JSONObject(raw).optJSONArray("events")
            if (ev != null) for (i in 0 until ev.length()) {
                val e = ev.getJSONObject(i)
                val segs = e.optJSONArray("segs") ?: continue
                val sb = StringBuilder()
                for (j in 0 until segs.length()) sb.append(segs.getJSONObject(j).str("utf8"))
                val t = sb.toString().replace("\n", " ").trim()
                if (t.isNotEmpty()) lines.add(e.optLong("tStartMs", 0) / 1000.0 to t)
            }
        } else {
            val time = Regex("^(?:(\\d+):)?(\\d{1,2}):(\\d{2})[.,](\\d{1,3})\\s*-->")
            var at = 0.0
            val all = raw.lines().map { it.trim() }
            for ((i, l) in all.withIndex()) {
                time.find(l)?.let { m ->
                    val (hh, mm, ss, ms) = m.destructured
                    at = (hh.ifEmpty { "0" }.toInt() * 3600 + mm.toInt() * 60 + ss.toInt()) + ms.padEnd(3, '0').toInt() / 1000.0
                }
                if (l.isEmpty() || "-->" in l || l.startsWith("WEBVTT") || l.startsWith("Kind:") || l.startsWith("Language:")) continue
                // 只有數字的一行：緊接著時間軸的是字幕編號，要丟；其他的是字幕內容（例如「2024」），要留
                if (l.all { it.isDigit() } && all.getOrNull(i + 1)?.contains("-->") == true) continue
                lines.add(at to decodeEntities(l.replace(Regex("<[^>]+>"), "")))   // 「A &amp; B」→「A & B」
            }
        }
        val dd = ArrayList<Pair<Double, String>>()
        for (l in lines) if (dd.isEmpty() || dd.last().second != l.second) dd.add(l)
        cues?.addAll(dd.map { FrameScore.Cue(it.first, it.second) })
        return dd.joinToString("\n") { it.second }
    }

    /**
     * 是不是 Whisper 在沒人說話時常亂編的句子，或把提示句吐回來。
     * 拿掉這些片段後只剩幾個字才算：一大段正常內容裡剛好有「感謝觀看」，整段不能丟（沒有分段時這是整份逐字稿）。
     */
    fun isJunk(t: String, prompt: String): Boolean {
        val n = norm(t)
        val p = norm(prompt)
        if (n.length >= 4 && (p.contains(n) || n.contains(p))) return true
        return junkRe.containsMatchIn(t) && norm(junkRe.replace(t, "")).length <= 8
    }

    /** 聽寫結果偵測到的語言：verbose_json 的 language，或 gpt-transcribe 的 languages[0].code */
    fun heardLang(body: String): String = runCatching {
        val j = JSONObject(body)
        j.str("language").ifEmpty { j.optJSONArray("languages")?.optJSONObject(0)?.str("code").orEmpty() }
    }.getOrNull().orEmpty()

    /**
     * Whisper 在「沒有人說話」的片段（音樂、音效、爆炸聲）常會亂編文字，
     * 或把提示句原樣吐回來。用每段的 no_speech_prob（沒人聲的機率）與信心分數過濾。
     * 回傳空字串代表整部影片沒有偵測到人聲。
     */
    fun cleanWhisper(body: String, prompt: String, cues: MutableList<FrameScore.Cue>? = null, log: (String) -> Unit = {}): String {
        val j = runCatching { JSONObject(body) }.getOrNull() ?: return body.trim()
        val segs = j.optJSONArray("segments")
        log("Whisper 判斷語言：${j.str("language", "?")}；原始全文：${j.str("text").trim().take(150)}")
        if (segs == null) {
            val t = j.str("text").trim()
            log("沒有分段資料，全文：${t.take(200)}")
            return if (isJunk(t, prompt)) "" else t
        }
        val kept = ArrayList<String>()
        for (i in 0 until segs.length()) {
            val sg = segs.getJSONObject(i)
            val t = sg.str("text").trim()
            val nsp = sg.optDouble("no_speech_prob", 0.0)
            val lp = sg.optDouble("avg_logprob", 0.0)
            // 與 OpenAI Whisper 官方相同的判斷：「沒人聲機率高」而且「信心低」才當成沒人說話
            val drop = t.isEmpty() || isJunk(t, prompt) || (nsp > 0.6 && lp < -1.0)
            log(String.format("段%2d %5.1f-%5.1fs 無人聲=%.2f 信心=%.2f %s「%s」", i,
                sg.optDouble("start"), sg.optDouble("end"), nsp, lp, if (drop) "✗丟棄" else "✓保留", t.take(40)))
            if (!drop) { kept.add(t); cues?.add(FrameScore.Cue(sg.optDouble("start", 0.0), t)) }
        }
        log("保留 ${kept.size}/${segs.length()} 段")
        return kept.joinToString("\n")
    }

    /** FB 的標題常是「16萬次觀看 · 464 個心情 | 整段貼文 | 粉專名」，整理成乾淨的短標題 */
    fun cleanTitle(raw: String, who: String, desc: String): String {
        var t = raw.trim()
        val fbPrefix = Regex("^[\\d.,]+\\s*[KMBkmb萬千]?\\s*(views|次觀看|次观看|次播放)[^|]*\\|\\s*", RegexOption.IGNORE_CASE)
        val isFbStyle = fbPrefix.containsMatchIn(t)
        t = t.replace(fbPrefix, "")
        // 只有 FB 式標題才去掉結尾的「| 粉專名」，YouTube 的「| TED」這類是標題本身的一部分
        if (isFbStyle && who.isNotEmpty() && t.endsWith("| $who")) t = t.removeSuffix("| $who").trim()
        t = t.trimEnd('|', ' ')
        val d = desc.replace('\n', ' ').trim()
        val looksLikeDesc = d.isNotEmpty() && t.take(15) == d.take(15)
        if (looksLikeDesc || t.length > 70) {
            val first = t.split(Regex("(?<=[。！？!?])")).firstOrNull { it.isNotBlank() }?.trim() ?: t
            t = if (first.length > 60) first.take(58) + "…" else first
        }
        return t.ifEmpty { "（無標題）" }
    }

    // ───── 網址 ─────

    private const val URL_REST = "[^\\s<>\"'，。、！？；：「」『』（）【】〔〕《》]"
    private val urlRe = Regex("https?://[^\\s<>\"'，。、！？；「」『』（）【】〔〕《》]+", RegexOption.IGNORE_CASE)
    /** 沒寫 https:// 的網址：www. 開頭，或常見的影音、社群網站（一般文字裡的「3.5」「a.b」不能算） */
    private val bareRe = Regex("(?<![\\w@./:-])(?:www\\.(?:[a-z0-9-]+\\.)+[a-z]{2,}(?:[/?#]$URL_REST*)?|" +
        "(?:m\\.|www\\.)?(?:youtube|facebook|instagram|tiktok|twitter|x|threads|bilibili)\\.com/$URL_REST+|" +
        "(?:youtu\\.be|fb\\.watch|vt\\.tiktok\\.com|threads\\.net|b23\\.tv|ptt\\.cc|dcard\\.tw)/$URL_REST+)", RegexOption.IGNORE_CASE)

    /** 使用者貼的文字裡的網址：（原文裡的寫法, 可以連線的網址）。沒寫 https:// 的常見網址也認得；沒有就 null */
    fun findLink(t: String): Pair<String, String>? {
        findUrl(t)?.let { u -> return u to Regex("^https?", RegexOption.IGNORE_CASE).replace(u) { it.value.lowercase() } }
        val u = trimTail(bareRe.find(t)?.value ?: return null)
        // 一大段文章裡剛好提到某個網站：要查的是文章，不是那個網站
        return if (t.length - u.length > 120) null else u to "https://$u"
    }

    /**
     * 從分享來的一段文字裡找出網址（後面黏著的標點去掉）。
     * 括號只在沒成對時才去掉：維基百科的 Mercury_(planet) 最後的「)」是網址的一部分。
     */
    fun findUrl(t: String): String? {
        return trimTail(urlRe.find(t)?.value ?: return null).ifEmpty { null }
    }

    private fun trimTail(u0: String): String {
        var u = u0
        while (u.isNotEmpty()) {
            val c = u.last()
            val drop = when (c) {
                '.', ',', '!', '?', ';', ':', '>' -> true
                ')' -> u.count { it == '(' } < u.count { it == ')' }
                ']' -> u.count { it == '[' } < u.count { it == ']' }
                else -> false
            }
            if (!drop) break
            u = u.dropLast(1)
        }
        return u
    }

    /** 可以點開的網址（http/https、有主機名稱）：AI 回的引用來源只留這種，空白或亂碼的不算佐證 */
    fun isWebUrl(u: String) = Regex("(?i)https?://[^\\s/?#@]+\\.[^\\s/?#@]+(?:[/?#]\\S*)?").matches(u.trim())

    /** yt-dlp 能抓影片的網站：先當影片處理；其他網址先讀網頁文字 */
    private val videoHosts = listOf("youtube.com", "youtu.be", "facebook.com", "fb.watch", "fb.com", "instagram.com",
        "tiktok.com", "douyin.com", "x.com", "twitter.com", "bilibili.com", "b23.tv", "vimeo.com", "dailymotion.com",
        "twitch.tv", "weibo.com", "weibo.cn", "xiaohongshu.com", "xhslink.com", "rumble.com", "nicovideo.jp",
        "v.qq.com", "ixigua.com", "kuaishou.com", "ted.com")

    fun isVideoHost(host: String): Boolean {
        val h = host.lowercase().removePrefix("www.")
        return videoHosts.any { h == it || h.endsWith(".$it") }
    }

    /** YouTube 的頻道、播放清單、搜尋結果頁（不是某一支影片） */
    fun isYtList(u: String): Boolean {
        val m = Regex("(?i)^https?://(?:www\\.|m\\.|music\\.)?youtube\\.com(/[^?#]*)?(\\?[^#]*)?").find(u) ?: return false
        if (Regex("[?&]v=").containsMatchIn(m.groupValues[2])) return false
        return Regex("(?i)/?|/(playlist|results|feed(/.*)?|hashtag/.*|(@[^/]+|channel/[^/]+|c/[^/]+|user/[^/]+)" +
            "(/(videos|shorts|streams|featured|playlists|podcasts|releases|about|community|posts))?)/?").matches(m.groupValues[1])
    }

    /** yt-dlp 說「這裡沒有影片」（純文字或純圖片貼文；YouTube 頻道沒有那個分頁） */
    fun isNoVideo(msg: String) = Regex(
        "No video formats found|no video in this post|No video could be found|There'?s no video|Unsupported URL|" +
            "Cannot parse data|No media found|does not contain any video|No video found|does not have an? .{1,80} tab",
        RegexOption.IGNORE_CASE).containsMatchIn(msg)

    // ───── 字幕語言 ─────

    private val zhPref = listOf("zh-Hant", "zh-TW", "zh-HK", "zh", "zh-Hans", "zh-CN")

    /**
     * 選字幕語言。作者上傳的字幕：中文優先，再來是影片原本的語言、英文。
     * 自動字幕：影片原本語言優先（YouTube 自動翻譯的品質差，AI 看得懂外語）。
     */
    fun pickLang(keys0: Collection<String>, auto: Boolean, orig: String?): String? {
        val keys = keys0.filter { it != "live_chat" }
        if (keys.isEmpty()) return null
        if (auto) {
            keys.firstOrNull { it.endsWith("-orig") }?.let { return it }
            if (orig != null) keys.firstOrNull { it == orig }?.let { return it }
        }
        val order = if (auto) listOfNotNull(orig, "en") + zhPref else zhPref + listOfNotNull(orig, "en")
        for (l in order) if (l in keys) return l
        for (l in order) keys.firstOrNull { it.substringBefore("-") == l.substringBefore("-") }?.let { return it }
        return keys[0]
    }

    // ───── 網頁文字 ─────

    data class Page(val title: String, val desc: String, val site: String, val text: String,
                    val images: List<String> = emptyList(), val url: String = "",
                    /** 發布日期（2026-12-20）；網頁沒寫就空的 */
                    val date: String = "") {
        /** 有沒有讀到可以拿來查證的內容 */
        val useful get() = text.length >= 50 || desc.length >= 15
    }

    /** 登入牆、通用介紹之類沒有意義的摘要 */
    private val junkDesc = Regex("Log in|Log into|登入|登录|See posts, photos and more|Create an account|" +
        "JavaScript is not available|Enable JavaScript|請啟用 JavaScript", RegexOption.IGNORE_CASE)

    private fun codePoint(c: Int) = if (Character.isValidCodePoint(c) && c != 0) String(Character.toChars(c)) else null

    fun decodeEntities(s: String): String = Regex("&(#[xX][0-9a-fA-F]+|#\\d+|[a-zA-Z]+);").replace(s) { m ->
        val e = m.groupValues[1]
        when {
            // 超出範圍的編號（&#x110000;）原樣留著：以前會丟例外，整頁都讀不到
            e.startsWith("#x") || e.startsWith("#X") -> e.substring(2).toIntOrNull(16)?.let(::codePoint) ?: m.value
            e.startsWith("#") -> e.substring(1).toIntOrNull()?.let(::codePoint) ?: m.value
            else -> when (e) {
                "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "
                "hellip" -> "…"; "mdash" -> "—"; "ndash" -> "–"; "ldquo" -> "“"; "rdquo" -> "”"
                "lsquo" -> "‘"; "rsquo" -> "’"; "middot" -> "·"; "bull" -> "•"; "copy" -> "©"; "reg" -> "®"
                "deg" -> "°"; "times" -> "×"; "laquo" -> "«"; "raquo" -> "»"; "lsaquo" -> "‹"; "rsaquo" -> "›"; "euro" -> "€"; "yen" -> "¥"; "pound" -> "£"
                "ensp", "emsp", "thinsp" -> " "; "zwnj", "zwj", "shy" -> ""
                else -> m.value
            }
        }
    }

    private fun clean(h: String) = decodeEntities(h.replace(Regex("(?i)<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), ""))
        .replace(Regex("[ \\t\\u00A0]+"), " ").replace(Regex(" *\\n *"), "\n").trim()

    /** HTML 片段轉純文字（換行保留） */
    fun htmlText(h: String) = clean(h)

    fun meta(html: String, name: String): String {
        for (tag in Regex("(?is)<meta\\b[^>]*>").findAll(html)) {
            val t = tag.value
            val key = Regex("(?i)\\b(?:property|name)\\s*=\\s*[\"']([^\"']+)[\"']").find(t)?.groupValues?.get(1) ?: continue
            if (!key.equals(name, true)) continue
            val c = Regex("(?is)\\bcontent\\s*=\\s*(\"([^\"]*)\"|'([^']*)')").find(t) ?: continue
            return clean(c.groupValues[2].ifEmpty { c.groupValues[3] })
        }
        return ""
    }

    /** 從網頁 HTML 抓標題、摘要和內文（新聞、部落格、論壇文章大多可以） */
    fun parsePage(html: String): Page {
        val title = meta(html, "og:title").ifEmpty {
            clean(Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1) ?: "")
        }
        var desc = meta(html, "og:description").ifEmpty { meta(html, "description") }
        if (junkDesc.containsMatchIn(desc)) desc = ""
        val site = meta(html, "og:site_name")

        val ld = jsonLd(html)
        // 批踢踢的「是否年滿 18 歲」頁：不是文章，不能當成讀到了
        if (Regex("(?i)action=\"/ask/over18").containsMatchIn(html)) return Page(title, "", site, "")

        val cut = html.replace(Regex("(?is)<(title|script|style|noscript|svg|header|footer|nav|aside|template|button|select)\\b.*?</\\1\\s*>"), " ")
            .replace(Regex("(?s)<!--.*?-->"), " ")
            .replace(Regex("(?is)<div class=\"push\">.*?</div>"), " ")   // 批踢踢的推文不是文章內容
        // 表單多半是登入、留言框；但有些網站（ASP.NET，很多政府網站）整頁都包在 <form> 裡，拿掉就什麼都沒了
        val noForm = cut.replace(Regex("(?is)<form\\b.*?</form\\s*>"), " ")
        var text = ""
        for (body in listOf(noForm, cut).distinct()) {
            val h = Regex("(?is)<article\\b.*?</article\\s*>").findAll(body).maxByOrNull { it.value.length }?.value
            text = paragraphs(h ?: body)
            if (text.length < SHORT) {
                // 內文不是用 <p> 寫的（批踢踢、很多政府網站用 <div> 和 <br>），或 <article> 只是相關新聞的卡片
                val more = listOfNotNull(h?.let { paragraphs(body) }, blocks(h ?: body), h?.let { blocks(body) }).firstOrNull { it.length >= SHORT }
                if (more != null && more.length > text.length * 2) text = more
            }
            if (text.length >= SHORT) break
        }
        // 內容要跑程式才會出現的網頁：很多新聞網站另外附了一份給搜尋引擎看的全文
        val body = clean(find(ld, "articleBody"))
        if (text.length < 400 && body.length > text.length * 3 / 2) text = body
        if (text.length > 8000) text = text.take(8000) + " …"
        val date = meta(html, "article:published_time").ifEmpty { find(ld, "datePublished") }
            .ifEmpty { itemprop(html, "datePublished") }
        val imgs = listOf(meta(html, "og:image"), meta(html, "twitter:image")).filter { it.startsWith("http") }.distinct()
        return Page(title, desc, site, text, imgs.take(1), meta(html, "og:url"), day(date))
    }

    /** 內文少於這個長度時，試試看別的抓法 */
    private const val SHORT = 120

    /** 用 <p>、標題、清單寫的內文（一般新聞、部落格） */
    private fun paragraphs(h: String): String {
        val seen = HashSet<String>()
        // 太短的多半是選單、按鈕；但文章裡用句號結尾的短句要留（「此為假訊息。」這種更正聲明常常很短）
        return Regex("(?is)<(p|h[1-3]|li|blockquote)\\b[^>]*>(.*?)</\\1\\s*>").findAll(h)
            .map { it.groupValues[1].lowercase() to clean(it.groupValues[2]) }
            .filter { (tag, t) -> (t.length >= 8 || (tag in setOf("p", "blockquote") && sentence.matches(t))) &&
                !junkDesc.containsMatchIn(t) && seen.add(t) }
            .joinToString("\n") { it.second }
    }

    private val sentence = Regex(".{2,}[。！？!?]$")
    private val blockTag = Regex("(?i)</?(?:div|p|br|li|ul|ol|dl|dt|dd|tr|td|th|table|section|article|main|h[1-6]|blockquote|figure|figcaption|pre|hr|form|label)\\b[^>]*>")

    /** 不靠 <p>：把所有區塊標籤當成換行，去掉整行都是連結的（選單、相關新聞） */
    private fun blocks(h: String): String {
        val a = h.replace(Regex("(?is)<a\\b[^>]*>(.*?)</a\\s*>")) { "\u0001" + it.groupValues[1].replace(Regex("<[^>]+>"), "") + "\u0002" }
        val seen = HashSet<String>()
        var prev = 0   // 上一行（空行不算）留下來的字數
        return clean(blockTag.replace(a, "\n")).lines().filter { it.isNotBlank() }.mapNotNull { l ->
            val link = Regex("\u0001[^\u0002]*").findAll(l).sumOf { it.value.length - 1 }
            val t = l.replace("\u0001", "").replace("\u0002", "").trim()
            // 接在長句後面的短行多半是斷行斷出來的（「him.」），不能漏；整行是網址的常常是文章附的出處
            t.takeIf { (it.length >= 6 || sentence.matches(it) || prev >= 15 && link == 0 && it.any(Char::isLetterOrDigit)) &&
                (link * 10 < it.length * 7 || it.startsWith("http")) && !junkDesc.containsMatchIn(it) && seen.add(it) }
                .also { prev = it?.length ?: 0 }
        }.joinToString("\n")
    }

    /** 網頁裡給搜尋引擎看的資料（JSON-LD） */
    private fun jsonLd(html: String): List<Any> =
        Regex("(?is)<script\\b[^>]*application/ld\\+json[^>]*>(.*?)</script\\s*>").findAll(html)
            .mapNotNull { m -> runCatching { JSONTokener(m.groupValues[1].trim()).nextValue() }.getOrNull() }.toList()

    /** 在 JSON-LD 裡找第一個叫 [key] 的文字欄位 */
    private fun find(o: Any?, key: String): String = when (o) {
        is JSONObject -> (o.opt(key) as? String)?.trim()?.ifEmpty { null }
            ?: o.keys().asSequence().map { find(o.opt(it), key) }.firstOrNull { it.isNotEmpty() }
        is JSONArray -> (0 until o.length()).asSequence().map { find(o.opt(it), key) }.firstOrNull { it.isNotEmpty() }
        is List<*> -> o.asSequence().map { find(it, key) }.firstOrNull { it.isNotEmpty() }
        else -> null
    }.orEmpty()

    private fun itemprop(html: String, name: String): String =
        Regex("(?is)<[^>]+\\bitemprop\\s*=\\s*[\"']$name[\"'][^>]*>").find(html)?.value?.let { t ->
            Regex("(?i)\\b(?:content|datetime)\\s*=\\s*[\"']([^\"']+)").find(t)?.groupValues?.get(1)
        }.orEmpty()

    /** 2026-12-19T23:30:00Z → 使用者時區的日期 2026-12-20；看不懂的時間格式只取日期部分，沒有日期就空的 */
    internal fun day(iso: String, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        val m = Regex("^(\\d{4}-\\d{2}-\\d{2})(?:[T ](\\d{2}:\\d{2})(?::\\d{2})?(?:\\.\\d+)?\\s*(Z|[+-]\\d{2}:?\\d{2})?)?").find(iso.trim()) ?: return ""
        val (d, t, z) = m.destructured
        if (t.isEmpty() || z.isEmpty()) return d
        return runCatching {
            val off = if (z == "Z") "+0000" else z.replace(":", "")
            val at = java.text.SimpleDateFormat("yyyy-MM-dd HH:mmZ", java.util.Locale.US).parse("$d $t$off")!!
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { timeZone = zone }.format(at)
        }.getOrDefault(d)
    }

    // ───── 擋機器人、社群貼文 ─────

    /** 只有驗證頁才有的程式碼 */
    private val botCode = Regex("cf-chl-|_cf_chl_opt|challenge-platform/h/\\w+/orchestrate|captcha-delivery|px-captcha|_Incapsula_Resource",
        RegexOption.IGNORE_CASE)
    /** 驗證頁會寫的字：正常文章也可能提到，所以頁面上幾乎沒有別的字時才算 */
    private val botText = Regex("Just a moment\\.\\.\\.|Attention Required! \\| Cloudflare|Verify you are human|Checking your browser|" +
        "Pardon Our Interruption|Access Denied|Are you a robot|請完成安全驗證|请完成安全验证|DDoS protection by", RegexOption.IGNORE_CASE)
    private val codeBlock = Regex("(?is)<(script|style)\\b.*?</\\1>|<[^>]*>")

    /**
     * 是不是「請證明你不是機器人」的頁面。Cloudflare 在正常網頁裡也會放一段偵測程式
     * （challenge-platform/scripts/jsd），以前看到就當成被擋，批踢踢這類網站明明讀到了卻被丟掉。
     */
    fun isBotWall(code: Int, html: String): Boolean {
        if (code == 403 || code == 429 || code == 503) return true
        if (html.length >= 60_000) return false
        return botCode.containsMatchIn(html) ||
            botText.containsMatchIn(html) && codeBlock.replace(html, " ").replace(Regex("\\s+"), " ").length < 1200
    }

    /** 社群網站：貼文通常很短，圖片才是重點，順便把貼文圖片抓下來給 AI 看 */
    private val socialHosts = listOf("facebook.com", "fb.com", "threads.net", "threads.com", "instagram.com", "x.com",
        "twitter.com", "weibo.com", "weibo.cn", "xiaohongshu.com", "plurk.com", "dcard.tw", "ptt.cc", "reddit.com",
        "tiktok.com", "line.me", "bsky.app", "mastodon.social", "linkedin.com")

    fun isSocialHost(host: String): Boolean {
        val h = host.lowercase().removePrefix("www.").removePrefix("m.")
        return socialHosts.any { h == it || h.endsWith(".$it") }
    }

    fun isFacebook(host: String): Boolean {
        val h = host.lowercase()
        return listOf("facebook.com", "fb.com", "fb.watch").any { h == it || h.endsWith(".$it") }   // notfacebook.com 不是
    }

    /** FB 官方的「嵌入貼文」網址：公開貼文不用登入就看得到全文 */
    fun fbEmbedUrl(post: String) = "https://www.facebook.com/plugins/post.php?href=" +
        java.net.URLEncoder.encode(fbPostUrl(post), "UTF-8") + "&show_text=true&width=500"

    /** 網址裡有「標題縮寫」時（/posts/looks-like-…/123/），嵌入頁會說貼文不存在，要拿掉（實測） */
    fun fbPostUrl(u: String) = u.replace(Regex("(/posts/)[^/?#]+/((?:\\d+|pfbid\\w+))/?(?=$|[?#])"), "$1$2")

    data class FbPost(val author: String, val time: Long, val text: String, val images: List<String>)

    /** 解析 FB 嵌入貼文頁：作者、發文時間、內文、貼文圖片（不含大頭貼） */
    fun parseFbEmbed(html: String): FbPost? {
        val m = Regex("(?is)data-testid=\"post_message\"[^>]*>(.*?)</div>\\s*</div>").find(html)
            ?: Regex("(?is)class=\"[^\"]*userContent[^\"]*\"[^>]*>(.*?)</div>").find(html)
        val text = m?.groupValues?.get(1)?.let {
            clean(it.replace(Regex("(?i)</p>\\s*<p>"), "\n").replace(Regex("(?is)<span class=\"text_exposed_hide\".*?</span>"), ""))
        }.orEmpty()
        val author = Regex("(?is)<span class=\"_2_79[^\"]*\"[^>]*>(.*?)</span>").find(html)?.groupValues?.get(1)?.let { clean(it) }.orEmpty()
        val time = Regex("data-utime=\"(\\d+)\"").find(html)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val imgs = Regex("(?is)<img[^>]+class=\"[^\"]*(?:_1p6f|scaledImageFit|_46-i)[^\"]*\"[^>]*>").findAll(html)
            .mapNotNull { Regex("src=\"([^\"]+)\"").find(it.value)?.groupValues?.get(1) }
            .map { decodeEntities(it) }
            .filter { "scontent" in it && "rsrc.php" !in it && !Regex("/[sp]\\d+x\\d+/").containsMatchIn(it) }   // 不要大頭貼、圖示
            .distinct().take(4).toList()
        if (text.isEmpty() && imgs.isEmpty()) return null
        return FbPost(author, time, text, imgs)
    }

    // ───── 聽寫品質 ─────

    /**
     * 模型遇到聽不懂的語言常會卡住，一直重複同一兩個字（例如「ล้ล้ล้…」「R.N.R.N.…」）。
     * 把連續重複 6 次以上的片段縮短，回傳（整理後的文字, 被縮掉的比例）。
     * 數字不縮：1000000 元的 6 個 0 是金額，不是模型卡住（以前會變成「100…元」）。
     */
    fun collapseRepeats(t: String): Pair<String, Double> {
        if (t.isEmpty()) return t to 0.0
        val re = Regex("(.{1,6}?)\\1{5,}", RegexOption.DOT_MATCHES_ALL)
        var removed = 0
        val out = re.replace(t) { m ->
            val unit = m.groupValues[1]
            if (unit.isBlank() || unit.any { it.isDigit() || it in "零〇" }) return@replace m.value
            removed += m.value.length - unit.length * 2
            unit + unit + "…"
        }
        return out to removed.toDouble() / t.length
    }

    // ───── 語言、社群回覆 ─────

    /** yt-dlp 給的影片語言（en-US、zh-Hant、iw…）轉成 Whisper 用的兩碼代號；不確定就回 null */
    fun whisperLang(orig: String?): String? {
        val c = orig?.lowercase()?.split('-', '_')?.firstOrNull()?.trim() ?: return null
        val code = when (c) { "iw" -> "he"; "in" -> "id"; "ji" -> "yi"; "jw" -> "jv"; else -> c }
        return if (Regex("[a-z]{2}").matches(code)) code else null
    }

    /**
     * AI 回答最後的「💬 …」段落：可以直接貼到社群留言的短回覆。
     * 回傳去掉 Markdown 符號的純文字；沒有這段就回 null。
     */
    fun socialReply(answer: String): String? {
        val lines = answer.replace("\r", "").lines()
        val i = lines.indexOfLast { it.trimStart('#', ' ', '*', '>').startsWith("💬") }
        if (i < 0) return null
        val head = lines[i].trimStart('#', ' ', '*', '>').removePrefix("💬").trim().trim('*')
        // 整段被引號包起來才拿掉引號：「『喝熱水治癌』是假的」開頭的引號是內容的一部分
        fun unquote(t: String): String {
            val close = mapOf('"' to '"', '「' to '」', '『' to '』', '“' to '”')[t.firstOrNull()] ?: return t
            return if (t.length > 2 && t.last() == close && t.indexOf(close, 1) == t.length - 1) t.substring(1, t.length - 1) else t
        }
        fun clean(t: String) = t.removePrefix(">").trim().replace(Regex("\\*\\*(.+?)\\*\\*"), "$1")
        val out = ArrayList<String>()
        // 標題同一行後面就接著回覆（「💬 社群回覆：……」）。結尾是冒號的是引言（「可以這樣回：」），不是回覆
        val sameLine = head.substringAfter('：', "").ifEmpty { head.substringAfter(": ", "") }.trim()
        val inline = sameLine.isNotEmpty() && !sameLine.endsWith("：") && !sameLine.endsWith(":")
        if (inline && sameLine.length > 15) out.add(clean(sameLine))
        for (l in lines.drop(i + 1)) {
            val t = l.trim()
            if (t.startsWith("#") || t.startsWith("📚") || Regex("^(-{3,}|\\*{3,}|_{3,})$").matches(t)) break
            // 回覆放在「來源」前面：AI 沒空行就接著列來源時，到來源標題為止
            if (Sources.isHead(t)) break
            // 回覆是一小段：拿到內容後遇到空行就停（後面多半是 AI 加的其他說明）
            if (t.isEmpty()) { if (out.any { it.isNotEmpty() }) break else continue }
            out.add(clean(t))
        }
        // 社群回覆是要直接貼出去的純文字：[文字](網址) 換成「文字 網址」
        fun finish(t: String) = unquote(Links.md.replace(t.trim()) { m ->
            val (label, link) = m.destructured
            if (Sources.numTitle(label) || label == link) link else "$label $link"
        }).trim()
        val r = finish(out.joinToString("\n").replace(Regex("\n{3,}"), "\n\n"))
        // 很短的回覆只寫在標題同一行（「💬 社群回覆：這則消息尚未證實。」），後面沒有別的
        if (r.isEmpty() && inline) return finish(clean(sameLine)).ifEmpty { null }
        return r.ifEmpty { null }
    }
}
