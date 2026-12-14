package tw.v2t.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream

class NewFeaturesTest {

    @Test fun urlFoundInSharedText() {
        assertEquals("https://www.facebook.com/share/p/1AbC/", TextTools.findUrl("看看這個 https://www.facebook.com/share/p/1AbC/ 好扯"))
        assertEquals("https://youtu.be/abc", TextTools.findUrl("影片：https://youtu.be/abc，大家看看。"))
        assertEquals("https://x.com/a/status/1", TextTools.findUrl("(https://x.com/a/status/1)"))
        assertNull(TextTools.findUrl("聽說喝溫水可以治百病，是真的嗎？"))
    }

    @Test fun videoHosts() {
        assertTrue(TextTools.isVideoHost("m.facebook.com"))
        assertTrue(TextTools.isVideoHost("www.youtube.com"))
        assertTrue(TextTools.isVideoHost("youtu.be"))
        assertFalse(TextTools.isVideoHost("www.cna.com.tw"))
        assertFalse(TextTools.isVideoHost("notyoutube.com"))
    }

    @Test fun noVideoErrors() {
        assertTrue(TextTools.isNoVideo("ERROR: [facebook] 123: No video formats found!"))
        assertTrue(TextTools.isNoVideo("ERROR: [twitter] 1: No video could be found in this tweet"))
        assertFalse(TextTools.isNoVideo("ERROR: Unable to download webpage: timed out"))
    }

    @Test fun subtitleLanguagePicked() {
        // 作者字幕：中文優先
        assertEquals("zh-TW", TextTools.pickLang(listOf("en", "ja", "zh-TW"), false, "en"))
        // 沒有中文時用影片原本的語言（日文影片）
        assertEquals("ja", TextTools.pickLang(listOf("ko", "ja", "fr"), false, "ja"))
        // 自動字幕：原文優先，不用機器翻譯
        assertEquals("ja-orig", TextTools.pickLang(listOf("zh-Hant", "en", "ja-orig", "ja"), true, "ja"))
        assertEquals("es", TextTools.pickLang(listOf("zh-Hant", "en", "es"), true, "es"))
        assertNull(TextTools.pickLang(listOf("live_chat"), true, null))
    }

    @Test fun newsPageExtracted() {
        val html = """<html><head><meta charset="utf-8"><title>舊標題</title>
            <meta property="og:title" content="衛福部：喝溫水不能治百病 &amp; 別亂信">
            <meta content="網傳溫水治百病，專家說沒有根據。" property="og:description">
            <meta property="og:site_name" content="某某新聞"><script>var a="<p>不要我</p>";</script></head>
            <body><nav><p>首頁 分類 登入會員</p></nav><article><h1>衛福部：喝溫水不能治百病</h1>
            <p>近日網路流傳一則訊息，聲稱每天早上喝溫水可以治療癌症與高血壓。</p>
            <p>衛福部表示，這個說法並沒有任何醫學證據，民眾生病應該就醫。</p></article>
            <footer><p>版權所有 不要轉載本站內容</p></footer></body></html>"""
        val p = TextTools.parsePage(html)
        assertEquals("衛福部：喝溫水不能治百病 & 別亂信", p.title)
        assertEquals("網傳溫水治百病，專家說沒有根據。", p.desc)
        assertEquals("某某新聞", p.site)
        assertEquals("衛福部：喝溫水不能治百病\n近日網路流傳一則訊息，聲稱每天早上喝溫水可以治療癌症與高血壓。\n衛福部表示，這個說法並沒有任何醫學證據，民眾生病應該就醫。", p.text)
        assertTrue(p.useful)
    }

    @Test fun loginWallIsNotUseful() {
        val html = """<html><head><meta property="og:title" content="Facebook">
            <meta property="og:description" content="Log into Facebook to start sharing and connecting with your friends."></head>
            <body><p>You must log in to continue.</p></body></html>"""
        val p = TextTools.parsePage(html)
        assertEquals("", p.desc)
        assertFalse(p.useful)
    }

    @Test fun modesAndLanguages() {
        assertEquals(Mode.NOVEL, Mode.of("HISTORY"))
        assertEquals(Mode.AUTO, Mode.of(null))
        assertEquals(Ai.CLAUDE, Ai.of(null))
        assertEquals("zh-TW", Prompt.appLang(java.util.Locale.TRADITIONAL_CHINESE))
        assertEquals("zh-TW", Prompt.appLang(java.util.Locale.forLanguageTag("zh-HK")))
        assertEquals("zh-TW", Prompt.appLang(java.util.Locale.forLanguageTag("zh-Hant-MY")))
        assertEquals("zh-CN", Prompt.appLang(java.util.Locale.forLanguageTag("zh-SG")))
        assertEquals("id", Prompt.appLang(java.util.Locale.forLanguageTag("in-ID")))
        assertEquals("ja", Prompt.appLang(java.util.Locale.JAPAN))
        assertEquals("en", Prompt.appLang(java.util.Locale.forLanguageTag("sv-SE")))   // 沒翻譯的語言用英文
    }

