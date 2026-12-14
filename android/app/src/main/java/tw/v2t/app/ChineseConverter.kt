package tw.v2t.app

import java.io.InputStream

/**
 * 簡體 → 台灣繁體轉換（離線）。字典來自開源的 OpenCC（Apache-2.0），放在 assets/opencc。
 * 做法：先用詞組字典做「最長詞優先」比對（例如「头发」→「頭髮」而不是「頭發」），
 * 對不到詞組的再逐字轉換，最後套用台灣慣用字形（例如「裏」→「裡」）。
 */
class ChineseConverter(phrases: InputStream, chars: InputStream, twVariants: InputStream) {
    private val phraseMap = HashMap<String, String>()
    private val charMap = HashMap<Char, Char>()
    private val twMap = HashMap<Char, Char>()
    /** 只存在於簡體的字（例如「这」）；像「后」繁體也會用（皇后），不算 */
    private val simplifiedOnly = HashSet<Char>()
    private val maxLen: Int

    init {
        load(phrases) { k, v -> phraseMap[k] = v }
        loadAll(chars) { k, vals ->
            if (k.length == 1) {
                charMap[k[0]] = vals.first()[0]
                if (vals.none { it == k }) simplifiedOnly.add(k[0])
            }
        }
        load(twVariants) { k, v -> if (k.length == 1 && v.isNotEmpty()) twMap[k[0]] = v[0] }
        maxLen = phraseMap.keys.maxOfOrNull { it.length } ?: 1
    }

    private fun load(s: InputStream, put: (String, String) -> Unit) = loadAll(s) { k, all -> put(k, all.first()) }

    private fun loadAll(s: InputStream, put: (String, List<String>) -> Unit) {
        s.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines) {
                if (line.isEmpty() || line[0] == '#') continue
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                // 一個字可能有多種繁體寫法（空白分隔），第一個是最常用的
                val vals = line.substring(tab + 1).trim().split(' ').filter { it.isNotEmpty() }
                if (vals.isNotEmpty()) put(line.substring(0, tab), vals)
            }
        }
    }

    /** 文字看起來是不是簡體：會被轉換的字超過一定比例才算，避免把繁體文字誤轉 */
    fun looksSimplified(text: String): Boolean {
        var han = 0
        var simp = 0
        for (c in text) {
            // 有平假名／片假名就是日文，日文漢字（例如「国」「学」）不能轉
            if (c.code in 0x3040..0x30FF) return false
            if (c.code in 0x4E00..0x9FFF) {
                han++
                if (c in simplifiedOnly) simp++
            }
        }
        return han >= 4 && simp * 100 >= han * 3
    }

    fun toTraditional(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            var matched = false
            val upper = minOf(maxLen, text.length - i)
            for (len in upper downTo 2) {
                val v = phraseMap[text.substring(i, i + len)]
                if (v != null) { sb.append(v); i += len; matched = true; break }
            }
            if (!matched) { val c = text[i]; sb.append(charMap[c] ?: c); i++ }
        }
        for (k in sb.indices) twMap[sb[k]]?.let { sb.setCharAt(k, it) }
        return sb.toString()
    }

    /** 只有偵測到是簡體時才轉換 */
    fun toTraditionalIfNeeded(text: String): String = if (looksSimplified(text)) toTraditional(text) else text
}
