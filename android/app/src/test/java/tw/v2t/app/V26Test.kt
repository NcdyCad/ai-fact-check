package tw.v2t.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.6：X 貼文、事實查核資料庫、語言提示、社群回覆 */
class V26Test {

    @Test fun tweetIds() {
        assertEquals("20", XPost.id("https://x.com/jack/status/20"))
        assertEquals("440322224407314432", XPost.id("https://twitter.com/TheEllenShow/status/440322224407314432?s=20&t=abc"))
        assertEquals("123", XPost.id("https://mobile.twitter.com/a_b/statuses/123/photo/1"))
        assertEquals("123", XPost.id("https://x.com/i/web/status/123"))
        assertEquals("123", XPost.id("https://fxtwitter.com/someone/status/123"))
        assertNull(XPost.id("https://x.com/jack"))
        assertNull(XPost.id("https://notx.com/a/status/1"))
    }

    /** 實際從 api.fxtwitter.com 拿到的格式（精簡過） */
    @Test fun fxTwitterParsed() {
        val json = """{"code":200,"message":"OK","tweet":{"url":"https://x.com/TheEllenShow/status/440322224407314432","id":"440322224407314432",
            "text":"If only Bradley's arm was longer. Best photo ever. #oscars","author":{"screen_name":"TheEllenShow","name":"Ellen DeGeneres"},
            "created_timestamp":1393815973,"community_note":null,"lang":"en",
            "media":{"all":[{"type":"photo","url":"https://pbs.twimg.com/media/BhxWutnCEAAtEQ6.jpg?name=orig"}],
            "photos":[{"type":"photo","url":"https://pbs.twimg.com/media/BhxWutnCEAAtEQ6.jpg?name=orig","width":1920,"height":1080}]}}}"""
        val p = XPost.parseFx(json)!!
        assertEquals("If only Bradley's arm was longer. Best photo ever. #oscars", p.text)
        assertEquals("Ellen DeGeneres", p.author)
        assertEquals("TheEllenShow", p.handle)
        assertEquals(1393815973L, p.time)
        assertEquals(listOf("https://pbs.twimg.com/media/BhxWutnCEAAtEQ6.jpg?name=large"), p.photos)
        assertFalse(p.hasVideo)
        assertEquals("", p.note)

        val withNote = """{"code":200,"tweet":{"text":"Big news","author":{"name":"A","screen_name":"a"},
            "media":{"videos":[{"url":"https://video.twimg.com/x.mp4"}]},
            "quote":{"text":"original claim","author":{"name":"B"}},
            "community_note":{"text":"This video is from 2019, not this week."}}}"""
        val q = XPost.parseFx(withNote)!!
        assertTrue(q.hasVideo)
        assertEquals("original claim", q.quote)
        assertEquals("B", q.quoteAuthor)
        assertEquals("This video is from 2019, not this week.", q.note)

        assertNull(XPost.parseFx("""{"code":404,"message":"NOT_FOUND"}"""))
        assertNull(XPost.parseFx("not json"))
    }

    /** 實際從 publish.x.com/oembed 拿到的格式 */
    @Test fun oembedParsed() {
        val json = """{"url":"https:\/\/x.com\/TheEllenShow\/status\/440322224407314432","author_name":"The Ellen Show",
            "html":"<blockquote class=\"twitter-tweet\" data-dnt=\"true\"><p lang=\"en\" dir=\"ltr\">If only Bradley&#39;s arm was longer. Best photo ever. <a href=\"https:\/\/x.com\/hashtag\/oscars?src=hash&amp;ref_src=twsrc%5Etfw\">#oscars<\/a> <a href=\"http:\/\/t.co\/C9U5NOtGap\">pic.twitter.com\/C9U5NOtGap<\/a><\/p>&mdash; The Ellen Show (@TheEllenShow) <a href=\"https:\/\/x.com\/TheEllenShow\/status\/440322224407314432?ref_src=twsrc%5Etfw\">March 3, 2014<\/a><\/blockquote>\n\n"}"""
        val p = XPost.parseOembed(json)!!
        assertEquals("If only Bradley's arm was longer. Best photo ever. #oscars", p.text)
        assertEquals("The Ellen Show", p.author)
        assertEquals("TheEllenShow", p.handle)
        assertEquals("March 3, 2014", p.date)
        assertTrue(p.maybeMedia)
        assertFalse(p.viaFx)
    }

