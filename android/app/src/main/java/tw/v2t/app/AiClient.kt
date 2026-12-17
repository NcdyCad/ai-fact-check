package tw.v2t.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** 呼叫方式：Anthropic Messages、OpenAI Responses、Gemini、其他 OpenAI 相容（chat/completions） */
enum class Kind { ANTHROPIC, OPENAI, GEMINI, CHAT }

/**
 * 可以用 API 直接在 App 裡回答的 AI 服務（使用者自己的 Key）。
 * model 只是預設值，設定頁可以改或從清單挑；search = 這個服務能不能上網查。
 */
enum class Llm(val label: String, val kind: Kind, val base: String, val model: String, val keyUrl: String?,
               val search: Boolean, val vision: Boolean) {
    ANTHROPIC("Claude (Anthropic)", Kind.ANTHROPIC, "https://api.anthropic.com/v1", "claude-opus-5-5",
        "https://console.anthropic.com/settings/keys", true, true),
    OPENAI("ChatGPT (OpenAI)", Kind.OPENAI, "https://api.openai.com/v1", "gpt-5",
        "https://platform.openai.com/api-keys", true, true),
    GEMINI("Gemini (Google)", Kind.GEMINI, "https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash",
        "https://aistudio.google.com/apikey", true, true),
    // groq/compound 已在 2026/9/21 停用；改用 GPT-OSS 120B ＋ Groq 內建的 browser_search 上網查
    GROQ("Groq", Kind.CHAT, "https://api.groq.com/openai/v1", "openai/gpt-oss-120b",
        "https://console.groq.com/keys", true, false),
    PERPLEXITY("Perplexity", Kind.CHAT, "https://api.perplexity.ai", "sonar-pro",
        "https://www.perplexity.ai/account/api/keys", true, true),
    OPENROUTER("OpenRouter", Kind.CHAT, "https://openrouter.ai/api/v1", "openrouter/auto",
        "https://openrouter.ai/keys", true, true),
    XAI("Grok (xAI)", Kind.CHAT, "https://api.x.ai/v1", "grok-4", "https://console.x.ai", false, true),
    DEEPSEEK("DeepSeek", Kind.CHAT, "https://api.deepseek.com/v1", "deepseek-chat",
        "https://platform.deepseek.com/api_keys", false, false),
    CUSTOM("OpenAI-compatible", Kind.CHAT, "", "", null, false, true);

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: GEMINI

        /** 服務商已經停用的模型：設定裡存的是這些的話，自動改用預設模型 */
        val RETIRED = setOf("groq/compound", "groq/compound-mini", "qwen/qwen3-32b", "qwen/qwen3.6-27b",
            "meta-llama/llama-4-scout-17b-16e-instruct", "meta-llama/llama-4-maverick-17b-128e-instruct",
            "moonshotai/kimi-k2-instruct-0905", "moonshotai/kimi-k2-instruct")
    }
}

/** 一次 API 呼叫需要的設定（從偏好設定讀出來） */
data class LlmCfg(val llm: Llm, val key: String, val model: String, val base: String, val search: Boolean,
                  val lanHttp: Boolean = false)

/**
 * 這次回答有沒有上網查。依各家回應裡的工具執行紀錄判斷，不是看「有沒有要求搜尋」：
 * 要求了搜尋，AI 也可能沒搜、搜失敗、或搜不到東西。
 */
enum class Search {
    /** 有搜尋，也拿到搜尋結果 */
    DONE,
    /** 有搜尋，但沒有找到可用的結果 */
    EMPTY,
    /** 搜尋工具回報錯誤 */
    FAILED,
    /** 有開搜尋，但 AI 這次沒有搜尋 */
    SKIPPED,
    /** 沒有開搜尋（設定關掉、或省用量模式） */
    OFF,
    /** 這個服務或模型不能透過 API 搜尋（要求了也自動改成不搜尋） */
    UNSUPPORTED,
    /** 回應裡沒有可靠的紀錄，無法確認有沒有搜尋 */
    UNKNOWN;

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: UNKNOWN
    }
}

