package tw.v2t.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChineseConverterTest {
    private val dir = File("src/main/assets/opencc")
    private val conv = ChineseConverter(
        File(dir, "STPhrases.txt").inputStream(), File(dir, "STCharacters.txt").inputStream(),
        File(dir, "TWVariants.txt").inputStream())

    @Test fun fbNarrationConverted() {
        // 這部 FB 影片本地 Whisper 實際聽出來的旁白
        val s = "消防员用的是冲击力强的直流水枪\n地面和设备上原本安静的沉积粉尘\n在极短时间内形成达到爆炸下限的粉尘云\n现场还有余火\n二次爆炸随机被触发"
        assertTrue(conv.looksSimplified(s))
        assertEquals("消防員用的是衝擊力強的直流水槍\n地面和設備上原本安靜的沉積粉塵\n在極短時間內形成達到爆炸下限的粉塵雲\n現場還有餘火\n二次爆炸隨機被觸發",
            conv.toTraditional(s))
    }

    @Test fun phrasesBeatSingleChars() {
        assertEquals("頭髮", conv.toTraditional("头发"))
        assertEquals("發現", conv.toTraditional("发现"))
    }

    @Test fun traditionalTextLeftAlone() {
        val t = "大學的時候，我主修政治學，這表示我必須要寫很多論文。皇后住在宮裡。"
        assertFalse(conv.looksSimplified(t))
        assertEquals(t, conv.toTraditionalIfNeeded(t))
    }

    @Test fun japaneseLeftAlone() {
        // 日文漢字「国」「学」「気」也是簡體字，但有假名就不能轉
        val ja = "日本の国立大学で気候変動について学んだ。"
        assertFalse(conv.looksSimplified(ja))
    }
}
