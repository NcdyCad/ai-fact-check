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
    private val inline = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__|`([^`]+)`|\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)|(?<![*\\w])\\*([^*\\n]+)\\*(?!\\*)|" +
        "(https?://[^\\s<>()\\[\\]（）「」『』，。、；！？]+)")

    fun render(md: String, accent: Int, sub: Int, indent: Int): CharSequence {
        val sb = SpannableStringBuilder()
        var inCode = false
        val lines = md.replace("\r", "").lines()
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
                    appendInline(sb, line, accent)
                    sb.append('\n')
                    continue
                }
            }
            val h = Regex("^(#{1,6})\\s+(.*)").find(t)
            if (h != null) {
                if (sb.isNotEmpty() && !sb.endsWith("\n\n")) sb.append('\n')
                val s = sb.length
                appendInline(sb, h.groupValues[2].trim().trimEnd('#').trim(), accent)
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
                    appendInline(sb, bullet.groupValues[1], accent)
                    sb.append('\n')
                    sb.setSpan(LeadingMarginSpan.Standard(indent * level), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(BulletSpan(indent / 2, accent), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                num != null -> {
                    val s = sb.length
                    sb.append(num.groupValues[1]).append(' ')
                    appendInline(sb, num.groupValues[2], accent)
                    sb.append('\n')
                    sb.setSpan(LeadingMarginSpan.Standard(indent * level, indent * level + indent), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                quote != null -> {
                    val s = sb.length
                    appendInline(sb, quote.groupValues[1], accent)
                    sb.append('\n')
                    sb.setSpan(LeadingMarginSpan.Standard(indent / 2), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(sub), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                else -> { appendInline(sb, t, accent); sb.append('\n') }
            }
        }
        while (sb.isNotEmpty() && sb.last() == '\n') sb.delete(sb.length - 1, sb.length)
        return sb
    }

    /** https://www.example.com/a/b?c → 🔗example.com */
    fun shortUrl(u: String): String = "🔗" + (Regex("^https?://(?:www\\.)?([^/?#:]+)").find(u)?.groupValues?.get(1) ?: u)

    private fun appendInline(sb: SpannableStringBuilder, s: String, accent: Int) {
        var i = 0
        for (m in inline.findAll(s)) {
            sb.append(s, i, m.range.first)
            val st = sb.length
            val g = m.groupValues
            when {
                g[1].isNotEmpty() || g[2].isNotEmpty() -> {
                    sb.append(g[1].ifEmpty { g[2] })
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
                }
                g[6].isNotEmpty() -> {
                    sb.append(g[6])
                    sb.setSpan(StyleSpan(Typeface.ITALIC), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                g[7].isNotEmpty() -> {
                    val u = g[7].trimEnd('.', ',', ';', ':', '!', '?', '\'', '"')
                    sb.append(shortUrl(u))
                    sb.setSpan(URLSpan(u), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(accent), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.append(g[7].substring(u.length))
                }
            }
            i = m.range.last + 1
        }
        sb.append(s, i, s.length)
    }
}