    /** Google Fact Check Tools 的 claims:search 回應格式 */
    @Test fun factCheckParsed() {
        val json = """{"claims":[
            {"text":"喝溫水可以治百病","claimant":"網傳","claimReview":[{"publisher":{"name":"台灣事實查核中心","site":"tfc-taiwan.org.tw"},
              "url":"https://tfc-taiwan.org.tw/articles/1","title":"【錯誤】網傳喝溫水治百病","reviewDate":"2025-03-01T00:00:00Z","textualRating":"錯誤","languageCode":"zh"}]},
            {"text":"dup","claimReview":[{"publisher":{"site":"example.org"},"url":"https://tfc-taiwan.org.tw/articles/1","textualRating":"False"}]},
            {"text":"no review"}
          ],"nextPageToken":"x"}"""
        val r = FactCheck.parse(json)
        assertEquals(1, r.size)
        assertEquals("台灣事實查核中心", r[0].publisher)
        assertEquals("錯誤", r[0].rating)
        assertEquals("2025-03-01", r[0].date)
        assertTrue(FactCheck.parse("{}").isEmpty())
        assertTrue(FactCheck.parse("oops").isEmpty())
        assertTrue(FactCheck.url("溫水 治病", "K").contains("query=%E6%BA%AB"))
    }

    @Test fun factCheckQuery() {
        assertEquals("喝溫水可以治百病 是真的嗎", FactCheck.query("「喝溫水可以治百病」😱 是真的嗎 https://x.com/a/status/1"))
        val long = "Scientists confirm that drinking hot water every morning cures all known diseases according to a new study"
        val q = FactCheck.query(long, 40)
        assertTrue(q.length <= 40 && !q.endsWith(" ") && long.startsWith(q))
        assertEquals("喝溫水可以治百病", FactCheck.shorter("喝溫水可以治百病，醫生都不說的秘密"))
        assertNull(FactCheck.shorter("短"))
    }

    @Test fun whisperLanguageHint() {
        assertEquals("de", TextTools.whisperLang("de"))
        assertEquals("en", TextTools.whisperLang("en-US"))
        assertEquals("zh", TextTools.whisperLang("zh-Hant"))
        assertEquals("he", TextTools.whisperLang("iw"))
        assertNull(TextTools.whisperLang(null))
        assertNull(TextTools.whisperLang(""))
        assertNull(TextTools.whisperLang("zxx"))
        assertNull(TextTools.whisperLang("fil"))
    }

    @Test fun socialReplyExtracted() {
        val a = "✅ 大致正確\n\n1. 說法 → 正確\n\n來源：\n1. https://a.example\n\n💬 社群回覆\n這則說法大致正確，不過數字是 2023 年的。\n可以參考：https://tfc-taiwan.org.tw/x"
        assertEquals("這則說法大致正確，不過數字是 2023 年的。\n可以參考：https://tfc-taiwan.org.tw/x", TextTools.socialReply(a))
        val b = "Verdict…\n\n### 💬 Reply\n> **Actually, this photo is from 2019.** See https://x.y\n\n---\nfooter"
        assertEquals("Actually, this photo is from 2019. See https://x.y", TextTools.socialReply(b))
        assertEquals("「這是舊聞，2019 年就澄清過了，大家別再傳囉。」".trim('「', '」'),
            TextTools.socialReply("…\n💬 社群回覆：「這是舊聞，2019 年就澄清過了，大家別再傳囉。」"))
        // 回覆後面空一行又有別的說明：只取回覆那一段；標題下面先空一行也可以
        assertEquals("這張照片是 2019 年的喔。", TextTools.socialReply("…\n💬 社群回覆\n\n這張照片是 2019 年的喔。\n\n（以上僅供參考）"))
        assertNull(TextTools.socialReply("沒有回覆段落"))
    }

    @Test fun sharpToneInEveryLanguage() {
        assertEquals(Social.SHARP, Social.of("SHARP"))
        val dir = java.io.File("../i18n")
        val langs = dir.listFiles { f -> f.name.endsWith(".txt") }.orEmpty()
        assertEquals(12, langs.size)
        for (f in langs) assertTrue(f.name, f.readLines().any { it.startsWith("social_sharp = ") })
        // 說法數量看資訊量（最多 10 個），其餘列為「未細查」（2.8 起不再只看長短）
        val en = java.io.File(dir, "en.txt").readText()
        assertTrue(en.contains("up to 10") && en.contains("Not checked"))
    }

    @Test fun shortUrls() {
        assertEquals("🔗example.com", Markdown.shortUrl("https://www.example.com/a/b?c=1"))
        assertEquals("🔗tfc-taiwan.org.tw", Markdown.shortUrl("https://tfc-taiwan.org.tw/articles/1"))
    }
}
