package tw.v2t.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tw.v2t.app.Sources.Check
import tw.v2t.app.Sources.Kind

/** 1.0.5 第一階段：提示詞帶今天日期、5 級判定、每條附來源，App 核對 AI 寫的網址、合併來源清單、標來源類型 */
class V105Test {

    // ───── 今天日期 ─────

    @Test fun todayFormat() {
        val d = java.util.GregorianCalendar(2026, 11, 17, 0, 22).time
        assertEquals("2026-12-17", Prompt.today(d))
        assertTrue(Regex("\\d{4}-\\d{2}-\\d{2}").matches(Prompt.today()))
    }

    // ───── 提示詞 ─────

    private fun value(lang: String, key: String) =
        java.io.File("../i18n/$lang.txt").readLines().first { it.startsWith("$key = ") }.substringAfter(" = ")

    private val promptLangs = listOf("en", "zh-TW", "zh-CN", "ja", "ko")

    @Test fun commonRulesHaveFiveVerdictsAndPerClaimSources() {
        for (lang in promptLangs) {
            val p = value(lang, "prompt_common")
            for (v in listOf("✅", "⚠️", "🟠", "❌", "❓", "💡", "🔎")) assertTrue("$lang $v", p.contains(v))
            assertTrue("$lang 每條附來源連結", p.contains("](URL)") || p.contains("](網址)") || p.contains("](链接)"))
            assertFalse("$lang 不再要求網址不要放在內文", p.contains("Don't put links in the middle"))
        }
        // 保留：查核機構名稱、未細查、來源上限、最多 10 個、沒東西可查時說是什麼
        val tw = value("zh-TW", "prompt_common")
        for (k in listOf("台灣事實查核中心", "MyGoPen", "Cofacts", "未細查", "最多 5 個", "最多 10 個", "歌名", "轉載", "只看外觀", "沒有上網查"))
            assertTrue(k, tw.contains(k))
    }

    @Test fun promptLengthStaysClose() {
        // 新規則加了判定定義和來源格式，但不要比 1.0.4 長太多（1.0.4 繁中 771 字）
        assertTrue(value("zh-TW", "prompt_common").length < 1000)
    }

    @Test fun todayLineAndWebPagesAreMaterial() {
        for (lang in promptLangs) {
            assertTrue(lang, value(lang, "prompt_today").contains("%1\$s"))
            assertTrue(lang, value(lang, "prompt_material_rule").contains("%1\$s"))
        }
        assertTrue(value("zh-TW", "prompt_material_rule").contains("搜尋到的網頁"))
        assertTrue(value("en", "prompt_material_rule").contains("web pages"))
        assertTrue(value("zh-TW", "mode_news_prompt").contains("誤導") && value("zh-TW", "mode_news_prompt").contains("證據不足"))
    }

    @Test fun sourceLabelsInEveryLanguage() {
        val keys = listOf("src_factcheck", "src_official", "src_academic", "src_news", "src_social", "src_site",
            "src_not_found", "src_unchecked", "src_mark", "src_more", "reply_link_unchecked")
        val files = java.io.File("../i18n").listFiles { f -> f.name.endsWith(".txt") }.orEmpty()
        assertEquals(12, files.size)
        for (f in files) {
            val have = f.readLines().map { it.substringBefore(" = ") }.toSet()
            for (k in keys) assertTrue("${f.name} $k", k in have)
        }
    }

    // ───── 網址正規化 ─────

    @Test fun normalize() {
        assertEquals("a.example/x", Sources.norm("https://www.a.example/x/"))
        assertEquals("a.example/x", Sources.norm("http://A.example/x#part"))
        assertEquals("a.example/x?id=1", Sources.norm("https://m.a.example/x?utm_source=openai&id=1"))
        assertEquals("a.example/x?a=1&b=2", Sources.norm("https://a.example/x?b=2&a=1"))
        assertEquals("a.example/台灣", Sources.norm("https://a.example/%E5%8F%B0%E7%81%A3"))
        assertEquals("a.example/50%off", Sources.norm("https://a.example/50%off"))
        assertEquals("evil.example/x", Sources.norm("https://good.example@evil.example/x"))
        assertEquals("youtube.com/watch?v=abc", Sources.norm("https://www.youtube.com/watch?v=abc&si=xyz"))
        assertNull(Sources.norm("not a url"))
        // 只有兩段的網域不去掉 m.（m.me 是一個網站）
        assertEquals("m.me/x", Sources.norm("https://m.me/x"))
    }

