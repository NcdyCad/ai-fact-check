package tw.v2t.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tw.v2t.app.Sources.Check
import java.util.TimeZone

/** 1.0.7：貼文核對、來源網址核對、網頁內文、連結、停用的模型 */
class V107Test {

    // ───── YouTube 貼文：一定要是使用者給的那一則 ─────

    private fun page(id: String, vararg posts: String) =
        """<meta property="og:url" content="https://www.youtube.com/post/$id"><script>var ytInitialData = {"c":[${posts.joinToString(",")}]};</script>"""
    private fun post(id: String, t: String) = """{"post":{"backstagePostRenderer":{"postId":"$id","contentText":{"runs":[{"text":"$t"}]}}}}"""

    @Test fun picksThePostThatWasAskedFor() {
        val html = page("UgkxTARGET", post("UgkxOTHER", "別的貼文"), post("UgkxTARGET", "目標貼文"))
        assertEquals("目標貼文", YtPost.parse(html, "UgkxTARGET")!!.text)
    }

    @Test fun otherPostsAreNotAccepted() {
        assertNull(YtPost.parse(page("UgkxOTHER", post("UgkxOTHER", "別的貼文")), "UgkxTARGET"))
        // 分享預覽的摘要也要是同一則
        val og = """<meta property="og:url" content="https://www.youtube.com/post/UgkxOTHER"><meta property="og:description" content="別則的摘要">"""
        assertNull(YtPost.parse(og, "UgkxTARGET"))
    }

    @Test fun repostUsesItsOwnIdNotTheOriginal() {
        val share = """{"post":{"sharedPostRenderer":{"postId":"UgkxSHARE","publishedTimeText":{"runs":[{"text":"分享時間：3 天前"}]},"content":{"runs":[{"text":"看這個"}]},
            "originalPost":{"backstagePostRenderer":{"postId":"UgkxORIG","contentText":{"runs":[{"text":"原文"}]}}}}}}"""
        val p = YtPost.parse(page("UgkxSHARE", share), "UgkxSHARE")!!
        assertEquals("看這個", p.text); assertEquals("原文", p.shared!!.text); assertEquals("3 天前", p.date)
    }

    // ───── 來源網址核對：不同的頁不能當成同一頁 ─────

    private fun check(seen: String, url: String) = Sources.Checker(Search.DONE, listOf(seen)).check(url)
    private fun differ(a: String, b: String) {
        assertNotEquals("$a ≠ $b", Sources.norm(a), Sources.norm(b))
        assertNotEquals(Check.FOUND, check(a, b)); assertNotEquals(Check.FOUND, check(b, a))
    }
    private fun same(a: String, b: String) = assertEquals(Sources.norm(a), Sources.norm(b))

    @Test fun differentPagesStayDifferent() {
        differ("https://a.example/%B0%AA%B6%AF", "https://a.example/%A4%A4%A4%E5")   // Big5：以前都變成「����」
        differ("https://a.example/a%2Fb", "https://a.example/a/b")
        differ("https://a.example/a%3Fid=1", "https://a.example/a?id=1")
        differ("https://a.example/a%23x", "https://a.example/a#x")
        differ("https://a.example/s?a=1%26b=2", "https://a.example/s?a=1&b=2")
        differ("https://a.example/s?q=a%2Bb", "https://a.example/s?q=a+b")
        differ("https://a.example/#/news/1", "https://a.example/#/news/2")
        differ("https://a.example/#!/1", "https://a.example/#!/2")
        differ("https://a.example/%+5x", "https://a.example/%05x")
        differ("https://a.example/%2541", "https://a.example/%41")
        differ("https://a.example:8443/x", "https://a.example/x")
        differ("https://a.example/x?si=1", "https://a.example/x?si=2")
    }

    @Test fun samePageWrittenDifferently() {
        same("https://a.example/%E5%8F%B0%E7%81%A3", "https://a.example/台灣")
        same("https://a.example/%b0%aa", "https://a.example/%B0%AA")
        same("http://www.a.example/x/", "https://a.example/x?utm_source=openai")
        same("https://a.example/x#part-2", "https://a.example/x")
        same("https://a.example:443/x", "https://a.example/x")
        same("https://a.example/s?b=2&a=1", "https://a.example/s?a=1&b=2")
        same("https://youtu.be/abc?si=zz", "https://youtu.be/abc")
        same("https://a.example/%7Euser", "https://a.example/~user")
    }

