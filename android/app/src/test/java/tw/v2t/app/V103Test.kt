package tw.v2t.app

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.0.3：外部評估報告找到的資料清理問題（金額、年份、更正聲明、正常語句被當雜訊）、
 * 網址括號、很短的社群回覆、引用網址檢查，以及 OpenAI 聽寫模型停用後的自動替換。
 */
class V103Test {

    // ───── 數字不能被改寫 ─────

    @Test fun largeAmountKeptExactly() {
        val t = "根據公開資料，今年度總預算和去年度完全相同，金額為1000000元。"
        val (out, ratio) = TextTools.collapseRepeats(t)
        assertEquals(t, out)
        assertEquals(0.0, ratio, 0.0)
        // 電話、序號這類重複數字也不縮
        assertEquals("請撥 0800000000", TextTools.collapseRepeats("請撥 0800000000").first)
    }

    @Test fun stuckRepeatsStillCollapsed() {
        val (out, ratio) = TextTools.collapseRepeats("ล้ล้ล้ล้ล้ล้ล้ล้ล้ล้")
        assertTrue(out.endsWith("…"))
        assertTrue(ratio > 0.5)
    }

    @Test fun vttNumberOnlyCueTextKept() {
        val vtt = "WEBVTT\n\n1\n00:00:01.000 --> 00:00:03.000\n2024\n年度決算\n\n2\n00:00:03.000 --> 00:00:05.000\n100\n"
        assertEquals("2024\n年度決算\n100", TextTools.parseSubs("sub.vtt", vtt))
    }

    @Test fun vttCueNumbersStillDropped() {
        val vtt = "WEBVTT\n\n12\n00:00:01.000 --> 00:00:02.000\n第一句\n\n13\n00:00:02.000 --> 00:00:03.000\n第二句\n"
        assertEquals("第一句\n第二句", TextTools.parseSubs("sub.vtt", vtt))
    }

    // ───── 更正聲明、正常語句不能被丟掉 ─────

    @Test fun shortCorrectionParagraphKept() {
        val html = "<html><body><article><p>網路流傳文章指出本市下個月將全面暫停所有公車路線營運，消息已經在多個社群平台上轉傳，並引起民眾討論。</p>" +
            "<p>此為假訊息。</p></article></body></html>"
        val text = TextTools.parsePage(html).text
        assertTrue(text, text.contains("此為假訊息。"))
    }

    @Test fun shortMenuItemsStillDropped() {
        val html = "<html><body><ul><li>首頁</li><li>關於我們</li></ul><p>這是一段夠長的正文內容，用來確認選單會被去掉。</p></body></html>"
        val text = TextTools.parsePage(html).text
        assertFalse(text, text.contains("首頁"))
    }

    private fun seg(text: String, nsp: Double = 0.01, lp: Double = -0.2) =
        """{"start":0,"end":3,"text":"$text","no_speech_prob":$nsp,"avg_logprob":$lp}"""

    @Test fun speechAboutLikesKept() {
        val body = """{"language":"zh","text":"x","segments":[${seg("這篇貼文有十萬人點贊，數據來自公開報告。")}]}"""
        assertEquals("這篇貼文有十萬人點贊，數據來自公開報告。", TextTools.cleanWhisper(body, MainActivity.ZH_PROMPT))
    }

    @Test fun whisperHallucinationsStillDropped() {
        for (t in listOf("請不吝點贊 訂閱 轉發 打賞支持明鏡與點點欄目", "字幕由Amara.org社區提供", "感謝觀看", "字幕志願者 楊茜茜")) {
            val body = """{"language":"zh","text":"x","segments":[${seg(t)}]}"""
            assertEquals(t, "", TextTools.cleanWhisper(body, MainActivity.ZH_PROMPT))
        }
    }

