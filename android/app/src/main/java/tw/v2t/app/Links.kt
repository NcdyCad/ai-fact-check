package tw.v2t.app

import org.json.JSONObject

/**
 * 從 AI 的回答裡找出網址（畫面、來源清單、社群回覆共用同一套規則，才不會這裡認得、那裡切斷）。
 * 網址裡成對的括號算網址的一部分：https://en.wikipedia.org/wiki/Mercury_(planet)
 */
object Links {
    /** 連結文字：可以有一層方括號（Grok、Perplexity 的引用是 [[1]](網址)） */
    private const val LABEL = "(?:[^\\[\\]\\n]++|\\[[^\\[\\]\\n]*+\\])+"
    /** [文字](網址 "標題") 裡的網址：最多兩層成對的括號 */
    private const val MD_URL = "https?://(?:[^\\s()<>]++|\\((?:[^\\s()<>]++|\\([^\\s()<>]*+\\))*+\\))+"
    private const val STOP = "\\s<>()\\[\\]（）「」『』《》【】，。、；！？\""
    /** 直接寫在文字裡的網址：遇到空白、全形標點、沒成對的括號就停 */
    private const val BARE_URL = "https?://(?:[^$STOP]++|\\([^$STOP]*+\\))+"

    /** 第 1 組是文字、第 2 組是網址 */
    const val MD = "\\[($LABEL)\\]\\(\\s*<?($MD_URL)>?(?:\\s+(?:\"[^\"\\n]*\"|'[^'\\n]*'))?\\s*\\)"
    const val BARE = "($BARE_URL)"

    val md = Regex(MD, RegexOption.IGNORE_CASE)
    val bare = Regex(BARE, RegexOption.IGNORE_CASE)

    /** 網址後面黏著的標點、Markdown 粗體符號不算網址 */
    fun trimUrl(u: String) = u.trimEnd('.', ',', ';', ':', '!', '?', '\'', '"', '*', '|')

    /** 文字裡所有的網址（Markdown 連結和直接寫的都算） */
    fun urls(s: String): List<String> {
        val a = md.findAll(s).map { it.groupValues[2] }.toList()
        return (a + bare.findAll(md.replace(s, " ")).map { trimUrl(it.value) }).distinct()
    }
}

/**
 * JSON 欄位的文字。值是 null 時回空字串：Android 內建的 optString 會回 "null" 這四個字，
 * 例如影片沒有作者時會顯示成「頻道：null」（電腦上跑的單元測試用另一套 JSON 程式庫，測不出來）。
 */
fun JSONObject.str(name: String, fallback: String = ""): String = if (isNull(name)) fallback else optString(name, fallback)