    @Test fun sharedSuffixesAreNotOneSite() {
        assertEquals("www.gov.tw 不能代表所有政府網站", Check.NOT_FOUND, check("www.gov.tw", "https://fake.mohw.gov.tw/x"))
        assertEquals(Check.NOT_FOUND, check("blogspot.com", "https://someone.blogspot.com/x"))
        assertEquals(Check.SITE, check("mohw.gov.tw", "https://www.mohw.gov.tw/x"))
        assertEquals(Check.SITE, check("nasa.gov", "https://science.nasa.gov/x"))
    }

    @Test fun backslashCannotFakeTheHost() {
        assertNull(Sources.norm("https://evil.example\\@good.example/x"))
        assertEquals("evil.example", Markdown.host("https://evil.example\\@good.example/x"))
    }

    // ───── 連結：括號、標題、巢狀方括號 ─────

    @Test fun linksWithParentheses() {
        val s = Sources.split("ok\n\n來源\n- [Mercury](https://en.wikipedia.org/wiki/Mercury_(planet))\n- https://en.wikipedia.org/wiki/Venus_(planet)")
        assertEquals(listOf("https://en.wikipedia.org/wiki/Mercury_(planet)", "https://en.wikipedia.org/wiki/Venus_(planet)"), s.listed.map { it.second })
        assertEquals(listOf("https://a.example/x_(y)"), Links.urls("見 [[3]](https://a.example/x_(y))。"))
        assertEquals(listOf("https://a.example/1"), Links.urls("[A](https://a.example/1 \"標題\")"))
        assertEquals(listOf("https://a.example/1"), Links.urls("（https://a.example/1）**"))
        assertEquals(listOf("https://a.example/1"), Links.urls("**https://a.example/1**"))
    }

    @Test fun longUnclosedLinkDoesNotCrash() {
        // 以前這種寫法的正規表示式會一層一層往下疊，很長的時候會 StackOverflow
        val u = "https://a.example/" + "a(b".repeat(20_000)
        assertTrue(Links.urls("[x]($u").isNotEmpty())
        assertTrue(Links.urls("[".repeat(20_000)).isEmpty())
    }

    // ───── 網頁內文 ─────

    @Test fun badEntityDoesNotBreakThePage() {
        assertEquals("a&#x110000;b", TextTools.decodeEntities("a&#x110000;b"))
        assertEquals("&#99999999999;", TextTools.decodeEntities("&#99999999999;"))
        assertEquals("A", TextTools.decodeEntities("&#X41;"))
    }

    private val para = "衛生福利部今天說明這件事情的處理經過。"

    @Test fun pageInsideAForm() {
        val html = "<form id=aspnetForm><div>" + (1..10).joinToString("") { "<p>第 $it 點：$para</p>" } + "</div></form>"
        assertTrue(TextTools.parsePage(html).text.contains("第 10 點"))
    }

    @Test fun commentFormIsNotContent() {
        val html = (1..10).joinToString("") { "<p>第 $it 點：$para</p>" } + "<form><p>留言前請先閱讀本站的留言規範說明</p></form>"
        assertFalse(TextTools.parsePage(html).text.contains("留言規範"))
    }

    @Test fun pageWithoutParagraphTags() {
        val html = "<title>x</title><div class=menu><a href=/a>首頁最新消息</a> | <a href=/b>看板列表說明</a></div><div id=main-content>" +
            (1..20).joinToString("<br>") { "第 $it 行：$para" } + "</div><div class=\"push\"><span>推 </span><span>someone: 路人的推文內容</span></div>"
        val t = TextTools.parsePage(html).text
        assertTrue(t.contains("第 20 行") && t.contains("\n"))
        assertFalse("選單不是內文", t.contains("看板列表"))
        assertFalse("推文不是內文", t.contains("路人的推文"))
    }

