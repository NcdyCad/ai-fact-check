package tw.v2t.app

/**
 * AI 回答的來源：
 * ・AI 自己在回答裡寫的網址，拿去比對 API 實際搜尋到的結果（AI 可能記錯、編出網址）
 * ・回答最後 AI 列的「來源」和 API 回傳的引用合併成一份清單，畫面上不會出現兩次
 * ・依網域標出來源類型（官方、查核、學術、新聞、社群）：只描述資料的性質，不代表內容一定可信
 */
object Sources {

    /**
     * 比對結果。FOUND：搜尋結果裡有這一頁；SITE：只知道搜尋時用過這個網站（Gemini 只給網域）；
     * NOT_FOUND：搜尋結果裡沒有；UNCHECKED：這次沒有搜尋結果可以比對（沒上網查、搜尋失敗）
     */
    enum class Check(val warn: Boolean) { FOUND(false), SITE(false), NOT_FOUND(true), UNCHECKED(true) }

    enum class Kind { FACTCHECK, OFFICIAL, ACADEMIC, NEWS, SOCIAL }

    /** 清單上的一個來源。url 空字串：AI 列了名稱但沒有網址。check null：不比對（API 給的、或舊版存的回答） */
    data class Item(val title: String, val url: String, val check: Check?, val kind: Kind?)

    /** listed：AI 在回答最後列的；more：API 回傳、AI 沒列到的 */
    data class Merged(val listed: List<Item>, val more: List<Item>) {
        val isEmpty get() = listed.isEmpty() && more.isEmpty()
    }

    /** 回答拆開：正文（去掉最後的來源清單）、AI 列的來源（標題, 網址） */
    data class Split(val body: String, val listed: List<Pair<String, String>>)

    // ───── 網址比對 ─────

    /** 主機、路徑、?參數、#片段。整個字串都要是網址：中間有空白或反斜線的不比對 */
    private val urlRe = Regex("^(?i)(https?)://([^/?#\\s\\\\]+)([^?#\\s\\\\]*)(\\?[^#\\s]*)?(#\\S*)?$")
    /** 追蹤用的參數：同一頁加了這些還是同一頁（OpenAI 會在網址後面加 utm_source=openai） */
    private val trackParam = Regex("^(utm_\\w+|fbclid|gclid|igshid|igsh|mc_cid|mc_eid|ref_src|ocid)$", RegexOption.IGNORE_CASE)
    /** si 只有在這些網站是分享追蹤碼；別的網站可能是真的參數 */
    private val siHosts = setOf("youtube.com", "youtu.be", "music.youtube.com", "open.spotify.com")
    private val domainRe = Regex("^[a-z0-9-]+(\\.[a-z0-9-]+)+$", RegexOption.IGNORE_CASE)

    /** 搜尋服務自己的轉址網域：看不出真正的網頁，只能看標題（Gemini 的標題是網域） */
    private val redirectHosts = setOf("vertexaisearch.cloud.google.com")

    /** gov.tw、com.tw、co.uk 這種「大家共用的網域尾巴」：不是一個網站 */
    private val publicSuffix = Regex("^(com|org|net|edu|gov|gob|gouv|govt|mil|idv|co|ac|go|or|ne|gv)\\.[a-z]{2}$")
    /** 每個人各有一個子網域的平台：a.blogspot.com 和 b.blogspot.com 是不同人的網站 */
    private val sharedHosts = setOf("blogspot.com", "pixnet.net", "wordpress.com", "medium.com", "substack.com", "github.io",
        "weebly.com", "wixsite.com", "tumblr.com", "google.com", "naver.com", "yahoo.com")

    /** 網域正規化：小寫、去掉帳號密碼和連接埠，www.／m.／amp. 這些同一個網站的前綴也去掉 */
    fun normHost(h0: String): String {
        val a = h0.lowercase().substringAfterLast('@')
        var h = (if (a.startsWith("[")) a.substringBefore(']') + "]" else a.substringBefore(':')).trimEnd('.')
        for (p in listOf("www.", "m.", "mobile.", "amp.")) if (h.startsWith(p) && h.count { it == '.' } >= 2) {
            val rest = h.removePrefix(p)
            // www.gov.tw 是一個網站，去掉 www. 會變成所有的政府網域
            if (publicSuffix.matches(rest)) break
            h = rest
        }
        return h
    }