/** AI 的回答：正文、引用來源（標題, 網址）、實際用的模型、搜尋狀態 */
/** stale：拿到回答之後又加了／刪了圖片，回答沒有涵蓋這些變動 */
/**
 * seen：這次搜尋實際看過的網址（搜尋結果＋引用），拿來核對 AI 在回答裡寫的網址；
 * Gemini 只給轉址網址，另外放網域。null = 舊版存的回答，沒有這份資料
 */
data class Answer(val text: String, val sources: List<Pair<String, String>>, val model: String, val search: Search,
                  val stale: Boolean = false, val seen: List<String>? = null) {
    /** 有沒有網路來源可以佐證：真的搜尋到東西，而且回答有列出來源 */
    val backed get() = search == Search.DONE && sources.isNotEmpty()
}

/** API 回的錯誤，message 是給使用者看的 */
class ApiError(val code: Int, msg: String) : Exception(msg)

/** ApiError.code：AI 拒答（安全機制） */
const val REFUSED = -1

object AiClient {

    /** 目前的連線（按取消時直接斷線） */
    @Volatile private var conn: HttpURLConnection? = null
    @Volatile private var stopped = false

    fun cancel() { stopped = true; runCatching { conn?.disconnect() } }

    // ───── HTTP ─────

    private fun http(method: String, url: String, headers: Map<String, String>, body: String?, timeoutSec: Int = 300): Pair<Int, String> {
        if (stopped) throw InterruptedException()
        val c = URL(url).openConnection() as HttpURLConnection
        conn = c
        try {
            // 不自動跟著轉址：Key 只送到設定的那個網址，不會被轉到別的主機
            c.instanceFollowRedirects = false
            c.requestMethod = method
            c.connectTimeout = 30_000; c.readTimeout = timeoutSec * 1000
            c.setRequestProperty("Accept", "application/json")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            // 邊讀邊算大小，超過上限就停（丟出 TooLarge，畫面上會說明）
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.let { Net.readTextLimited(it, Net.MAX_API_RESPONSE) } ?: ""
            return code to text
        } catch (e: Exception) {
            if (stopped) throw InterruptedException()
            throw e
        } finally { conn = null; c.disconnect() }
    }

    private fun authHeaders(cfg: LlmCfg): Map<String, String> = when (cfg.llm.kind) {
        Kind.ANTHROPIC -> mapOf("x-api-key" to cfg.key, "anthropic-version" to "2023-06-01")
        Kind.GEMINI -> mapOf("x-goog-api-key" to cfg.key)
        else -> if (cfg.key.isEmpty()) emptyMap() else mapOf("Authorization" to "Bearer ${cfg.key}")
    }

    /** 從錯誤回應裡挑出人看得懂的訊息 */
    fun errorText(body: String): String {
        val j = runCatching { JSONObject(body) }.getOrNull() ?: return body.take(300)
        val e = j.opt("error")
        return when (e) {
            is JSONObject -> e.optString("message").ifEmpty { e.toString() }
            is String -> e
            else -> j.optString("message").ifEmpty { body.take(300) }
        }.take(400)
    }

    // ───── 圖片：縮小成 JPEG 再用 base64 傳 ─────

    data class Img(val mime: String, val b64: String)

