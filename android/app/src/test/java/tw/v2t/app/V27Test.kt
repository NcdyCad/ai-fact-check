package tw.v2t.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.7：AI 挑關鍵說法再查事實查核資料庫、申請教學字串 */
class V27Test {

    @Test fun claimsParsed() {
        val a = "1. 台積電將在高雄設立 2 奈米廠\n2) 「疫苗含有晶片」\n- **5G 會傳播病毒**\n\n• 5G 會傳播病毒\n"
        assertEquals(listOf("台積電將在高雄設立 2 奈米廠", "疫苗含有晶片", "5G 會傳播病毒"), FactCheck.parseClaims(a))
        assertEquals(emptyList<String>(), FactCheck.parseClaims("NONE"))
        // 前言、太短的行不要
        assertEquals(listOf("Eiffel Tower sold for scrap"), FactCheck.parseClaims("Here are the claims:\nok\nEiffel Tower sold for scrap"))
        // 最多 3 句
        assertEquals(3, FactCheck.parseClaims("aaaa one\nbbbb two\ncccc three\ndddd four").size)
    }

    @Test fun longContentSampled() {
        val t = "頭".repeat(30_000) + "中".repeat(30_000) + "尾".repeat(30_000)
        val s = FactCheck.sample(t)
        assertTrue(s.length in 20_000..20_010)
        assertTrue(s.startsWith("頭") && s.endsWith("尾") && s.contains("中"))
        assertEquals("短內容", FactCheck.sample("短內容"))
        val p = FactCheck.pickPrompt("影片內容")
        assertTrue(p.contains("2-3") && p.endsWith("影片內容"))
    }

    @Test fun guidesInMainLanguages() {
        for (lang in listOf("en", "zh-TW", "zh-CN", "ja", "ko")) {
            val keys = java.io.File("../i18n/$lang.txt").readLines().map { it.substringBefore(" = ") }.toSet()
            for (k in listOf("guide_groq", "guide_gemini", "guide_fc", "guide_generic", "key_how", "img_extra"))
                assertTrue("$lang $k", k in keys)
        }
    }
}
