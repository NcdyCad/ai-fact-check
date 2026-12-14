package tw.v2t.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextToolsTest {
    private val prompt = MainActivity.ZH_PROMPT

    @Test fun fbTitleIsCleaned() {
        val desc = "粉塵火災別貿然用直射水柱滅火！水柱可能揚起堆積的粉塵，形成粉塵雲，增加二次爆炸的風險。\n\n⚠️ 免責聲明：本文僅供職業安全衛生宣導。"
        val raw = "160K views · 464 reactions | 粉塵火災別貿然用直射水柱滅火！水柱可能揚起堆積的粉塵，形成粉塵雲，增加二次爆炸的風險。 ⚠️ 免責聲明：本文僅供職業安全衛生宣導。 #粉塵爆炸 | 景明化工 研究X生活"
        assertEquals("粉塵火災別貿然用直射水柱滅火！", TextTools.cleanTitle(raw, "景明化工 研究X生活", desc))
    }

    @Test fun youtubeTitleUntouched() {
        val t = "Inside the Mind of a Master Procrastinator | Tim Urban | TED"
        assertEquals(t, TextTools.cleanTitle(t, "TED", "Tim Urban knows that procrastination..."))
    }

    @Test fun promptEchoMeansNoSpeech() {
        // 這部 FB 影片實際得到的結果：Whisper 只把提示句的後半段吐回來
        val body = """{"text":"請使用繁體中文與標點符號。","segments":[
            {"start":0,"end":15.7,"text":"請使用繁體中文與標點符號。","no_speech_prob":0.41,"avg_logprob":-0.62}]}"""
        assertEquals("", TextTools.cleanWhisper(body, prompt))
    }

    @Test fun plainTextEchoAlsoCaught() {
        assertEquals("", TextTools.cleanWhisper("""{"text":"以下是繁體中文的影片內容"}""", prompt))
    }

    @Test fun realSpeechKeptNoiseDropped() {
        val body = """{"text":"x","segments":[
            {"start":0,"end":4,"text":"大家好，今天來談粉塵爆炸。","no_speech_prob":0.02,"avg_logprob":-0.21},
            {"start":4,"end":9,"text":"字幕由Amara.org社區提供","no_speech_prob":0.20,"avg_logprob":-0.5},
            {"start":9,"end":12,"text":"嗯嗯嗯","no_speech_prob":0.85,"avg_logprob":-1.3},
            {"start":12,"end":15,"text":"千萬不要用水柱直接噴。","no_speech_prob":0.05,"avg_logprob":-0.3}]}"""
        val out = TextTools.cleanWhisper(body, prompt)
        assertEquals("大家好，今天來談粉塵爆炸。\n千萬不要用水柱直接噴。", out)
        assertTrue(!out.contains("Amara"))
    }

    @Test fun noisySpeechIsKept() {
        // 背景爆炸聲很大、但確實有人講話：沒人聲機率偏高，信心卻很好 → 要保留
        val body = """{"text":"x","segments":[
            {"start":0,"end":2.2,"text":"消防员用的是冲击力强的直流水枪","no_speech_prob":0.65,"avg_logprob":-0.14}]}"""
        assertEquals("消防员用的是冲击力强的直流水枪", TextTools.cleanWhisper(body, prompt))
    }
}