    fun encodeImage(f: File, maxSide: Int = 1568): Img? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, o)
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= maxSide) s *= 2
        var bmp = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = s })!!
        val big = maxOf(bmp.width, bmp.height)
        if (big > maxSide) {
            val r = maxSide.toFloat() / big
            bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * r).toInt(), (bmp.height * r).toInt(), true)
        }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
        Img("image/jpeg", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
    }.getOrNull()

    // ───── 問問題 ─────

    /** Claude 4.6 以後的模型用新版網路搜尋工具，更舊的用基本版 */
    private fun claudeSearchTool(model: String): String =
        if (Regex("claude-(3|instant|2)|claude-(sonnet|opus|haiku)-4-[015](\\b|-)|claude-(sonnet|opus)-4$").containsMatchIn(model))
            "web_search_20250305" else "web_search_20260318"

    /** 這些模型可以開伺服器端備援（被安全分類器拒答時自動改用其他模型） */
    private val fallbackModels = setOf("claude-fable-5-2", "claude-fable-5-1", "claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5")

    /**
     * quick：小問題（例如挑關鍵說法），請模型少想一點、回短一點，比較快也比較省。
     * 不支援這些參數的模型回 400 時，自動拿掉重試。
     */
    /** system：App 自己的規則（放在各家的 system 角色）；text：要查的內容（user 訊息） */
    fun ask(cfg: LlmCfg, text: String, images: List<File>, quick: Boolean = false, system: String? = null,
            log: (String) -> Unit): Answer {
        stopped = false
        Net.requireKeyedUrl(cfg.base, cfg.lanHttp)
        val imgs = if (cfg.llm.vision || cfg.llm == Llm.CUSTOM) images.mapNotNull { encodeImage(it) } else emptyList()
        if (images.isNotEmpty() && imgs.isEmpty()) log("⚠️ ${cfg.llm.label} 不支援看圖片，只送文字")
        log("API：${cfg.llm.name} ${cfg.model}，上網查：${cfg.search}，圖片 ${imgs.size} 張，文字 ${text.length} 字，規則 ${system?.length ?: 0} 字")
        val sys = system?.takeIf { it.isNotBlank() }
        return when (cfg.llm.kind) {
            Kind.ANTHROPIC -> anthropic(cfg, sys, text, imgs, quick, log)
            Kind.OPENAI -> openai(cfg, sys, text, imgs, quick, log)
            Kind.GEMINI -> gemini(cfg, sys, text, imgs, quick, log)
            Kind.CHAT -> chat(cfg, sys, text, imgs, quick, log)
        }
    }

    private fun anthropic(cfg: LlmCfg, system: String?, text: String, imgs: List<Img>, quick0: Boolean, log: (String) -> Unit): Answer {
        var quick = quick0
        val content = JSONArray()
        for (i in imgs) content.put(JSONObject().put("type", "image").put("source",
            JSONObject().put("type", "base64").put("media_type", i.mime).put("data", i.b64)))
        content.put(JSONObject().put("type", "text").put("text", text))
        val messages = JSONArray().put(JSONObject().put("role", "user").put("content", content))
        var tool = claudeSearchTool(cfg.model)
        val out = StringBuilder()
        val src = LinkedHashMap<String, String>()
        val seen = LinkedHashSet<String>()
        val st = SearchCount()
        var turns = 0
        while (true) {
            val body = JSONObject().put("model", cfg.model).put("max_tokens", if (quick) 2048 else 16000).put("messages", messages)
            if (system != null) body.put("system", system)
            if (quick) body.put("output_config", JSONObject().put("effort", "low"))
            if (cfg.search) body.put("tools", JSONArray().put(JSONObject().put("type", tool).put("name", "web_search").put("max_uses", 6)))
            val h = HashMap(authHeaders(cfg))
            if (cfg.model in fallbackModels) {
                body.put("fallbacks", "default")
                h["anthropic-beta"] = "server-side-fallback-2026-07-01"
            }
            val (code, resp) = http("POST", "${cfg.base}/messages", h, body.toString())
            log("Claude 回應：HTTP $code，${resp.length} 字")
            if (code == 400 && quick && (resp.contains("effort") || resp.contains("output_config"))) {
                log("這個模型不支援 effort，改成一般方式"); quick = false; continue
            }
            if (code == 400 && cfg.search && tool != "web_search_20250305" && resp.contains("web_search")) {
                log("改用基本版網路搜尋工具重試"); tool = "web_search_20250305"; continue
            }
            if (code !in 200..299) throw ApiError(code, errorText(resp))
            val j = JSONObject(resp)
            val blocks = j.optJSONArray("content") ?: JSONArray()
            for (k in 0 until blocks.length()) {
                val b = blocks.getJSONObject(k)
                when (b.optString("type")) {
                    "text" -> {
                        out.append(b.optString("text"))
                        val cites = b.optJSONArray("citations")
                        if (cites != null) for (m in 0 until cites.length()) {
                            val ci = cites.getJSONObject(m)
                            val u = ci.optString("url").trim()
                            if (TextTools.isWebUrl(u)) src.putIfAbsent(u, ci.optString("title"))
                        }
                    }
                    "server_tool_use" -> if (b.optString("name") == "web_search") st.calls++
                    "web_search_tool_result" -> when (val r = b.opt("content")) {
                        is JSONArray -> {
                            st.done++; st.results += r.length()
                            for (m in 0 until r.length()) r.optJSONObject(m)?.optString("url")?.takeIf { it.isNotBlank() }?.let { seen += it }
                        }
                        is JSONObject -> { st.failed++; log("搜尋工具錯誤：${r.optString("error_code")}") }
                    }
                }
            }
            val stop = j.optString("stop_reason")
            log("stop_reason=$stop，模型 ${j.optString("model")}")
            when (stop) {
                // 搜尋太多次被暫停：把這次的內容原樣送回去讓它接著做
                "pause_turn" -> if (++turns < 4) {
                    messages.put(JSONObject().put("role", "assistant").put("content", blocks)); continue
                }
                "refusal" -> {
                    val why = j.optJSONObject("stop_details")?.optString("explanation").orEmpty()
                    if (out.isBlank()) throw ApiError(REFUSED, why)
                }
            }
            val search = if (cfg.search) st.status() else Search.OFF
            log("搜尋：$search（呼叫 ${st.calls}，完成 ${st.done}，結果 ${st.results}，失敗 ${st.failed}）")
            return Answer(out.toString().trim(), src.map { it.value to it.key }, j.optString("model", cfg.model), search,
                seen = (seen + src.keys).toList())
        }
    }

    /** 引用來源只留可以點開的網址：空白、沒有主機名稱的不算佐證（各家偶爾會回這種） */
    private fun keepWebUrls(src: LinkedHashMap<String, String>, log: (String) -> Unit) {
        val bad = src.keys.filter { !TextTools.isWebUrl(it) }
        if (bad.isEmpty()) return
        bad.forEach { src.remove(it) }
        log("拿掉 ${bad.size} 個打不開的來源網址")
    }

    /** 統計這次回應裡搜尋工具的執行紀錄 */
    class SearchCount {
        var calls = 0; var done = 0; var results = 0; var failed = 0
        /** 有開搜尋時，從紀錄判斷狀態；results < 0 代表這家不告訴我們結果數（有完成就算有結果） */
        fun status(): Search = when {
            done > 0 && results != 0 -> Search.DONE
            done > 0 -> Search.EMPTY
            failed > 0 -> Search.FAILED
            calls > 0 -> Search.UNKNOWN
            else -> Search.SKIPPED
        }
    }

    private fun openai(cfg: LlmCfg, system: String?, text: String, imgs: List<Img>, quick0: Boolean, log: (String) -> Unit): Answer {
        var quick = quick0
        val content = JSONArray().put(JSONObject().put("type", "input_text").put("text", text))
        for (i in imgs) content.put(JSONObject().put("type", "input_image").put("image_url", "data:${i.mime};base64,${i.b64}"))
        var search = cfg.search
        // 請 OpenAI 列出搜尋時看過的所有網頁（不只是引用的），用來核對回答裡的網址
        var include = true
        while (true) {
            val body = JSONObject().put("model", cfg.model)
                .put("input", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
            if (system != null) body.put("instructions", system)
            if (search) body.put("tools", JSONArray().put(JSONObject().put("type", "web_search")))
            if (search && include) body.put("include", JSONArray().put("web_search_call.action.sources"))
            if (quick) body.put("reasoning", JSONObject().put("effort", "low"))
            val (code, resp) = http("POST", "${cfg.base}/responses", authHeaders(cfg), body.toString())
            log("OpenAI 回應：HTTP $code，${resp.length} 字")
            if (code == 400 && quick && resp.contains("reasoning")) { log("這個模型不支援 reasoning，改成一般方式"); quick = false; continue }
            if (code == 400 && search && include && resp.contains("include")) { log("不支援列出搜尋來源，改成只看引用"); include = false; continue }
            if (code == 400 && search && resp.contains("web_search")) { log("這個模型不能上網查，改成不查"); search = false; continue }
            if (code !in 200..299) throw ApiError(code, errorText(resp))
            val j = JSONObject(resp)
            val out = StringBuilder()
            val src = LinkedHashMap<String, String>()
            val seen = LinkedHashSet<String>()
            val st = SearchCount()
            val items = j.optJSONArray("output") ?: JSONArray()
            for (k in 0 until items.length()) {
                val it = items.getJSONObject(k)
                when (it.optString("type")) {
                    // OpenAI 不直接給結果數：完成就算有結果，再看有沒有引用來源
                    "web_search_call" -> {
                        st.calls++
                        when (it.optString("status")) {
                            "completed" -> { st.done++; st.results = -1 }
                            "failed" -> st.failed++
                        }
                        it.optJSONObject("action")?.optJSONArray("sources")?.let { a ->
                            for (m in 0 until a.length()) a.optJSONObject(m)?.optString("url")?.takeIf { u -> u.isNotBlank() }?.let { u -> seen += u }
                        }
                    }
                    "message" -> {
                        val cs = it.optJSONArray("content") ?: continue
                        for (m in 0 until cs.length()) {
                            val c = cs.getJSONObject(m)
                            if (c.optString("type") == "refusal") out.append(c.optString("refusal"))
                            if (c.optString("type") != "output_text") continue
                            out.append(c.optString("text"))
                            val an = c.optJSONArray("annotations") ?: continue
                            for (n in 0 until an.length()) {
                                val a = an.getJSONObject(n)
                                if (a.optString("type") == "url_citation") src.putIfAbsent(a.optString("url"), a.optString("title"))
                            }
                        }
                    }
                }
            }
            val status = when {
                !search -> if (cfg.search) Search.UNSUPPORTED else Search.OFF
                else -> st.status()
            }
            keepWebUrls(src, log)
            log("搜尋：$status（呼叫 ${st.calls}，完成 ${st.done}，失敗 ${st.failed}，引用 ${src.size}，看過 ${seen.size}）")
            return Answer(out.toString().trim(), src.map { it.value to it.key }, j.optString("model", cfg.model), status,
                seen = (seen + src.keys).toList())
        }
    }

    private fun gemini(cfg: LlmCfg, system: String?, text: String, imgs: List<Img>, quick0: Boolean, log: (String) -> Unit): Answer {
        var quick = quick0
        val parts = JSONArray()
        for (i in imgs) parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", i.mime).put("data", i.b64)))
        parts.put(JSONObject().put("text", text))
        val model = cfg.model.removePrefix("models/")
        var search = cfg.search
        while (true) {
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            if (system != null) body.put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            if (search) body.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
            // Flash 系列可以把思考關掉（Pro 不行，會回 400，就改成一般方式）
            if (quick) body.put("generationConfig", JSONObject().put("thinkingConfig", JSONObject().put("thinkingBudget", 0)))
            val (code, resp) = http("POST", "${cfg.base}/models/$model:generateContent", authHeaders(cfg), body.toString())
            log("Gemini 回應：HTTP $code，${resp.length} 字")
            if (code == 400 && quick && resp.contains("thinking", true)) { log("這個模型不能關掉思考，改成一般方式"); quick = false; continue }
            if (code == 400 && search && resp.contains("google_search", true)) { log("這個模型不能上網查，改成不查"); search = false; continue }
            if (code !in 200..299) throw ApiError(code, errorText(resp))
            val j = JSONObject(resp)
            val cand = j.optJSONArray("candidates")?.optJSONObject(0)
            if (cand == null) {
                val why = j.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
                throw ApiError(REFUSED, why)
            }
            val out = StringBuilder()
            val ps = cand.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
            for (k in 0 until ps.length()) {
                val p = ps.getJSONObject(k)
                if (!p.optBoolean("thought")) out.append(p.optString("text"))
            }
            val src = LinkedHashMap<String, String>()
            val gm = cand.optJSONObject("groundingMetadata")
            val chunks = gm?.optJSONArray("groundingChunks")
            // 來源網址是 Google 的轉址，看不出真正的網頁：核對時只能比網域（標題、domain 欄位）
            val seen = LinkedHashSet<String>()
            if (chunks != null) for (k in 0 until chunks.length()) {
                val w = chunks.getJSONObject(k).optJSONObject("web") ?: continue
                src.putIfAbsent(w.optString("uri"), w.optString("title"))
                for (f in listOf("uri", "title", "domain")) w.optString(f).trim().takeIf { it.isNotEmpty() }?.let { seen += it }
            }
            // 只有標題、沒有網址的來源打不開，不算佐證（搜尋狀態照實際紀錄，畫面會提醒沒有可用來源）
            keepWebUrls(src, log)
            log("finishReason=${cand.optString("finishReason")}")
            // 有 groundingMetadata 才是真的用了 Google 搜尋；webSearchQueries 是實際搜的關鍵字
            val queries = gm?.optJSONArray("webSearchQueries")?.length() ?: 0
            val status = when {
                !search -> if (cfg.search) Search.UNSUPPORTED else Search.OFF
                gm == null -> Search.SKIPPED
                (chunks?.length() ?: 0) > 0 -> Search.DONE
                queries > 0 -> Search.EMPTY
                else -> Search.UNKNOWN
            }
            log("搜尋：$status（關鍵字 $queries，來源 ${chunks?.length() ?: 0}）")
            return Answer(out.toString().trim(), src.map { it.value to it.key }, j.optString("modelVersion", model), status,
                seen = seen.toList())
        }
    }

    /** Groq 的 GPT-OSS 才有內建的 browser_search（其他 Groq 模型不能上網） */
    private fun groqSearch(model: String) = model.startsWith("openai/gpt-oss")

    private fun chat(cfg: LlmCfg, system: String?, text: String, imgs: List<Img>, quick0: Boolean, log: (String) -> Unit): Answer {
        val content: Any = if (imgs.isEmpty()) text else JSONArray().apply {
            put(JSONObject().put("type", "text").put("text", text))
            for (i in imgs) put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:${i.mime};base64,${i.b64}")))
        }
        val groq = cfg.llm == Llm.GROQ
        var search = cfg.search && (!groq || groqSearch(cfg.model))
        var quick = quick0 && groq
        var code: Int; var resp: String
        while (true) {
            val messages = JSONArray()
            if (system != null) messages.put(JSONObject().put("role", "system").put("content", system))
            messages.put(JSONObject().put("role", "user").put("content", content))
            val body = JSONObject().put("model", cfg.model).put("messages", messages)
            if (search && cfg.llm == Llm.OPENROUTER) body.put("plugins", JSONArray().put(JSONObject().put("id", "web")))
            if (search && groq) body.put("tools", JSONArray().put(JSONObject().put("type", "browser_search"))).put("tool_choice", "required")
            if (quick) body.put("reasoning_effort", "low")
            val r = http("POST", "${cfg.base.trimEnd('/')}/chat/completions", authHeaders(cfg), body.toString())
            code = r.first; resp = r.second
            log("${cfg.llm.label} 回應：HTTP $code，${resp.length} 字")
            if (code == 400 && quick && resp.contains("reasoning")) { log("這個模型不支援 reasoning_effort，改成一般方式"); quick = false; continue }
            if (code == 400 && search && groq && (resp.contains("browser_search") || resp.contains("tool"))) {
                log("這個模型不能上網查，改成不查"); search = false; continue
            }
            break
        }
        if (code !in 200..299) throw ApiError(code, errorText(resp))
        val j = JSONObject(resp)
        val msg = j.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message") ?: throw ApiError(200, errorText(resp))
        // 有些模型（DeepSeek R1、本地模型）會把思考過程包在 <think> 裡；Groq 上網查的引用標記【2†L6-L10】也拿掉
        val out = msg.optString("content").replace(Regex("(?s)<think>.*?</think>"), "")
            .replace(Regex("【[^】]*†[^】]*】"), "").trim()
        val src = LinkedHashMap<String, String>()
        j.optJSONArray("search_results")?.let { a ->
            for (k in 0 until a.length()) a.optJSONObject(k)?.let { src.putIfAbsent(it.optString("url"), it.optString("title")) }
        }
        j.optJSONArray("citations")?.let { a -> for (k in 0 until a.length()) src.putIfAbsent(a.optString(k), "") }
        msg.optJSONArray("annotations")?.let { a ->
            for (k in 0 until a.length()) a.optJSONObject(k)?.optJSONObject("url_citation")?.let {
                src.putIfAbsent(it.optString("url"), it.optString("title"))
            }
        }
        // Groq 上網查：實際執行過的工具列在 executed_tools
        val tools = msg.optJSONArray("executed_tools")
        var ran = 0; var got = 0
        if (tools != null) for (k in 0 until tools.length()) {
            val t = tools.optJSONObject(k) ?: continue
            if (!t.optString("type").contains("search") && !t.optString("type").contains("browser")) continue
            ran++
            if (t.optString("output").isNotBlank()) got++
            t.optJSONObject("search_results")?.optJSONArray("results")?.let { a ->
                for (m in 0 until a.length()) a.optJSONObject(m)?.let { src.putIfAbsent(it.optString("url"), it.optString("title")) }
            }
        }
        keepWebUrls(src, log)
        val status = when {
            !cfg.llm.search -> Search.UNSUPPORTED
            !cfg.search -> Search.OFF
            !search -> Search.UNSUPPORTED
            groq -> when { ran == 0 -> Search.UNKNOWN; got > 0 || src.isNotEmpty() -> Search.DONE; else -> Search.EMPTY }
            // Perplexity、OpenRouter 不會說有沒有真的搜尋：有附來源才算數，沒有就是無法確認
            else -> if (src.isNotEmpty()) Search.DONE else Search.UNKNOWN
        }
        log("搜尋：$status（工具 $ran，來源 ${src.size}）")
        return Answer(out, src.map { it.value to it.key }, j.optString("model", cfg.model), status, seen = src.keys.toList())
    }

    // ───── 模型清單 ─────

    private val notChat = Regex("embed|tts|whisper|transcribe|dall-e|image|audio|realtime|moderation|davinci|babbage|" +
        "search-preview|computer-use|guard|veo|imagen|aqa|lyria", RegexOption.IGNORE_CASE)

    fun listModels(cfg: LlmCfg): List<String> {
        stopped = false
        Net.requireKeyedUrl(cfg.base, cfg.lanHttp)
        val (url, field) = when (cfg.llm.kind) {
            Kind.ANTHROPIC -> "${cfg.base}/models?limit=100" to "data"
            Kind.GEMINI -> "${cfg.base}/models?pageSize=200" to "models"
            else -> "${cfg.base.trimEnd('/')}/models" to "data"
        }
        val (code, resp) = http("GET", url, authHeaders(cfg), null, 30)
        if (code !in 200..299) throw ApiError(code, errorText(resp))
        val a = JSONObject(resp).optJSONArray(field) ?: JSONArray()
        val out = ArrayList<String>()
        for (k in 0 until a.length()) {
            val m = a.getJSONObject(k)
            if (cfg.llm.kind == Kind.GEMINI) {
                val methods = m.optJSONArray("supportedGenerationMethods")?.toString().orEmpty()
                if ("generateContent" !in methods) continue
                out.add(m.optString("name").removePrefix("models/"))
            } else out.add(m.optString("id"))
        }
        return out.filter { it.isNotEmpty() && !notChat.containsMatchIn(it) }.sorted()
    }
}
