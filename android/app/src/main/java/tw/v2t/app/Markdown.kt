package tw.v2t.app

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BulletSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.URLSpan

/** 把 AI 回答常見的 Markdown（標題、粗體、清單、連結、表格）轉成手機上好讀的樣子 */
object Markdown {

    /** 粗體、程式碼、[文字](網址)、斜體、裸露的長網址（只顯示網域，點了一樣開得到，畫面不會被網址塞滿） */
    private val inline = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__|`([^`]+)`|" + Links.MD +
        "|(?<![*\\w])\\*(?!\\s)([^*\\n]+?)(?<!\\s)\\*(?!\\*)|" + Links.BARE, RegexOption.IGNORE_CASE)

    private val br = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)

    /** mark：網址 → 要接在連結後面的提醒（例如「⚠️ 未核對」），沒有就 null */
    fun render(md: String, accent: Int, sub: Int, indent: Int, mark: (String) -> String? = { null }): CharSequence {
        val sb = SpannableStringBuilder()
        var inCode = false
        // AI 常在表格裡用 <br> 換行：表格的一列要留在同一行，其他地方就真的換行
        val lines = md.replace("\r", "").lines().flatMap { l ->
            if (!br.containsMatchIn(l)) listOf(l) else if (l.trim().startsWith("|")) listOf(br.replace(l, " ")) else br.split(l)
        }
        for (raw in lines) {
            var line = raw.trimEnd()
            if (line.trimStart().startsWith("```")) { inCode = !inCode; continue }
            val start = sb.length
            if (inCode) {
                sb.append(line).append('\n')
                sb.setSpan(TypefaceSpan("monospace"), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                continue
            }
            val t = line.trim()
            when {
                t.isEmpty() -> { if (sb.isNotEmpty() && !sb.endsWith("\n\n")) sb.append('\n'); continue }
                Regex("^(-{3,}|\\*{3,}|_{3,})$").matches(t) -> {
                    sb.append("────────\n")
                    sb.setSpan(ForegroundColorSpan(sub), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    continue
                }
                // 表格：分隔列跳過，其他列用「｜」隔開
                t.startsWith("|") && t.endsWith("|") -> {
                    if (Regex("^\\|[\\s:|-]+\\|$").matches(t)) continue
                    line = t.trim('|').split("|").joinToString("  ｜  ") { it.trim() }
                    appendInline(sb, line, accent, sub, mark)
                    sb.append('\n')
                    continue
                }
            }
            val h = Regex("^(#{1,6})\\s+(.*)").find(t)
            if (h != null) {
                if (sb.isNotEmpty() && !sb.endsWith("\n\n")) sb.append('\n')
                val s = sb.length
                appendInline(sb, h.groupValues[2].trim().trimEnd('#').trim(), accent, sub, mark)
                val lvl = h.groupValues[1].length
                sb.setSpan(StyleSpan(Typeface.BOLD), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(RelativeSizeSpan(if (lvl <= 1) 1.25f else if (lvl == 2) 1.15f else 1.05f), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.append('\n')
                continue
            }
            val lead = raw.length - raw.trimStart().length
            val level = (lead / 2).coerceAtMost(3)
            val bullet = Regex("^[-*+•]\\s+(.*)").find(t)
            val num = Regex("^(\\d+[.)])\\s+(.*)").find(t)
            val quote = Regex("^>\\s?(.*)").find(t)
            when {
                bullet != null -> {
                    val s = sb.length
                    appendInline(sb, bullet.groupValues[1], accent, sub, mark)
                    sb.append('\n')
                    sb.setSpan(LeadingMarginSpan.Standard(indent * level), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(BulletSpan(indent / 2, accent), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                num != null -> {
                    val s = sb.length
                    sb.append(num.groupValues[1]).append(' ')
                    appendInline(sb, num.groupValues[2], accent, sub, mark)
                    sb.append('\n')
                    sb.setSpan(LeadingMarginSpan.Standard(indent * level, indent * level + indent), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                quote != null -> {
                    val s = sb.length
                    appendInline(sb, quote.groupValues[1], accent, sub, mark)
                    sb.append('\n')
                    sb.setSpan(LeadingMarginSpan.Standard(indent / 2), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(sub), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                else -> { appendInline(sb, t, accent, sub, mark); sb.append('\n') }
            }
        }
        while (sb.isNotEmpty() && sb.last() == '\n') sb.delete(sb.length - 1, sb.length)
        return sb
    }

    /** https://www.example.com/a/b?c → 🔗example.com */
    fun shortUrl(u: String): String = "🔗" + host(u).ifEmpty { u }

    /** 網址實際連到的網域（去掉 www.）；https://good.com@evil.com/ 這種寫法連的是 evil.com */
    fun host(u: String): String = runCatching {
        // 瀏覽器把 \ 當成 /：https://evil.com\@good.com 開的是 evil.com，但 java.net.URL 會說是 good.com
        java.net.URL(u.replace('\\', '/')).host
    }.getOrNull().orEmpty().lowercase().removePrefix("www.")

    /** 搜尋服務自己的轉址網域：標題才是真正的網站，網域對使用者沒有意義（Gemini 的來源都是這種） */
    private val redirectHosts = setOf("vertexaisearch.cloud.google.com")

    /**
     * 連結文字後面要不要補上實際的網域：文字可以寫成「官方查核中心」，連的卻是別的網站。
     * 文字裡已經看得到這個網域、或是搜尋服務的轉址網址時不用補，回傳 null。
     */
    fun hostToShow(text: String, u: String): String? {
        val h = host(u)
        if (h.isEmpty() || h in redirectHosts) return null
        // 要是完整的網域：notevil.com、evil.com.tw 都不算寫了 evil.com
        val shown = Regex("(?<![\\w.-])" + Regex.escape(h) + "(?![\\w-]|\\.[\\w-])").containsMatchIn(text.lowercase())
        return if (shown) null else h
    }

    private fun appendInline(sb: SpannableStringBuilder, s: String, accent: Int, sub: Int, mark: (String) -> String?) {
        var i = 0
        for (m in inline.findAll(s)) {
            sb.append(s, i, m.range.first)
            val st = sb.length
            val g = m.groupValues
            when {
                g[1].isNotEmpty() || g[2].isNotEmpty() -> {
                    appendInline(sb, g[1].ifEmpty { g[2] }, accent, sub, mark)   // 粗體裡面可能有連結
                    sb.setSpan(StyleSpan(Typeface.BOLD), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                g[3].isNotEmpty() -> {
                    sb.append(g[3])
                    sb.setSpan(TypefaceSpan("monospace"), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                g[4].isNotEmpty() -> {
                    sb.append(g[4])
                    sb.setSpan(URLSpan(g[5]), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(accent), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    // 連結文字後面補上實際連到的網域（灰色小字），點之前就看得到會開到哪裡
                    hostToShow(g[4], g[5])?.let { h ->
                        val hs = sb.length
                        sb.append(" (").append(h).append(")")
                        sb.setSpan(ForegroundColorSpan(sub), hs, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        sb.setSpan(RelativeSizeSpan(0.85f), hs, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    appendMark(sb, mark(g[5]), sub)
                }
                g[6].isNotEmpty() -> {
                    appendInline(sb, g[6], accent, sub, mark)
                    sb.setSpan(StyleSpan(Typeface.ITALIC), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                g[7].isNotEmpty() -> {
                    val u = Links.trimUrl(g[7])
                    sb.append(shortUrl(u))
                    sb.setSpan(URLSpan(u), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(accent), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    appendMark(sb, mark(u), sub)
                    sb.append(g[7].substring(u.length))
                }
            }
            i = m.range.last + 1
        }
        sb.append(s, i, s.length)
    }

    /** 連結後面的灰色小字提醒 */
    private fun appendMark(sb: SpannableStringBuilder, m: String?, sub: Int) {
        if (m.isNullOrEmpty()) return
        val st = sb.length
        sb.append(" ").append(m)
        sb.setSpan(ForegroundColorSpan(sub), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(RelativeSizeSpan(0.85f), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}