    @Test fun wrappedShortLinesAndSourceLinksAreKept() {
        val html = "<title>頁面標題不是內文</title><div>Kevin released a statement after the company terminated its partnership with\nhim.\n(via boardroom)\n" +
            "${para.repeat(8)}</div><div><a href=https://x.com/a/status/1>https://x.com/a/status/1</a></div><div>&rsaquo;</div>"
        val t = TextTools.parsePage(html).text
        assertTrue(t, t.contains("with\nhim.\n"))
        assertTrue(t, t.contains("https://x.com/a/status/1"))
        assertFalse(t, t.contains("頁面標題") || t.contains("›") || t.contains("&rsaquo;"))
    }

    @Test fun ageGateIsNotAnArticle() {
        val p = TextTools.parsePage("<title>批踢踢實業坊</title><form action=\"/ask/over18\"><p>本網站已依網站內容分級規定處理，未滿十八歲者不得瀏覽，您必須年滿十八歲才能進入這個看板。</p></form>")
        assertFalse(p.useful)
    }

    @Test fun cloudflareScriptOnNormalPagesIsNotAWall() {
        val jsd = "<script>a.src='/cdn-cgi/challenge-platform/scripts/jsd/main.js?ray=a6d'</script>"
        assertFalse(TextTools.isBotWall(200, "<title>看板 NBA 文章列表</title><p>文章</p>$jsd"))
        assertFalse(TextTools.isBotWall(200, "<title>x</title><p>${"教你看懂 Access Denied 錯誤。".repeat(80)}</p>"))
        assertTrue(TextTools.isBotWall(200, "<title>Just a moment...</title><script>window._cf_chl_opt={};a.src='/cdn-cgi/challenge-platform/h/b/orchestrate/chl_page/v1'</script>"))
        assertTrue(TextTools.isBotWall(200, "<title>Access Denied</title><h1>Access Denied</h1>You don't have permission."))
    }

    @Test fun jsonLdBodyAndDate() {
        val html = """<title>x</title><script type="application/ld+json">{"@graph":[{"@type":"NewsArticle","datePublished":"2026-12-19T23:30:00Z",
            "articleBody":"${para.repeat(10)}"}]}</script><p>載入中，請稍候。</p>"""
        val p = TextTools.parsePage(html)
        assertTrue(p.text.startsWith("衛生福利部"))
        assertTrue(p.date.startsWith("2026-12-"))
    }

    @Test fun publishDate() {
        val tw = TimeZone.getTimeZone("Asia/Taipei")
        assertEquals("換成使用者的時區", "2026-12-20", TextTools.day("2026-12-19T23:30:00Z", tw))
        assertEquals("2026-12-19", TextTools.day("2026-12-19T23:30:00.000+08:00", tw))
        assertEquals("2026-12-19", TextTools.day("2026-12-19", tw))
        assertEquals("", TextTools.day("三天前", tw))
        assertEquals("2020-01-02", TextTools.parsePage("<meta property=\"article:published_time\" content=\"2020-01-02\"><p>$para</p>").date)
        assertEquals("", TextTools.parsePage("<p>$para</p>").date)
    }

    // ───── 使用者輸入的網址 ─────

    @Test fun findsLinksPeopleActuallyPaste() {
        assertEquals("Https://Example.com/a" to "https://Example.com/a", TextTools.findLink("Https://Example.com/a"))
        assertEquals("www.cna.com.tw/news/1" to "https://www.cna.com.tw/news/1", TextTools.findLink("www.cna.com.tw/news/1"))
        assertEquals("youtu.be/abc" to "https://youtu.be/abc", TextTools.findLink("看 youtu.be/abc 這個"))
        for (t in listOf("聽說喝溫水可以治百病", "版本 3.5/4.0 差在哪", "me@x.com/abc", "netflix.com/title/1 好看", "a.b/c"))
            assertNull(t, TextTools.findLink(t))
        assertNull("長文章裡提到的網站不是要查的網址", TextTools.findLink("這是一篇很長的文章。".repeat(20) + " www.a.example.com/x"))
    }

