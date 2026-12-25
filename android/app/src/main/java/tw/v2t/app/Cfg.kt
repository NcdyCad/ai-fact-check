package tw.v2t.app

import android.content.Context
import android.content.SharedPreferences

/** 雲端聽寫服務（都是 OpenAI 相容的 /audio/transcriptions） */
enum class AsrProvider(val label: String, val base: String, val model: String, val keyPref: String, val keyUrl: String?) {
    GROQ("Groq", "https://api.groq.com/openai/v1", "whisper-large-v3", "key", "https://console.groq.com/keys"),
    // whisper-1 和 gpt-4o 系列聽寫模型 2027/2/26 停用，官方建議改用 gpt-transcribe（只回全文，沒有分段時間）
    OPENAI("OpenAI", "https://api.openai.com/v1", "gpt-transcribe", "asrKey.OPENAI", "https://platform.openai.com/api-keys"),
    // 自己架的伺服器（faster-whisper 之類）大多接受 whisper-1 這個名字，不受 OpenAI 停用影響
    CUSTOM("OpenAI-compatible", "", "whisper-1", "asrKey.CUSTOM", null);

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: GROQ

        /** OpenAI 已停用（或即將停用）的聽寫模型：設定裡存的是這些的話，自動改用預設模型 */
        fun retired(p: AsrProvider, model: String) =
            p == OPENAI && (model == "whisper-1" || (model.startsWith("gpt-4o") && "transcribe" in model))
    }
}

data class AsrCfg(val p: AsrProvider, val base: String, val key: String, val model: String, val lanHttp: Boolean = false) {
    /** 可以用了沒（自訂服務可以不要 Key，例如自己架的伺服器） */
    val ready get() = if (p == AsrProvider.CUSTOM) base.isNotEmpty() else key.isNotEmpty()
}

/** 從偏好設定讀出各種 API 設定（主畫面和設定頁共用）。Key 加密存在 Keys，不在 cfg 裡 */
object Cfg {
    fun asr(c: Context): AsrCfg = asr(Core.prefs(c)) { Keys.get(c, it) }

    /** key：用設定名稱讀 Key（測試時可以給假的） */
    fun asr(sp: SharedPreferences, key: (String) -> String): AsrCfg {
        val p = AsrProvider.of(sp.getString("asrProvider", null))
        val base = if (p == AsrProvider.CUSTOM) sp.getString("asrUrl", "").orEmpty().trim().trimEnd('/') else p.base
        val model = sp.getString("asrModel.${p.name}", "").orEmpty().trim().ifEmpty { p.model }
            .let { if (AsrProvider.retired(p, it)) p.model else it }
        return AsrCfg(p, base, key(p.keyPref).trim(), model, lanHttp(sp))
    }

    fun llmKeyPref(l: Llm) = if (l == Llm.GROQ) "key" else "llmKey.${l.name}"

    fun llm(c: Context): LlmCfg = llm(Core.prefs(c)) { Keys.get(c, it) }

    fun llm(sp: SharedPreferences, key: (String) -> String): LlmCfg {
        val l = Llm.of(sp.getString("llm", null))
        val base = if (l == Llm.CUSTOM) sp.getString("llmUrl", "").orEmpty().trim().trimEnd('/') else l.base
        val model = sp.getString("llmModel.${l.name}", "").orEmpty().trim().ifEmpty { l.model }
            .let { if (Llm.retired(l, it)) l.model else it }
        return LlmCfg(l, key(llmKeyPref(l)).trim(), model, base,
            sp.getBoolean("llmSearch", true) && l.search, lanHttp(sp))
    }

    /** 自訂服務「允許區網 http://」（預設關；只對 192.168.x.x 這類自己網路裡的位址有效） */
    fun lanHttp(sp: SharedPreferences) = sp.getBoolean("lanHttp", false)

    fun llmReady(c: LlmCfg) = if (c.llm == Llm.CUSTOM) c.base.isNotEmpty() && c.model.isNotEmpty() else c.key.isNotEmpty()

    /** 聽寫方式：auto／cloud／local（舊版的 groq 當成 cloud） */
    fun engine(sp: SharedPreferences) = when (val e = sp.getString("engine", "auto")) { "groq" -> "cloud"; null -> "auto"; else -> e }

    fun useApi(sp: SharedPreferences) = sp.getString("answer", "app") == "api"

    /** API 錯誤 → 給人看的說明（主畫面和設定頁的「測試連線」共用） */
    fun apiMessage(ctx: Context, e: Throwable, c: LlmCfg): String {
        if (e is InsecureUrl) return ctx.getString(R.string.insecure_url)
        if (e is TooLarge) return ctx.getString(R.string.response_too_large)
        val m = e.message.orEmpty()
        // 連不上、連到一半斷掉（訊息都是英文的技術用語）
        if (e !is ApiError) return if (e is java.io.IOException || Regex("resolve host|unreachable|timed out|timeout|Connection", RegexOption.IGNORE_CASE).containsMatchIn(m))
            ctx.getString(R.string.err_network) else m
        val tooBig = e.code == 413 || Regex("too large|tokens per minute|context length|context_length|maximum context", RegexOption.IGNORE_CASE).containsMatchIn(m)
        return when {
            e.code == NO_ANSWER -> ctx.getString(R.string.api_no_answer)
            e.code == REFUSED -> ctx.getString(R.string.api_refused) + if (m.isNotEmpty()) "\n\n$m" else ""
            e.code == 401 || e.code == 403 || (e.code == 400 && m.contains("API key", true)) -> ctx.getString(R.string.api_bad_key, c.llm.label) + "\n\n" + m
            tooBig -> ctx.getString(R.string.api_too_long, c.llm.label.substringBefore(" (")) + "\n\n" + m
            e.code == 404 || m.contains("model", true) && m.contains("not", true) && e.code == 400 -> ctx.getString(R.string.api_no_model, c.model) + "\n\n" + m
            e.code == 429 || e.code == 402 -> ctx.getString(R.string.api_quota) + "\n\n" + m
            e.code == 529 || e.code in 500..504 -> ctx.getString(R.string.api_busy) + "\n\n" + m
            else -> ctx.getString(R.string.api_error, e.code) + "\n\n" + m
        }
    }
}
