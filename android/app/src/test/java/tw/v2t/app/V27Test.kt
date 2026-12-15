package tw.v2t.app

import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.7：申請教學字串；事實查核改由 AI 自己搜尋查核機構 */
class V27Test {

    @Test fun guidesInMainLanguages() {
        for (lang in listOf("en", "zh-TW", "zh-CN", "ja", "ko")) {
            val keys = java.io.File("../i18n/$lang.txt").readLines().map { it.substringBefore(" = ") }.toSet()
            for (k in listOf("guide_groq", "guide_gemini", "guide_generic", "key_how", "img_extra"))
                assertTrue("$lang $k", k in keys)
        }
    }

    /** 拿掉事實查核資料庫：共通規則要 AI 自己搜尋查核機構，結論下面寫一行「🔎」 */
    @Test fun factCheckersLineInPrompts() {
        for (lang in listOf("en", "zh-TW", "zh-CN", "ja", "ko")) {
            val common = java.io.File("../i18n/$lang.txt").readLines().first { it.startsWith("prompt_common = ") }
            assertTrue(lang, common.contains("🔎"))
        }
        for (f in java.io.File("../i18n").listFiles { x -> x.name.endsWith(".txt") }.orEmpty()) {
            val keys = f.readLines().map { it.substringBefore(" = ") }.toSet()
            for (k in listOf("opt_fc", "pref_fc", "fc_key_msg", "guide_fc", "sec_factcheck", "fc_title"))
                assertTrue("${f.name} $k 要拿掉", k !in keys)
        }
    }
}