    /**
     * 網址正規化（比對用）：http／https、前綴、結尾的 /、追蹤參數、一般文字的 %編碼都不影響是不是同一頁。
     * 會讓「不同的頁」變成一樣的都要保留：編碼過的分隔符號（%2F 不是 /）、不是 UTF-8 的編碼（Big5 網址）、
     * 連接埠、#/ 和 #! 開頭的片段（有些網站用它分頁）。
     */
    fun norm(u: String): String? {
        val m = urlRe.find(u.trim()) ?: return null
        val host = normHost(m.groupValues[2]).ifEmpty { return null }
        val port = Regex(":(\\d+)$").find(m.groupValues[2])?.groupValues?.get(1)?.takeIf { it != "80" && it != "443" }
        val path = decode(m.groupValues[3], PATH_KEEP).trimEnd('/')
        val q = m.groupValues[4].removePrefix("?").split('&').filter { p ->
            val k = p.substringBefore('=')
            p.isNotEmpty() && !trackParam.matches(k) && !(k == "si" && host in siHosts)
        }.map { decode(it, QUERY_KEEP) }.sorted().joinToString("&")
        val frag = m.groupValues[5].takeIf { it.startsWith("#/") || it.startsWith("#!") }.orEmpty()
        return host + (if (port != null) ":$port" else "") + path + (if (q.isEmpty()) "" else "?$q") + decode(frag, PATH_KEEP).trimEnd('/')
    }

    private fun hostOfNorm(n: String) = n.substringBefore('/').substringBefore('?').substringBefore('#')

    /** 解開之後意思會變的字元：維持 %XX 的寫法 */
    private const val PATH_KEEP = "/?#%;\\"
    private const val QUERY_KEEP = "&=+#%;\\"