    @Test fun youtubeListsAreNotOneVideo() {
        for (u in listOf("https://www.youtube.com/@name", "https://youtube.com/@name/videos", "https://m.youtube.com/channel/UCabc/",
            "https://www.youtube.com/playlist?list=PL1", "https://www.youtube.com/", "https://www.youtube.com/results?search_query=x"))
            assertTrue(u, TextTools.isYtList(u))
        for (u in listOf("https://www.youtube.com/watch?v=abc&list=PL1", "https://youtu.be/abc", "https://www.youtube.com/shorts/abc",
            "https://www.youtube.com/live/abc", "https://www.youtube.com/@name/live", "https://example.com/@name"))
            assertFalse(u, TextTools.isYtList(u))
    }

    @Test fun facebookHostIsExact() {
        assertTrue(TextTools.isFacebook("m.facebook.com")); assertTrue(TextTools.isFacebook("fb.watch"))
        assertFalse(TextTools.isFacebook("notfacebook.com"))
    }

    @Test fun socialReplyKeepsQuotesAndLinks() {
        assertEquals("「喝熱水治癌」是假的，別轉傳。", TextTools.socialReply("x\n\n💬 社群回覆\n「喝熱水治癌」是假的，別轉傳。"))
        assertEquals("整段引號拿掉", "這是舊聞喔。", TextTools.socialReply("x\n\n💬 社群回覆\n「這是舊聞喔。」"))
        assertEquals("可以看 查核中心 https://a.example/1", TextTools.socialReply("x\n\n💬 社群回覆\n可以看 [查核中心](https://a.example/1)"))
    }

    @Test fun subtitlesDecodeEntities() =
        assertEquals("A & B", TextTools.parseSubs("x.vtt", "WEBVTT\n\n00:00.000 --> 00:01.000\nA &amp; B\n"))

    // ───── X 貼文 ─────

    @Test fun quotedPostImages() {
        val p = XPost.parseFx("""{"tweet":{"text":"看這張","author":{"name":"A","screen_name":"a"},"quote":{"text":"原文","author":{"name":"B"},
            "media":{"photos":[{"url":"https://pbs.twimg.com/media/q.jpg?name=orig"}]}}}}""")!!
        assertEquals(listOf("https://pbs.twimg.com/media/q.jpg?name=large"), p.quotePhotos)
    }

    // ───── JSON 的 null ─────

    @Test fun jsonNullIsEmpty() {
        val j = JSONObject("""{"a":null,"b":"x"}""")
        assertEquals("", j.str("a")); assertEquals("x", j.str("b")); assertEquals("f", j.str("c", "f")); assertEquals("f", j.str("a", "f"))
    }

    // ───── 下載核心更新：API 被限制次數時的後備清單 ─────

    @Test fun releaseFeed() {
        fun entry(t: String, at: String, host: String = "https://github.com/yt-dlp/yt-dlp") =
            "<entry><updated>$at</updated><link rel=\"alternate\" href=\"$host/releases/tag/$t\"/><title>yt-dlp $t</title></entry>"
        val l = YtdlpUpdate.parseFeed("<feed>" + entry("2026.12.20", "2026-12-21T12:00:00Z") + entry("2026.12.12", "2026-12-13T00:16:44Z") +
            entry("2026.12.13", "2026-12-13T00:16:44Z", "https://github.com/evil/yt-dlp") + entry("../../x", "2026-12-13T00:16:44Z") + "</feed>")
        assertEquals(listOf("2026.12.20", "2026.12.12"), l.map { it.tag })
        assertEquals("https://github.com/yt-dlp/yt-dlp/releases/download/2026.12.12/SHA2-256SUMS.sig", l[1].sig)
        val now = l[1].published + 9 * 24 * 3600_000L   // 12/22：12/20 那版還不到 2 天
        assertEquals("2026.12.12", YtdlpUpdate.pick(l, now, null).release!!.tag)
        assertEquals("2026.12.20", YtdlpUpdate.pick(l, now, null).waiting)
        assertNull("不降級", YtdlpUpdate.pick(l, now, "2026.12.12").release)
    }

    // ───── 停用的模型 ─────

