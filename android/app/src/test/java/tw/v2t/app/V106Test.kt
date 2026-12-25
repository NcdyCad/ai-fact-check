package tw.v2t.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.0.6：YouTube 社群貼文、新手介紹的說明文字 */
class V106Test {
    private val ID = "UgkxABC"

    // ───── YouTube 貼文網址 ─────

    @Test fun ytPostIds() {
        val id = "UgkxP6SMJxuENzSo7oXNXBZTRl6lrbPxM877"
        assertEquals(id, YtPost.id("https://youtube.com/post/$id?si=abcDEF123"))
        assertEquals(id, YtPost.id("https://www.youtube.com/post/$id"))
        assertEquals(id, YtPost.id("https://m.youtube.com/post/$id"))
        assertEquals(id, YtPost.id("https://www.youtube.com/channel/UCBR8-60-B28hp2BmDPdntcQ/community?lb=$id"))
        assertEquals(id, YtPost.id("https://www.youtube.com/@YouTube/posts?lb=$id"))
        assertEquals("https://www.youtube.com/post/$id", YtPost.pageUrl(id))
        assertNull(YtPost.id("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(YtPost.id("https://www.youtube.com/@YouTube/posts"))
        assertNull(YtPost.id("https://notyoutube.com/post/$id"))
    }

    @Test fun ytImagesUncropped() {
        val base = "https://yt3.ggpht.com/fm3-4b9uGLjawCZaw0Gw41sK4"
        assertEquals("$base=s1080", YtPost.fullImage("$base=s512-c-fcrop64=1,00000000ffffffff-rw-nd-v1"))
        assertEquals("$base=s1080", YtPost.fullImage("$base=s500-nd-v1-rwa"))
        // 別的網站、有查詢參數的不動
        assertEquals("https://i.ytimg.com/vi/x/hq720.jpg?sqp=a=b", YtPost.fullImage("https://i.ytimg.com/vi/x/hq720.jpg?sqp=a=b"))
        assertEquals("$base=s200?days=1", YtPost.fullImage("$base=s200?days=1"))
    }

    // ───── 貼文頁 ─────

    /** 實際貼文頁裡 ytInitialData 的格式（精簡過）：多張圖、投票 */
    private val postJson = """{"contents":{"twoColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
        {"itemSectionRenderer":{"contents":[{"backstagePostThreadRenderer":{"post":{"backstagePostRenderer":{
        "postId":"UgkxABC","authorText":{"runs":[{"text":"新聞台"}]},
        "contentText":{"runs":[{"text":"颱風明天登陸 "},{"text":"https://yt.be/abc"},{"text":"\n#颱風"}]},
        "publishedTimeText":{"runs":[{"text":"3 天前"}]},
        "backstageAttachment":{"postMultiImageRenderer":{"images":[
          {"backstageImageRenderer":{"image":{"thumbnails":[
            {"url":"https://yt3.ggpht.com/aaa=s288-c-rw-nd-v1","width":288},{"url":"https://yt3.ggpht.com/aaa=s512-c-rw-nd-v1","width":512}]}}},
          {"backstageImageRenderer":{"image":{"thumbnails":[{"url":"https://yt3.ggpht.com/bbb=s512-c-rw-nd-v1","width":512}]}}}]}}
        }}}}]}}]}}}}]}}}"""

    private fun desktopPage(json: String) =
        """<html><head><meta property="og:url" content="https://www.youtube.com/post/UgkxABC"></head><body>
        <script nonce="x">var ytInitialData = $json;var meta = {"a":1};</script></body></html>"""

    /** 手機版（m.youtube.com）：ytInitialData 是用 \xNN 跳脫的 JS 字串 */
    private fun mobilePage(json: String): String {
        val esc = buildString {
            for (c in json) when {
                c == '{' || c == '}' || c == '"' || c == '[' || c == ']' || c == ':' || c == '\\' || c == '\'' ->
                    append("\\x").append("%02x".format(c.code))
                else -> append(c)
            }
        }
        return """<html><body><script>var ytInitialData = '$esc'; window['ytInitialData'] = JSON.parse(window['ytInitialData']);</script></body></html>"""
    }

    @Test fun ytPostFromDesktopPage() {
        val p = YtPost.parse(desktopPage(postJson), ID)!!
        assertEquals("颱風明天登陸 https://yt.be/abc\n#颱風", p.text)
        assertEquals("新聞台", p.author)
        assertEquals("3 天前", p.date)
        assertEquals(listOf("https://yt3.ggpht.com/aaa=s1080", "https://yt3.ggpht.com/bbb=s1080"), p.images)
        assertEquals("", p.videoId)
        assertNull(p.shared)
    }

    @Test fun ytPostFromMobilePage() {
        val p = YtPost.parse(mobilePage(postJson), ID)!!
        assertEquals("颱風明天登陸 https://yt.be/abc\n#颱風", p.text)
        assertEquals("新聞台", p.author)
        assertEquals(2, p.images.size)
    }

    @Test fun ytPostVideoAndPoll() {
        val json = """{"a":[{"post":{"backstagePostRenderer":{"postId":"UgkxABC","authorText":{"simpleText":"NASA"},
            "contentText":{"runs":[{"text":"Watch live"}]},
            "backstageAttachment":{"videoRenderer":{"videoId":"sdqmf-ZuWJ4","title":{"runs":[{"text":"First Images"}]}}}}}},
            {"post":{"backstagePostRenderer":{"contentText":{"runs":[{"text":"other"}]}}}}]}"""
        val p = YtPost.parse(desktopPage(json), ID)!!
        assertEquals("Watch live", p.text)
        assertEquals("sdqmf-ZuWJ4", p.videoId)
        assertEquals("First Images", p.videoTitle)

        // 手機版的附帶影片
        val compact = """{"post":{"backstagePostRenderer":{"postId":"UgkxABC","contentText":{"runs":[{"text":"Watch"}]},
            "backstageAttachment":{"compactVideoRenderer":{"videoId":"sdqmf-ZuWJ4","title":{"runs":[{"text":"First Images"}]}}}}}}"""
        YtPost.parse(mobilePage(compact), ID)!!.let {
            assertEquals("sdqmf-ZuWJ4", it.videoId)
            assertEquals("First Images", it.videoTitle)
        }

        val poll = """{"post":{"backstagePostRenderer":{"postId":"UgkxABC","contentText":{"runs":[{"text":"Do you have a UPS?"}]},
            "backstageAttachment":{"pollRenderer":{"choices":[{"text":{"runs":[{"text":"Yes"}]}},{"text":{"runs":[{"text":"No"}]}}],
            "totalVotes":{"simpleText":"8萬 票"}}}}}}"""
        assertEquals(listOf("Yes", "No"), YtPost.parse(desktopPage(poll), ID)!!.poll)
    }

    @Test fun ytSharedPost() {
        val json = """{"post":{"sharedPostRenderer":{"postId":"UgkxABC","content":{"runs":[{"text":"大家看看這個"}]},
            "displayName":{"runs":[{"text":"轉貼的人"}]},
            "originalPost":{"backstagePostRenderer":{"authorText":{"runs":[{"text":"原作者"}]},
              "contentText":{"runs":[{"text":"原本的貼文"}]},
              "backstageAttachment":{"backstageImageRenderer":{"image":{"thumbnails":[{"url":"https://yt3.ggpht.com/ccc=s400-nd-v1","width":400}]}}}}}}}}"""
        val p = YtPost.parse(desktopPage(json), ID)!!
        assertEquals("大家看看這個", p.text)
        assertEquals("轉貼的人", p.author)
        val o = p.shared!!
        assertEquals("原作者", o.author)
        assertEquals("原本的貼文", o.text)
        assertEquals(listOf("https://yt3.ggpht.com/ccc=s1080"), o.images)
    }

    @Test fun ytPostFallbacks() {
        // 讀不到 ytInitialData：用分享預覽的摘要
        val og = """<html><head><meta property="og:url" content="https://www.youtube.com/post/UgkxABC">
            <meta property="og:description" content="只有摘要 &gt;&gt;&gt;"></head></html>"""
        assertEquals("只有摘要 >>>", YtPost.parse(og, ID)!!.text)
        // 404 頁、別的頁面：null
        assertNull(YtPost.parse("<html><head><title>404 Not Found</title></head></html>", ID))
        assertNull(YtPost.parse("""<html><head><meta property="og:url" content="https://www.youtube.com/@YouTube">
            <meta property="og:description" content="頻道介紹"></head></html>""", ID))
        // 壞掉的 JSON 不會當掉
        assertNull(YtPost.parse("<script>var ytInitialData = {\"a\":[1,2;</script>", ID))
        assertNull(YtPost.parse("<script>var ytInitialData = '\\x7b\\x22a</script>", ID))
    }

    @Test fun ytMissingTabIsNoVideo() {
        assertTrue(TextTools.isNoVideo("ERROR: [youtube:tab] post: This channel does not have a UgkxABC tab"))
        assertTrue(TextTools.isNoVideo("ERROR: [youtube:tab] @someone: This channel does not have a community tab"))
        assertFalse(TextTools.isNoVideo("ERROR: [youtube] abc: Sign in to confirm your age"))
    }

    // ───── 新手介紹 ─────

    private fun value(lang: String, key: String) =
        java.io.File("../i18n/$lang.txt").readLines().first { it.startsWith("$key = ") }.substringAfter(" = ")

    /** App 不會辨識貼文圖片裡的字（只把圖片交給 AI），介紹不能說會讀 */
    @Test fun welcomeDoesNotPromiseImageOcr() {
        assertFalse(value("zh-TW", "welcome_img_b").contains("圖片裡的字"))
        assertFalse(value("zh-CN", "welcome_img_b").contains("图片里的字"))
        assertFalse(value("en", "welcome_img_b").contains("pictures"))
        for (lang in listOf("en", "zh-TW", "zh-CN", "ja", "ko", "de", "es", "fr", "id", "pt", "th", "vi")) {
            assertNotNull(value(lang, "src_yt_post"))
            assertNotNull(value(lang, "sec_poll"))
            assertNotNull(value(lang, "lbl_yt_video"))
        }
    }
}