    @Test fun fullTextWithOutroIsKept() {
        // gpt-transcribe 沒有分段：整份逐字稿最後有「感謝觀看」，不能整份丟掉
        val t = "今天我們要談網路上流傳的公車停駛消息，市政府已經出面澄清，所有路線都正常營運。感謝觀看"
        assertEquals(t, TextTools.cleanWhisper("""{"text":"$t"}""", MainActivity.ZH_PROMPT))
    }

    // ───── 網址、社群回覆、引用 ─────

    @Test fun balancedParenthesisKeptInUrl() {
        assertEquals("https://en.wikipedia.org/wiki/Mercury_(planet)", TextTools.findUrl("看這個 https://en.wikipedia.org/wiki/Mercury_(planet)"))
        assertEquals("https://example.com/a", TextTools.findUrl("(see https://example.com/a)."))
        assertEquals("https://example.com/a", TextTools.findUrl("https://example.com/a,"))
    }

    @Test fun shortReplyOnHeadingLine() {
        assertEquals("這則消息尚未證實。", TextTools.socialReply("結論\n\n💬 社群回覆：這則消息尚未證實。"))
        // 冒號結尾的是引言，回覆在下一行
        assertEquals("這是謠言，請大家查證後再轉傳。", TextTools.socialReply("💬 社群回覆：\n這是謠言，請大家查證後再轉傳。"))
        assertNull(TextTools.socialReply("💬 社群回覆：可以這樣回："))
    }

    @Test fun webUrlCheck() {
        assertTrue(TextTools.isWebUrl("https://a.example/1"))
        assertTrue(TextTools.isWebUrl("https://vertexaisearch.cloud.google.com/grounding-api-redirect/AbC-12"))
        assertFalse(TextTools.isWebUrl(""))
        assertFalse(TextTools.isWebUrl("   "))
        assertFalse(TextTools.isWebUrl("about:blank"))
        assertFalse(TextTools.isWebUrl("https://"))
        assertFalse(TextTools.isWebUrl("ftp://a.example/1"))
    }

    // ───── OpenAI 聽寫模型停用 ─────

    private class FakePrefs(vararg kv: Pair<String, String>) : SharedPreferences {
        val m = HashMap<String, Any?>(kv.toMap())
        override fun getAll(): MutableMap<String, *> = m
        override fun getString(k: String, d: String?) = m[k] as String? ?: d
        override fun getStringSet(k: String, d: MutableSet<String>?) = d
        override fun getInt(k: String, d: Int) = d
        override fun getLong(k: String, d: Long) = d
        override fun getFloat(k: String, d: Float) = d
        override fun getBoolean(k: String, d: Boolean) = d
        override fun contains(k: String) = k in m
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = throw UnsupportedOperationException()
    }

    @Test fun retiredOpenAiAsrModelsReplaced() {
        assertEquals("gpt-transcribe", Cfg.asr(FakePrefs("asrProvider" to "OPENAI")) { "k" }.model)
        for (old in listOf("whisper-1", "gpt-4o-transcribe", "gpt-4o-mini-transcribe", "gpt-4o-transcribe-diarize"))
            assertEquals(old, "gpt-transcribe", Cfg.asr(FakePrefs("asrProvider" to "OPENAI", "asrModel.OPENAI" to old)) { "k" }.model)
        // 自己架的伺服器、Groq 不受影響
        assertEquals("whisper-1", Cfg.asr(FakePrefs("asrProvider" to "CUSTOM", "asrUrl" to "https://x.example/v1")) { "" }.model)
        assertEquals("whisper-large-v3", Cfg.asr(FakePrefs()) { "k" }.model)
    }

    @Test fun heardLanguageFromEitherFormat() {
        assertEquals("zh", TextTools.heardLang("""{"language":"zh","text":"x"}"""))
        assertEquals("en", TextTools.heardLang("""{"text":"x","languages":[{"code":"en"}]}"""))
        assertEquals("", TextTools.heardLang("""{"text":"x","languages":[]}"""))
        assertEquals("", TextTools.heardLang("not json"))
    }
}