    @Test fun wavStreamReadsPcmWithExtraChunk() {
        val f = File.createTempFile("wavtest", ".wav")
        val samples = shortArrayOf(0, 16384, -16384, 32767, -32768)
        FileOutputStream(f).use { o ->
            fun i32(v: Int) = o.write(byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()))
            fun i16(v: Int) = o.write(byteArrayOf(v.toByte(), (v shr 8).toByte()))
            o.write("RIFF".toByteArray()); i32(0); o.write("WAVE".toByteArray())
            o.write("fmt ".toByteArray()); i32(16); i16(1); i16(1); i32(16000); i32(32000); i16(2); i16(16)
            o.write("LIST".toByteArray()); i32(5); o.write("abcde".toByteArray()); o.write(0)   // 奇數長度要補一個位元組
            o.write("data".toByteArray()); i32(0)   // ffmpeg 有時寫 0，要用檔案大小推算
            for (s in samples) i16(s.toInt())
        }
        WavStream(f).use { w ->
            assertEquals(16000, w.sampleRate)
            assertEquals(5L, w.totalSamples)
            val buf = FloatArray(3)
            assertEquals(3, w.read(buf))
            assertEquals(0.5f, buf[1], 1e-4f)
            assertEquals(-0.5f, buf[2], 1e-4f)
            assertEquals(2, w.read(buf))
            assertEquals(-1f, buf[1], 1e-4f)
            assertEquals(0, w.read(buf))
        }
        f.delete()
    }

    @Test fun chunkCutAtQuietestSpot() {
        // 30 秒的「聲音」，在第 20 秒有 0.5 秒安靜 → 應該切在那裡
        val sr = 16000
        val a = FloatArray(30 * sr) { if (it in 20 * sr until 20 * sr + sr / 2) 0f else 0.3f }
        val cut = Chunker.findCut(a, 15 * sr, 25 * sr, sr / 5)
        assertTrue("cut=$cut", cut in 20 * sr until 20 * sr + sr / 2)
        assertEquals(0.3, Chunker.rms(a, 0, sr), 1e-6)
        assertEquals(0.0, Chunker.rms(a, 20 * sr, 20 * sr + sr / 4), 1e-9)
    }

    @Test fun botWallDetected() {
        assertTrue(TextTools.isBotWall(403, ""))
        assertTrue(TextTools.isBotWall(200, "<html><title>Just a moment...</title><script src=/cdn-cgi/challenge-platform/x></script>"))
        assertTrue(TextTools.isBotWall(200, "<div id=px-captcha></div>"))
        assertFalse(TextTools.isBotWall(200, "<html><title>新聞</title><p>Just a normal page about captchas in general would be long… " + "x".repeat(70000)))
        assertFalse(TextTools.isBotWall(404, "<html>not found</html>"))
    }

    @Test fun facebookEmbedParsed() {
        val html = """<div class="_2l7q"><span class="_2_79 _50f7">Pupsker</span><abbr data-utime="1765500000">Dec</abbr>
            <div data-testid="post_message" class="_5pbx userContent _3576"><p>第一段&amp;說明</p><p>第二段 <a href="x">#tag</a></p></div></div>
            <img class="_1p6f _1p6g img" src="https://scontent.xx.fbcdn.net/v/t39/1.jpg?a=1&amp;b=2" />
            <img class="_1p6f img" src="https://static.xx.fbcdn.net/rsrc.php/icon.png" />
            <img class="_s0 _4ooo img" src="https://scontent.xx.fbcdn.net/s50x50/avatar.jpg" />"""
        val p = TextTools.parseFbEmbed(html)!!
        assertEquals("Pupsker", p.author)
        assertEquals(1765500000L, p.time)
        assertEquals("第一段&說明\n第二段 #tag", p.text)
        assertEquals(listOf("https://scontent.xx.fbcdn.net/v/t39/1.jpg?a=1&b=2"), p.images)
        assertNull(TextTools.parseFbEmbed("<html><body>Log in to continue</body></html>"))
        assertEquals("https://www.facebook.com/Pupsker/posts/1470835621842529",
            TextTools.fbPostUrl("https://www.facebook.com/Pupsker/posts/looks-like-warframe-killed-it/1470835621842529/"))
        assertEquals("https://www.facebook.com/a/posts/pfbid02abc", TextTools.fbPostUrl("https://www.facebook.com/a/posts/some-title/pfbid02abc/"))
        assertEquals("https://www.facebook.com/a/posts/123/", TextTools.fbPostUrl("https://www.facebook.com/a/posts/123/"))
        assertTrue(TextTools.fbEmbedUrl("https://www.facebook.com/a/posts/1/").startsWith("https://www.facebook.com/plugins/post.php?href=https%3A%2F%2F"))
    }

    @Test fun repeatsCollapsed() {
        val (t, r) = TextTools.collapseRepeats("你好" + "ล้".repeat(40) + "結束")
        assertEquals("你好ล้ล้…結束", t)
        assertTrue(r > 0.8)
        val (t2, r2) = TextTools.collapseRepeats("這是一段正常的句子，哈哈哈。")
        assertEquals("這是一段正常的句子，哈哈哈。", t2)
        assertEquals(0.0, r2, 0.0)
    }

    @Test fun senseVoiceLanguageCheck() {
        // 實測：法文被 SenseVoice 聽成幾個字或韓文；英文、中文正常
        assertEquals(false, LocalAsr.svLooksRight("한 미양.", "ko", "Speech", 16.4))
        assertEquals(false, LocalAsr.svLooksRight("Yeah.", "en", "Applause", 21.1))
        assertEquals(true, LocalAsr.svLooksRight("今天我們來談談這個新聞，其實事情是這樣的", "zh", "Speech", 3.0))
        assertEquals(null, LocalAsr.svLooksRight("", "nospeech", "Event_UNK", 17.4))
        assertEquals(null, LocalAsr.svLooksRight("Hi", "en", "Speech", 1.0))
        val sr = 16000
        val a = FloatArray(sr * 10)
        for (i in 0 until sr * 4) a[i] = (0.2 * Math.sin(i * 0.05)).toFloat()
        assertEquals(4.0, Chunker.activeSeconds(a, sr), 0.2)
    }
}