    // ───── 核對 ─────

    @Test fun checker() {
        val ck = Sources.Checker(Search.DONE, listOf("https://www.cna.com.tw/news/aipl/1.aspx?utm_source=openai", "nasa.gov"))
        assertEquals(Check.FOUND, ck.check("https://cna.com.tw/news/aipl/1.aspx"))
        assertEquals("同一個網站的別頁：搜尋結果裡沒有", Check.NOT_FOUND, ck.check("https://www.cna.com.tw/news/aipl/2.aspx"))
        assertEquals("只知道網域的網站", Check.SITE, ck.check("https://science.nasa.gov/pluto"))
        assertEquals(Check.NOT_FOUND, ck.check("https://notnasa.gov/x"))
        assertNull("舊的回答沒有資料：不比對", Sources.Checker(Search.DONE, null).check("https://a.example/"))
        assertEquals(Check.UNCHECKED, Sources.Checker(Search.OFF, emptyList()).check("https://a.example/"))
        assertEquals(Check.UNCHECKED, Sources.Checker(Search.SKIPPED, listOf("https://a.example/")).check("https://a.example/"))
        assertEquals("搜尋了但什麼都沒拿到", Check.UNCHECKED, Sources.Checker(Search.DONE, emptyList()).check("https://a.example/"))
        assertTrue(Check.NOT_FOUND.warn && Check.UNCHECKED.warn && !Check.FOUND.warn && !Check.SITE.warn)
    }

    // ───── 拆出 AI 列的來源 ─────

    @Test fun splitMarkdownList() {
        val s = Sources.split("⚠️ 部分正確\n\n❌ 冥王星被踢出太陽系\n理由 [NASA](https://nasa.gov/a)\n\n💬 社群回覆\n還在啦\n\n" +
            "## 📚 來源\n1. [NASA｜冥王星](https://nasa.gov/a)\n2. [台灣事實查核中心｜報告](https://tfc-taiwan.org.tw/1)")
        assertEquals(listOf("NASA｜冥王星" to "https://nasa.gov/a", "台灣事實查核中心｜報告" to "https://tfc-taiwan.org.tw/1"), s.listed)
        assertTrue(s.body.endsWith("還在啦"))
        assertTrue("正文裡的連結留著", s.body.contains("[NASA](https://nasa.gov/a)"))
    }

    @Test fun splitTitleThenUrlOnNextLine() {
        val s = Sources.split("結論\n\n**來源：**\n1. 衛福部說明\n   https://www.mohw.gov.tw/x\n2. https://a.example/y")
        assertEquals(listOf("衛福部說明" to "https://www.mohw.gov.tw/x", "a.example" to "https://a.example/y"), s.listed)
        assertEquals("結論", s.body)
    }

    @Test fun splitTitleAndUrlOnOneLine() {
        val s = Sources.split("Verdict\n\nSources:\n- Reuters — https://reuters.com/a.\n- [AP](https://apnews.com/b)")
        assertEquals(listOf("Reuters" to "https://reuters.com/a", "AP" to "https://apnews.com/b"), s.listed)
    }

    @Test fun splitHeadWithInlineUrl() {
        val s = Sources.split("結論\n來源：https://a.example/1")
        assertEquals(listOf("a.example" to "https://a.example/1"), s.listed)
        assertEquals("結論", s.body)
    }

    @Test fun splitKeepsTextAfterList() {
        val s = Sources.split("結論\n\n來源\n1. https://a.example/1\n\n以上資料查於今天。")
        assertEquals(1, s.listed.size)
        assertEquals("結論\n\n以上資料查於今天。", s.body)
    }

    @Test fun splitLeavesTextAloneWithoutList() {
        val t = "Sources say the plan changed.\nNothing else."
        assertEquals(t, Sources.split(t).body)
        assertTrue(Sources.split(t).listed.isEmpty())
        // 有標題但一個網址都沒有：不動
        val t2 = "結論\n\n來源\n1. 衛福部說明"
        assertEquals(t2, Sources.split(t2).body)
    }

    @Test fun splitDropsTrailingSeparator() {
        val s = Sources.split("結論\n\n---\n\n📚 來源\n- https://a.example/1")
        assertEquals("結論", s.body)
    }