    @Test fun retiredModels() {
        fun gone(l: Llm, vararg m: String) = m.forEach { assertTrue("$l $it", Llm.retired(l, it)) }
        fun alive(l: Llm, vararg m: String) = m.forEach { assertFalse("$l $it", Llm.retired(l, it)) }
        gone(Llm.OPENAI, "gpt-5", "gpt-5-2025-08-07", "gpt-5-mini", "o3", "o4-mini", "gpt-4o", "gpt-4.1-mini", "gpt-4-turbo", "gpt-5.2-chat-latest")
        alive(Llm.OPENAI, "gpt-6.2-sol", "gpt-5.1", "gpt-5.2", "gpt-5.4-mini")
        gone(Llm.GEMINI, "gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash", "models/gemini-1.5-pro")
        alive(Llm.GEMINI, "gemini-3.8-flash", "gemini-2.5-flash-lite", "gemini-3.5-flash-lite")
        gone(Llm.ANTHROPIC, "claude-3-5-sonnet-20241022", "claude-opus-4-20250514", "claude-opus-4-1", "claude-sonnet-4-5-20250929", "claude-opus-4-5")
        alive(Llm.ANTHROPIC, "claude-opus-5-6", "claude-opus-4-8", "claude-sonnet-4-6", "claude-haiku-4-5-20251001", "claude-opus-5")
        gone(Llm.DEEPSEEK, "deepseek-chat", "deepseek-reasoner"); alive(Llm.DEEPSEEK, "deepseek-flash", "deepseek-v4-pro")
        gone(Llm.XAI, "grok-4", "grok-4-fast", "grok-3-mini"); alive(Llm.XAI, "grok-4.7", "grok-4.3")
        gone(Llm.GROQ, "groq/compound", "moonshotai/kimi-k2-instruct-0905")
        alive(Llm.CUSTOM, "gpt-4o", "deepseek-chat"); alive(Llm.OPENROUTER, "openai/gpt-5")
        for (l in Llm.entries) assertFalse("預設模型不能是停用的：$l", Llm.retired(l, l.model))
    }

    @Test fun onlyFlashCanSeeOnDeepSeek() {
        fun see(l: Llm, m: String = l.model) = AiClient.canSee(LlmCfg(l, "k", m, "", true))
        assertTrue(see(Llm.DEEPSEEK)); assertFalse(see(Llm.DEEPSEEK, "deepseek-v4-pro"))
        assertFalse(see(Llm.GROQ)); assertTrue(see(Llm.XAI)); assertTrue(see(Llm.CUSTOM, "x"))
    }

    // ───── 長截圖 ─────

    @Test fun longScreenshotsAreSliced() {
        assertEquals("一般手機截圖不切", listOf(0..2400), Images.slices(1080, 2400))
        assertEquals(listOf(0..3000), Images.slices(4000, 3000))
        for ((w, h) in listOf(1080 to 5000, 1080 to 12000, 1080 to 40000, 500 to 3000, 720 to 1900)) {
            val s = Images.slices(w, h)
            assertEquals("$w x $h 從最上面開始", 0, s.first().first)
            assertEquals("$w x $h 到最下面", h, s.last().last)
            assertTrue("最多 ${Images.MAX_SLICES} 段", s.size in 1..Images.MAX_SLICES)
            for ((a, b) in s.zipWithNext()) assertTrue("$w x $h 中間不能漏：$a $b", b.first in (a.first + 1) until a.last)
        }
        assertEquals(1, Images.slices(1080, 12000, 1).size)
    }

    // ───── 字串 ─────

    @Test fun newStringsInEveryLanguage() {
        val dir = listOf("../i18n", "i18n", "android/i18n").map { java.io.File(it) }.first { it.isDirectory }
        val langs = dir.listFiles()!!.filter { it.extension == "txt" }
        assertEquals(12, langs.size)
        for (f in langs) for (k in listOf("ans_cut", "ans_search_noquota", "ans_noquota_tip", "api_no_answer", "err_bot", "err_live", "api_note_gemini"))
            assertTrue("${f.name} $k", f.readLines().any { it.startsWith("$k = ") })
    }
}