    /**
     * %E5%8F%B0 → 台。只解開合法的 UTF-8；解不開的（Big5 網址、壞掉的編碼）和 [keep] 裡的分隔符號
     * 維持 %XX（統一成大寫）。以前全部硬解，壞掉的都變成同一個「�」，不同的頁就被當成同一頁。
     */
    private fun decode(s: String, keep: String): String {
        if ('%' !in s) return s
        fun hex(i: Int): Int {
            if (i + 2 >= s.length || s[i] != '%') return -1
            val a = Character.digit(s[i + 1], 16); val b = Character.digit(s[i + 2], 16)
            return if (a < 0 || b < 0 || s[i + 1].code > 127 || s[i + 2].code > 127) -1 else a * 16 + b
        }
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val b = hex(i)
            if (b < 0) { out.append(s[i++]); continue }
            val n = when { b < 0x80 -> 1; b in 0xC2..0xDF -> 2; b in 0xE0..0xEF -> 3; b in 0xF0..0xF4 -> 4; else -> 0 }
            val bytes = ByteArray(n)
            var ok = n > 0
            for (k in 0 until n) { val x = hex(i + k * 3); if (x < 0) { ok = false; break }; bytes[k] = x.toByte() }
            val t = if (!ok) null else runCatching {
                Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
            }.getOrNull()
            if (t != null && !(n == 1 && (b <= 0x20 || b == 0x7F || t[0] in keep))) { out.append(t); i += n * 3 }
            else { out.append(String.format("%%%02X", b)); i += 3 }
        }
        return out.toString()
    }

    /**
     * 拿 AI 寫的網址比對這次實際搜尋到的資料。
     * seen：API 回傳的搜尋結果與引用網址，Gemini 另外加上只有網域的標題；null = 舊版存的回答，不比對
     */
    class Checker(private val search: Search, seen: List<String>?) {
        private val on = seen != null
        private val pages = HashSet<String>()
        private val sites = HashSet<String>()

        init {
            seen?.forEach { s0 ->
                val s = s0.trim()
                if (s.startsWith("http://", true) || s.startsWith("https://", true)) norm(s)?.let { pages += it }
                else if (domainRe.matches(s)) sites += normHost(s)
            }
        }

        fun check(u: String): Check? {
            if (!on) return null
            if (search != Search.DONE || (pages.isEmpty() && sites.isEmpty())) return Check.UNCHECKED
            val n = norm(u) ?: return Check.NOT_FOUND
            if (n in pages) return Check.FOUND
            val h = hostOfNorm(n)
            // 子網域也算同一個網站；gov.tw 這種共用的尾巴、每人一個子網域的平台不算
            val same = sites.any { h == it || (h.endsWith(".$it") && !publicSuffix.matches(it) && it !in sharedHosts) }
            return if (same) Check.SITE else Check.NOT_FOUND
        }
    }

    // ───── 拆出 AI 列的來源 ─────

    /** 「來源」標題（各語言），後面可以接冒號 */
    private val headRe = Regex("^(來源|来源|參考資料|参考资料|資料來源|资料来源|參考來源|参考来源|Sources?|References?|出典|参考資料|출처|참고 자료|" +
        "Fuentes|Fontes|Quellen|Sumber|Nguồn|Nguồn tham khảo|แหล่งที่มา|แหล่งอ้างอิง)\\s*[:：]?\\s*(.*)$", RegexOption.IGNORE_CASE)
    private val listy = Regex("^(\\d+[.)、]|[-*+•・]|\\[\\d+])\\s*\\S")
    private val sepRe = Regex("^(-{3,}|\\*{3,}|_{3,})$")

    /** 這一行是「來源」標題的話，回傳標題後面同一行的文字（只有標題就是空字串）；不是就 null */
    private fun headRest(line: String): String? {
        var t = line.trim().trimStart('#', '>', ' ').trim('*', '_', ' ')
        for (e in listOf("📚", "🔗", "📎", "📖", "📑")) t = t.removePrefix(e)
        t = t.trim().trim('*', '_', ' ')
        val m = headRe.matchEntire(t) ?: return null
        return m.groupValues[2].trim().trim('*', '_', ' ')
    }

    /** 只有「來源」標題、後面沒有別的字（社群回覆在這裡結束） */
    fun isHead(line: String) = headRest(line) == ""

    /** 只有編號、不是真的標題（Grok 的引用標題是 "1"、"2"） */
    fun numTitle(s: String) = Regex("\\[*\\d*\\]*").matches(s.trim())

    private fun cleanTitle(s: String) = s.trim()
        .replace(Regex("^(\\d+[.)、]|[-*+•・]|\\[\\d+])\\s*"), "")
        .replace("**", "").replace("__", "")
        .trim().trim('—', '–', '-', ':', '：', '|', '｜', '(', ')', '（', '）', '<', '>', ',', '，', '·', ' ')

    /**
     * 把回答最後的「來源」清單拆出來。找不到清單、或清單裡一個網址都沒有，就原樣回傳（不動正文）。
     * 清單後面如果還有別的段落（不是清單的一行），那些留在正文。
     */
    fun split(text: String): Split {
        val lines = text.replace("\r", "").lines()
        var h = -1
        for (i in lines.indices.reversed()) {
            val r = headRest(lines[i]) ?: continue
            // 「Sources say…」這種句子不是標題：標題同一行後面有字的話，要是網址才算
            if (r.isEmpty() || Links.bare.containsMatchIn(r)) { h = i; break }
        }
        if (h < 0) return Split(text, emptyList())

        val items = ArrayList<Pair<String, String>>()
        var pending: String? = null   // 「1. 標題」下一行才是網址
        fun flush() { pending?.let { items += it to "" }; pending = null }
        fun take(t: String): Boolean {
            val links = Links.md.findAll(t).toList()
            if (links.isNotEmpty()) {
                flush()
                links.forEach { items += cleanTitle(it.groupValues[1]) to Links.trimUrl(it.groupValues[2]) }
                return true
            }
            val urls = Links.bare.findAll(t).map { Links.trimUrl(it.value) }.toList()
            if (urls.isNotEmpty()) {
                val rest = cleanTitle(Links.bare.replace(t, " "))
                val p = pending
                if (rest.isEmpty() && p != null) { pending = null; items += p to urls[0] } else { flush(); items += rest to urls[0] }
                urls.drop(1).forEach { items += "" to it }
                return true
            }
            if (listy.containsMatchIn(t)) { flush(); pending = cleanTitle(t); return true }
            return false
        }

        headRest(lines[h])!!.takeIf { it.isNotEmpty() }?.let { take(it) }
        var j = h + 1
        while (j < lines.size) {
            val t = lines[j].trim()
            if (t.isNotEmpty() && !take(t)) break
            j++
        }
        flush()
        if (items.none { it.second.isNotEmpty() }) return Split(text, emptyList())

        val before = lines.subList(0, h).toMutableList()
        while (before.isNotEmpty() && (before.last().isBlank() || sepRe.matches(before.last().trim()))) before.removeAt(before.size - 1)
        val after = lines.subList(j, lines.size)
        val body = (if (after.any { it.isNotBlank() }) before + "" + after else before).joinToString("\n").trim()
        val listed = items.filter { it.first.isNotEmpty() || it.second.isNotEmpty() }
            // 標題只有編號（[1]、[[1]]）的不是標題，改用網域
            .map { (t, u) -> t.takeUnless { numTitle(it) }.orEmpty().ifEmpty { Markdown.host(u).ifEmpty { u } } to u }
            .distinctBy { norm(it.second) ?: it.first }
        return Split(body, listed)
    }

    /** AI 列的放前面（照 AI 排的順序），API 回傳、AI 沒列到的放後面；總共最多 20 個 */
    fun merge(listed: List<Pair<String, String>>, api: List<Pair<String, String>>, ck: Checker): Merged {
        val a = listed.take(10).map { (t, u) ->
            Item(t, u, if (u.isEmpty()) null else ck.check(u), if (u.isEmpty()) null else kind(u, t))
        }
        val have = a.mapNotNull { norm(it.url) }.toSet()
        val b = api.filter { norm(it.second).let { n -> n == null || n !in have } }
            .take(20 - a.size).map { (t, u) -> Item(t, u, null, kind(u, t)) }
        return Merged(a, b)
    }

    // ───── 來源類型 ─────

    private val FACTCHECK = setOf(
        "tfc-taiwan.org.tw", "mygopen.com", "cofacts.tw", "cofacts.g0v.tw", "rumtoast.com", "factcheck.afp.com",
        "snopes.com", "politifact.com", "fullfact.org", "factcheck.org", "leadstories.com", "healthfeedback.org",
        "sciencefeedback.co", "checkyourfact.com", "truthorfiction.com", "piyao.org.cn", "factcheckcenter.jp", "infact.press",
        "factcheck.snu.ac.kr", "newstof.com", "maldita.es", "newtral.es", "factly.in", "boomlive.in", "africacheck.org",
        "chequeado.com", "aosfatos.org", "teyit.org", "verafiles.org", "misbar.com")
    /** 綜合媒體裡的查核專區：網域＋路徑開頭 */
    private val FACTCHECK_PATHS = listOf(
        "reuters.com" to "/fact-check", "apnews.com" to "/hub/ap-fact-check", "apnews.com" to "/article/fact-check",
        "correctiv.org" to "/faktencheck", "aap.com.au" to "/factcheck", "usatoday.com" to "/story/news/factcheck",
        "liberation.fr" to "/checknews", "lemonde.fr" to "/les-decodeurs")
    private val ACADEMIC = setOf(
        "doi.org", "ncbi.nlm.nih.gov", "nature.com", "science.org", "thelancet.com", "nejm.org", "bmj.com",
        "jamanetwork.com", "sciencedirect.com", "springer.com", "wiley.com", "plos.org", "arxiv.org", "biorxiv.org",
        "medrxiv.org", "cochranelibrary.com", "cochrane.org", "cell.com", "pnas.org", "frontiersin.org", "mdpi.com",
        "academic.oup.com", "tandfonline.com", "sagepub.com", "ssrn.com", "jstor.org", "scholar.google.com",
        "semanticscholar.org", "researchgate.net", "airitilibrary.com")
    private val OFFICIAL = setOf("un.org", "europa.eu", "worldbank.org", "imf.org", "oecd.org")
    /** .gov、.gov.tw、.go.jp、.gouv.fr、.gob.mx、.govt.nz、.gc.ca、.int 這類政府或國際組織網域 */
    private val officialRe = Regex("(^|\\.)(gov|mil)(\\.[a-z]{2})?$|\\.(go|gouv|gob|govt|gv)\\.[a-z]{2}$|\\.gc\\.ca$|\\.admin\\.ch$|\\.int$")
    private val academicRe = Regex("\\.edu(\\.[a-z]{2})?$|\\.ac\\.[a-z]{2}$")
    private val NEWS = setOf(
        // 台灣、港澳、中國、星馬
        "cna.com.tw", "focustaiwan.tw", "pts.org.tw", "udn.com", "ltn.com.tw", "chinatimes.com", "ettoday.net", "setn.com",
        "tvbs.com.tw", "storm.mg", "thenewslens.com", "twreporter.org", "cw.com.tw", "mirrormedia.mg", "rti.org.tw",
        "ftvnews.com.tw", "nownews.com", "cts.com.tw", "ttv.com.tw", "businessweekly.com.tw", "commonhealth.com.tw",
        "upmedia.mg", "taiwannews.com.tw", "taipeitimes.com", "news.yahoo.com", "today.line.me", "rthk.hk", "hk01.com",
        "mingpao.com", "scmp.com", "hongkongfp.com", "xinhuanet.com", "news.cn", "people.com.cn", "chinadaily.com.cn",
        "cctv.com", "thepaper.cn", "caixin.com", "bjnews.com.cn", "zaobao.com", "zaobao.com.sg", "straitstimes.com",
        "channelnewsasia.com",
        // 國際
        "reuters.com", "apnews.com", "afp.com", "bbc.com", "bbc.co.uk", "nytimes.com", "theguardian.com",
        "washingtonpost.com", "wsj.com", "ft.com", "economist.com", "bloomberg.com", "cnn.com", "npr.org", "cbsnews.com",
        "nbcnews.com", "abcnews.go.com", "abc.net.au", "usatoday.com", "latimes.com", "time.com", "theatlantic.com",
        "politico.com", "axios.com", "newsweek.com", "foxnews.com", "cnbc.com", "news.sky.com", "independent.co.uk",
        "telegraph.co.uk", "aljazeera.com", "voanews.com", "voachinese.com", "rfa.org", "dw.com", "france24.com", "rfi.fr",
        "lemonde.fr", "lefigaro.fr", "elpais.com", "spiegel.de", "zeit.de", "faz.net", "sueddeutsche.de", "tagesschau.de",
        "nhk.or.jp", "asahi.com", "yomiuri.co.jp", "mainichi.jp", "nikkei.com", "jiji.com", "kyodonews.net", "yna.co.kr",
        "kbs.co.kr", "mbc.co.kr", "sbs.co.kr", "chosun.com", "joongang.co.kr", "donga.com", "hani.co.kr", "khan.co.kr",
        "vnexpress.net", "tuoitre.vn", "thanhnien.vn", "bangkokpost.com", "thairath.co.th", "kompas.com", "detik.com",
        "tempo.co", "folha.uol.com.br", "globo.com", "clarin.com")
    private val SOCIAL = setOf(
        "facebook.com", "fb.com", "fb.watch", "instagram.com", "threads.net", "threads.com", "x.com", "twitter.com",
        "youtube.com", "youtu.be", "tiktok.com", "douyin.com", "weibo.com", "weibo.cn", "xiaohongshu.com", "xhslink.com",
        "bilibili.com", "b23.tv", "line.me", "ptt.cc", "dcard.tw", "reddit.com", "t.me", "linkedin.com", "pinterest.com",
        "vk.com", "blog.naver.com", "cafe.naver.com", "note.com", "medium.com", "substack.com", "blogspot.com", "pixnet.net",
        "mobile01.com", "lihkg.com", "zhihu.com", "quora.com", "truthsocial.com", "bsky.app", "story.kakao.com")

    /** 依網域判斷來源類型；Gemini 的轉址網址用標題（網域）判斷；看不出來就 null */
    fun kind(url: String, title: String = ""): Kind? {
        val n = norm(url) ?: return null
        var h = hostOfNorm(n)
        var path = n.removePrefix(h).lowercase()
        if (h in redirectHosts) {
            h = normHost(title.trim()); path = ""
            if (!domainRe.matches(h)) return null
        }
        fun on(d: Set<String>) = d.any { h == it || h.endsWith(".$it") }
        return when {
            on(FACTCHECK) || FACTCHECK_PATHS.any { (d, p) -> (h == d || h.endsWith(".$d")) && path.startsWith(p) } -> Kind.FACTCHECK
            on(ACADEMIC) -> Kind.ACADEMIC
            on(OFFICIAL) || officialRe.containsMatchIn(h) -> Kind.OFFICIAL
            academicRe.containsMatchIn(h) -> Kind.ACADEMIC
            on(NEWS) -> Kind.NEWS
            on(SOCIAL) -> Kind.SOCIAL
            else -> null
        }
    }
}