    @Test fun socialReplyStopsAtMarkdownHeading() {
        assertEquals("還在太陽系裡啦。",
            TextTools.socialReply("…\n💬 社群回覆\n還在太陽系裡啦。\n## 📚 來源\n1. https://a.example"))
    }

    // ───── 合併 ─────

    @Test fun mergeAiFirstWithoutDuplicates() {
        val ck = Sources.Checker(Search.DONE, listOf("https://a.example/1", "https://b.example/2"))
        val m = Sources.merge(
            listOf("A｜一" to "https://www.a.example/1/", "C" to "https://c.example/3"),
            listOf("A" to "https://a.example/1?utm_source=openai", "B" to "https://b.example/2"), ck)
        assertEquals(listOf("https://www.a.example/1/", "https://c.example/3"), m.listed.map { it.url })
        assertEquals(listOf(Check.FOUND, Check.NOT_FOUND), m.listed.map { it.check })
        assertEquals("AI 列過的不重複", listOf("https://b.example/2"), m.more.map { it.url })
        assertNull("API 給的不用核對", m.more[0].check)
    }

    @Test fun mergeOnlyApiSources() {
        val m = Sources.merge(emptyList(), listOf("" to "https://a.example/1"), Sources.Checker(Search.DONE, listOf("https://a.example/1")))
        assertTrue(m.listed.isEmpty())
        assertEquals(1, m.more.size)
        assertFalse(m.isEmpty)
        assertTrue(Sources.merge(emptyList(), emptyList(), Sources.Checker(Search.OFF, null)).isEmpty)
    }

    @Test fun mergeCapsAtTwenty() {
        val api = (1..30).map { "" to "https://a.example/$it" }
        val m = Sources.merge(listOf("x" to "https://x.example/"), api, Sources.Checker(Search.DONE, emptyList()))
        assertEquals(20, m.listed.size + m.more.size)
    }

    // ───── 來源類型 ─────

    @Test fun kinds() {
        assertEquals(Kind.FACTCHECK, Sources.kind("https://tfc-taiwan.org.tw/articles/1"))
        assertEquals(Kind.FACTCHECK, Sources.kind("https://www.mygopen.com/2026/12/x.html"))
        assertEquals(Kind.FACTCHECK, Sources.kind("https://www.rumtoast.com/11027/"))
        assertEquals(Kind.FACTCHECK, Sources.kind("https://www.reuters.com/fact-check/abc"))
        assertEquals(Kind.NEWS, Sources.kind("https://www.reuters.com/world/abc"))
        assertEquals(Kind.FACTCHECK, Sources.kind("https://factcheck.snu.ac.kr/x"))
        assertEquals(Kind.OFFICIAL, Sources.kind("https://www.cdc.gov.tw/Bulletin/Detail/1"))
        assertEquals(Kind.OFFICIAL, Sources.kind("https://www.gov.uk/x"))
        assertEquals(Kind.OFFICIAL, Sources.kind("https://www.mhlw.go.jp/x"))
        assertEquals(Kind.OFFICIAL, Sources.kind("https://www.who.int/news"))
        assertEquals(Kind.ACADEMIC, Sources.kind("https://pubmed.ncbi.nlm.nih.gov/123/"))
        assertEquals(Kind.ACADEMIC, Sources.kind("https://www.ntu.edu.tw/x"))
        assertEquals(Kind.ACADEMIC, Sources.kind("https://www.ox.ac.uk/x"))
        assertEquals(Kind.NEWS, Sources.kind("https://www.cna.com.tw/news/aipl/1.aspx"))
        assertEquals(Kind.NEWS, Sources.kind("https://abcnews.go.com/x"))
        assertEquals(Kind.NEWS, Sources.kind("https://today.line.me/tw/v2/article/x"))
        assertEquals(Kind.SOCIAL, Sources.kind("https://m.facebook.com/x"))
        assertEquals(Kind.SOCIAL, Sources.kind("https://youtu.be/abc"))
        assertNull(Sources.kind("https://box.com/x"))
        assertNull(Sources.kind("https://example.com/x"))
        // Gemini 轉址：用標題（網域）判斷
        assertEquals(Kind.NEWS, Sources.kind("https://vertexaisearch.cloud.google.com/grounding-api-redirect/a", "cna.com.tw"))
        assertNull(Sources.kind("https://vertexaisearch.cloud.google.com/grounding-api-redirect/a", "中央社新聞"))
    }
}
