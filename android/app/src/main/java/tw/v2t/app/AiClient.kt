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
    ANTHROPIC("Claude (Anthropic)", Kind.ANTHROPIC, "https://api.anthropic.com/v1", "claude-opus-5-6",
        "https://console.anthropic.com/settings/keys", true, true),
    OPENAI("ChatGPT (OpenAI)", Kind.OPENAI, "https://api.openai.com/v1", "gpt-6.2-sol",
        "https://platform.openai.com/api-keys", true, true),
    GEMINI("Gemini (Google)", Kind.GEMINI, "https://generativelanguage.googleapis.com/v1beta", "gemini-3.8-flash",
        "https://aistudio.google.com/apikey", true, true),
    // groq/compound 已在 2026/9/21 停用；改用 GPT-OSS 120B ＋ Groq 內建的 browser_search 上網查
    GROQ("Groq", Kind.CHAT, "https://api.groq.com/openai/v1", "openai/gpt-oss-120b",
        "https://console.groq.com/keys", true, false),
    PERPLEXITY("Perplexity", Kind.CHAT, "https://api.perplexity.ai", "sonar-pro",
        "https://www.perplexity.ai/account/api/keys", true, true),
    OPENROUTER("OpenRouter", Kind.CHAT, "https://openrouter.ai/api/v1", "openrouter/auto",
        "https://openrouter.ai/keys", true, true),
    // Grok、DeepSeek 只有 Responses API 能上網查（chat/completions 不行）
    XAI("Grok (xAI)", Kind.OPENAI, "https://api.x.ai/v1", "grok-4.7", "https://console.x.ai", true, true),
    DEEPSEEK("DeepSeek", Kind.OPENAI, "https://api.deepseek.com", "deepseek-flash",
        "https://platform.deepseek.com/api_keys", true, true),
    CUSTOM("OpenAI-compatible", Kind.CHAT, "", "", null, false, true);

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: GEMINI

        /**
         * 服務商已經停用（或 2027/1 底前停用）的模型：設定裡存的是這些的話，自動改用預設模型。
         * 依 2026-12-22 各家的停用公告。自訂服務（CUSTOM）和 OpenRouter 的模型名稱不歸我們管，不動。
         */
        private val RETIRED: Map<Llm, Regex> by lazy { mapOf(
            ANTHROPIC to Regex("claude-(instant|v?[123])([.-].*)?|claude-(opus|sonnet)-4(-[015])?(-latest|-20\\d{6})?"),
            OPENAI to Regex("gpt-3\\.5.*|gpt-4(-.*)?|gpt-4[.o].*|chatgpt-4o-latest|gpt-5(-20\\d\\d-.*|-(mini|nano|pro|codex|chat).*)?|" +
                "gpt-5\\.[123]-chat.*|gpt-5\\.1-codex.*|gpt-5\\.2-codex.*|o1(-.*)?|o3(-.*)?|o4-mini(-.*)?"),
            // 2.5-flash-lite 還在，而且是免費額度唯一能搜尋的，留著
            GEMINI to Regex("(models/)?gemini-(1\\..*|2\\.0.*|2\\.5-pro.*|2\\.5-flash(-preview.*|-0.*|-latest)?|3-pro-preview.*|pro|pro-vision)"),
            GROQ to Regex("groq/compound(-mini)?|qwen/qwen3-32b|qwen/qwen3\\.6-27b|meta-llama/llama-4-(scout|maverick)-.*|moonshotai/kimi-k2-instruct.*"),
            XAI to Regex("grok-(beta|vision-beta|[234](-.*)?)"),
            DEEPSEEK to Regex("deepseek-(chat|reasoner)")) }

        fun retired(l: Llm, model: String) = RETIRED[l]?.matches(model.trim()) == true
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
    /** 帳號的額度不含上網搜尋（Gemini 免費方案）：改成不搜尋回答 */
    NO_QUOTA,
    /** 回應裡沒有可靠的紀錄，無法確認有沒有搜尋 */
    UNKNOWN;

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: UNKNOWN
    }
}

/**
 * AI 的回答：正文、引用來源（標題, 網址）、實際用的模型、搜尋狀態。
 * stale：拿到回答之後又加了／刪了圖片，回答沒有涵蓋這些變動。
 * cut：太長被截斷，或中途被停下來，回答不完整。
 * seen：這次搜尋實際看過的網址（搜尋結果＋引用），拿來核對 AI 在回答裡寫的網址；
 * Gemini 只給轉址網址，另外放網域。null = 舊版存的回答，沒有這份資料
 */
data class Answer(val text: String, val sources: List<Pair<String, String>>, val model: String, val search: Search,
                  val stale: Boolean = false, val seen: List<String>? = null, val cut: Boolean = false) {
    /**
     * 有沒有網路來源可以佐證：真的搜尋到東西，而且回答有列出來源。
     * 有些服務不另外附引用，只寫在回答裡：寫的網址真的在搜尋結果裡也算。
     */
    val backed by lazy {
        search == Search.DONE && (sources.isNotEmpty() ||
            Sources.Checker(search, seen).let { ck -> Links.urls(text).any { ck.check(it) == Sources.Check.FOUND } })
    }
}

/** API 回的錯誤，message 是給使用者看的 */
class ApiError(val code: Int, msg: String) : Exception(msg)

/** ApiError.code：AI 拒答（安全機制） */
const val REFUSED = -1
/** ApiError.code：回應裡沒有回答（例如想太久，額度用在思考上就停了） */
const val NO_ANSWER = -2

object AiClient {

    /** 目前的連線（按取消時直接斷線） */
    @Volatile private var conn: HttpURLConnection? = null
    @Volatile private var stopped = false
    /** 流程有沒有被取消：剛好在兩次連線之間按取消時，靠這個停下來 */
    @Volatile private var isCancelled: () -> Boolean = { false }
    /** 服務忙碌時，等多久再試一次（測試時改短） */
    internal var retryMs = 2000L

    fun cancel() { stopped = true; runCatching { conn?.disconnect() } }

    // ───── HTTP ─────

    private fun http(method: String, url: String, headers: Map<String, String>, body: String?, timeoutSec: Int = 300): Pair<Int, String> {
        if (stopped || isCancelled()) throw InterruptedException()
        val c = URL(url).openConnection() as HttpURLConnection
        conn = c
        try {
            if (stopped || isCancelled()) throw InterruptedException()   // 在 conn 設好之前按的取消，斷不到這條連線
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
            if (stopped || isCancelled()) throw InterruptedException()
            throw e
        } finally { conn = null; c.disconnect() }
    }

    /** 送出請求。服務暫時忙碌（5xx）時等一下再試一次；這些錯誤不會被收費 */
    private fun post(url: String, headers: Map<String, String>, body: JSONObject, log: (String) -> Unit): Pair<Int, String> {
        val r = http("POST", url, headers, body.toString())
        if (r.first !in setOf(500, 502, 503, 504, 529)) return r
        log("HTTP ${r.first}（服務忙碌），稍後再試一次")
        val until = System.currentTimeMillis() + retryMs
        while (System.currentTimeMillis() < until) { if (stopped || isCancelled()) throw InterruptedException(); Thread.sleep(50) }
        return http("POST", url, headers, body.toString())
    }

    // ───── 回答的分段 ─────

    /**
     * AI 邊查邊寫時，搜尋前常先說一句「我先查一下…」。用搜尋動作把文字切段，
     * 前面這種短短的旁白不放進回答；其他的（真的是回答的一部分）都留著。
     */
    internal class Segments {
        private val done = ArrayList<String>()
        private val cur = StringBuilder()
        fun add(t: String) { cur.append(t) }
        fun split() { if (cur.isNotBlank()) done += cur.toString().trim(); cur.setLength(0) }
        fun text(): String {
            split()
            val last = done.lastOrNull() ?: return ""
            return (done.dropLast(1).filterNot { isNarration(it) && last.length > it.length } + last).joinToString("\n\n")
        }
    }

    /** 標題、清單、判定符號開頭的行：是回答，不是旁白 */
    private val structure = Regex("(?m)^\\s*(#|[-*+•・]\\s?|\\d+[.、)]|\\||>|✅|❌|⚠|❓|🟠|🔎|💡|💬|📚|「)")

    internal fun isNarration(t: String) = t.length <= 200 && !structure.containsMatchIn(t) && !Links.bare.containsMatchIn(t)

    private fun answer(text: String, src: Map<String, String>, model: String, search: Search, seen: Collection<String>, cut: Boolean): Answer {
        if (text.isBlank()) throw ApiError(NO_ANSWER, "")
        return Answer(text.trim(), src.map { it.value to it.key }, model, search, seen = seen.toList(), cut = cut)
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
            is JSONObject -> e.str("message").ifEmpty { e.toString() }
            is String -> e
            else -> j.str("message").ifEmpty { body.take(300) }
        }.take(400)
    }

    // ───── 圖片：縮小成 JPEG 再用 base64 傳 ─────

    /** label：這一張是第幾張圖的哪一段（有長截圖被切開時才寫） */
    data class Img(val mime: String, val b64: String, val label: String = "")

    /**
     * 縮小成 AI 看得清楚的大小。很長的截圖（整段對話、整篇文章）直接縮的話字會小到看不清楚，
     * 所以由上往下切成幾張，前後重疊一點，字不會剛好被切成兩半。
     */
    fun encodeImage(f: File, maxSlices: Int = Images.MAX_SLICES, maxSide: Int = 1568): List<Img> = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, o)
        val rot = Images.rotation(f)
        val (w, h) = if (rot % 180 == 0) o.outWidth to o.outHeight else o.outHeight to o.outWidth
        val parts = Images.slices(w, h, maxSlices)
        var s = 1
        while (maxOf(w, parts[0].last - parts[0].first) / (s * 2) >= maxSide) s *= 2
        val full = Images.upright(BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = s })!!, rot)
        parts.map { r ->
            val top = (r.first / s).coerceIn(0, full.height - 1)
            val bot = (r.last / s).coerceIn(top + 1, full.height)
            var bmp = if (parts.size == 1) full else Bitmap.createBitmap(full, 0, top, full.width, bot - top)
            val big = maxOf(bmp.width, bmp.height)
            if (big > maxSide) {
                val k = maxSide.toFloat() / big
                bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt().coerceAtLeast(1), (bmp.height * k).toInt().coerceAtLeast(1), true)
            }
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
            Img("image/jpeg", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
        }
    }.getOrDefault(emptyList())

    /** 所有圖片。有長截圖被切開時，每張前面標明是第幾張圖：提問裡寫的「第 3 張圖」才對得上 */
    private fun encodeAll(files: List<File>): List<Img> {
        val each = (24 / files.size.coerceAtLeast(1)).coerceIn(1, Images.MAX_SLICES)
        val all = files.map { encodeImage(it, each) }
        if (all.none { it.size > 1 }) return all.flatten()
        return all.flatMapIndexed { i, ps ->
            ps.mapIndexed { k, p -> p.copy(label = "Image ${i + 1}" + if (ps.size > 1) " (part ${k + 1}/${ps.size}, top to bottom)" else "") }
        }
    }

    /** 把圖片（和它的標示）依各家的格式放進內容 */
    private fun JSONArray.putImages(imgs: List<Img>, text: (String) -> JSONObject, image: (Img) -> JSONObject) {
        for (i in imgs) { if (i.label.isNotEmpty()) put(text(i.label)); put(image(i)) }
    }

    // ───── 問問題 ─────

    /** Claude 4.6 以後的模型用新版網路搜尋工具，更舊的用基本版 */
    private fun claudeSearchTool(model: String): String =
        if (Regex("claude-(3|instant|2)|claude-(sonnet|opus|haiku)-4-[015](\\b|-)|claude-(sonnet|opus)-4$").containsMatchIn(model))
            "web_search_20250305" else "web_search_20260318"

    /** 這些模型可以開伺服器端備援（被安全分類器拒答時自動改用其他模型） */
    private val fallbackModels = setOf("claude-fable-5-2", "claude-fable-5-1", "claude-fable-5", "claude-opus-5-6", "claude-opus-5-5",
        "claude-opus-5", "claude-sonnet-5-6", "claude-sonnet-5-5")

    /** 這個服務、這個模型能不能看圖片（DeepSeek 只有 flash 可以） */
    fun canSee(cfg: LlmCfg) = cfg.llm == Llm.CUSTOM || (cfg.llm.vision && !(cfg.llm == Llm.DEEPSEEK && "pro" in cfg.model))

    /**
     * quick：小問題（例如挑關鍵說法），請模型少想一點、回短一點，比較快也比較省。
     * 不支援這些參數的模型回 400 時，自動拿掉重試。
     */
    /**
     * system：App 自己的規則（放在各家的 system 角色）；text：要查的內容（user 訊息）。
     * plain：不能上網查時改用的規則和內容（不會叫 AI 去搜尋，社群回覆也比較保守）；null 就用同一份
     */
    fun ask(cfg: LlmCfg, text: String, images: List<File>, quick: Boolean = false, system: String? = null,
            plain: Prompt.Parts? = null, cancelled: () -> Boolean = { false }, log: (String) -> Unit): Answer {
        stopped = false; isCancelled = cancelled
        Net.requireKeyedUrl(cfg.base, cfg.lanHttp)
        val imgs = if (canSee(cfg)) encodeAll(images) else emptyList()
        if (images.isNotEmpty() && imgs.isEmpty()) log("⚠️ ${cfg.llm.label} ${cfg.model} 不支援看圖片，只送文字")
        log("API：${cfg.llm.name} ${cfg.model}，上網查：${cfg.search}，圖片 ${imgs.size} 張，文字 ${text.length} 字，規則 ${system?.length ?: 0} 字")
        val q = Prompt.Parts(system.orEmpty().trim(), text)
        return when (cfg.llm.kind) {
            Kind.ANTHROPIC -> anthropic(cfg, q, imgs, quick, log)
            Kind.OPENAI -> openai(cfg, q, plain ?: q, imgs, quick, log)
            Kind.GEMINI -> gemini(cfg, q, plain ?: q, imgs, quick, log)
            Kind.CHAT -> chat(cfg, q, plain ?: q, imgs, quick, log)
        }
    }

    private fun anthropic(cfg: LlmCfg, q: Prompt.Parts, imgs: List<Img>, quick0: Boolean, log: (String) -> Unit): Answer {
        var quick = quick0
        val content = JSONArray()
        content.putImages(imgs, { JSONObject().put("type", "text").put("text", it) }) { JSONObject().put("type", "image").put("source",
            JSONObject().put("type", "base64").put("media_type", it.mime).put("data", it.b64)) }
        content.put(JSONObject().put("type", "text").put("text", q.user))
        val messages = JSONArray().put(JSONObject().put("role", "user").put("content", content))
        var tool = claudeSearchTool(cfg.model)
        val out = Segments()
        val src = LinkedHashMap<String, String>()
        val seen = LinkedHashSet<String>()
        val st = SearchCount()
        var turns = 0
        while (true) {
            val body = JSONObject().put("model", cfg.model).put("max_tokens", if (quick) 2048 else 20000).put("messages", messages)
            if (q.system.isNotEmpty()) body.put("system", q.system)
            if (quick) body.put("output_config", JSONObject().put("effort", "low"))
            if (cfg.search) body.put("tools", JSONArray().put(JSONObject().put("type", tool).put("name", "web_search").put("max_uses", 6)))
            val h = HashMap(authHeaders(cfg))
            if (cfg.model in fallbackModels) {
                body.put("fallbacks", "default")
                h["anthropic-beta"] = "server-side-fallback-2026-07-01"
            }
            val (code, resp) = post("${cfg.base}/messages", h, body, log)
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
                when (b.str("type")) {
                    "text" -> {
                        out.add(b.str("text"))
                        val cites = b.optJSONArray("citations")
                        if (cites != null) for (m in 0 until cites.length()) {
                            val ci = cites.getJSONObject(m)
                            val u = ci.str("url").trim()
                            if (TextTools.isWebUrl(u)) src.putIfAbsent(u, ci.str("title"))
                        }
                    }
                    "server_tool_use" -> { out.split(); if (b.str("name") == "web_search") st.calls++ }
                    "web_search_tool_result" -> when (val r = b.opt("content")) {
                        is JSONArray -> {
                            st.done++; st.results += r.length()
                            for (m in 0 until r.length()) r.optJSONObject(m)?.str("url")?.takeIf { it.isNotBlank() }?.let { seen += it }
                        }
                        is JSONObject -> { st.failed++; log("搜尋工具錯誤：${r.str("error_code")}") }
                    }
                }
            }
            val stop = j.str("stop_reason")
            log("stop_reason=$stop，模型 ${j.str("model")}")
            when (stop) {
                // 搜尋太多次被暫停：把這次的內容原樣送回去讓它接著做
                "pause_turn" -> if (++turns < 5) {
                    messages.put(JSONObject().put("role", "assistant").put("content", blocks)); continue
                }
                "refusal" -> {
                    val why = j.optJSONObject("stop_details")?.str("explanation").orEmpty()
                    if (out.text().isBlank()) throw ApiError(REFUSED, why)
                }
            }
            val cut = stop in setOf("max_tokens", "model_context_window_exceeded", "pause_turn", "refusal")
            val search = if (cfg.search) st.status() else Search.OFF
            log("搜尋：$search（呼叫 ${st.calls}，完成 ${st.done}，結果 ${st.results}，失敗 ${st.failed}）")
            return answer(out.text(), src, j.str("model", cfg.model), search, seen + src.keys, cut)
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

    /** 這次請求要用的搜尋工具。DeepSeek 的 flash 和 pro 用不同的工具，而且不能同時宣告 */
    private fun responsesTools(cfg: LlmCfg): JSONArray = JSONArray().apply {
        val types = if (cfg.llm == Llm.DEEPSEEK && "pro" !in cfg.model) listOf("deepseek_web_search", "deepseek_read_url") else listOf("web_search")
        types.forEach { put(JSONObject().put("type", it)) }
    }

    /** OpenAI 的 Responses API；Grok 和 DeepSeek 也用同一種格式，搜尋來源放的地方不太一樣 */
    private fun openai(cfg: LlmCfg, q: Prompt.Parts, plain: Prompt.Parts, imgs: List<Img>, quick0: Boolean, log: (String) -> Unit): Answer {
        var quick = quick0
        var search = cfg.search
        // 請 OpenAI 列出搜尋時看過的所有網頁（不只是引用的），用來核對回答裡的網址。Grok、DeepSeek 本來就會列
        var include = cfg.llm == Llm.OPENAI
        while (true) {
            val p = if (search || !cfg.search) q else plain
            val content = JSONArray().put(JSONObject().put("type", "input_text").put("text", p.user))
            content.putImages(imgs, { JSONObject().put("type", "input_text").put("text", it) }) {
                JSONObject().put("type", "input_image").put("image_url", "data:${it.mime};base64,${it.b64}") }
            val body = JSONObject().put("model", cfg.model)
                .put("input", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
            if (p.system.isNotEmpty()) body.put("instructions", p.system)
            if (search) body.put("tools", responsesTools(cfg))
            if (search && include) body.put("include", JSONArray().put("web_search_call.action.sources"))
            if (quick) body.put("reasoning", JSONObject().put("effort", "low"))
            val (code, resp) = post("${cfg.base}/responses", authHeaders(cfg), body, log)
            log("${cfg.llm.label} 回應：HTTP $code，${resp.length} 字")
            if (code == 400 && quick && resp.contains("reasoning")) { log("這個模型不支援 reasoning，改成一般方式"); quick = false; continue }
            if (code == 400 && search && include && resp.contains("include")) { log("不支援列出搜尋來源，改成只看引用"); include = false; continue }
            if (code == 400 && search && resp.contains("web_search")) { log("這個模型不能上網查，改成不查"); search = false; continue }
            if (code !in 200..299) throw ApiError(code, errorText(resp))
            val j = JSONObject(resp)
            val state = j.str("status")
            val why = j.optJSONObject("incomplete_details")?.str("reason").orEmpty()
            if (state == "failed") throw ApiError(500, errorText(resp))
            val out = Segments()
            val notes = Segments()   // 模型標明是過程說明的文字，不放進回答
            val src = LinkedHashMap<String, String>()
            val seen = LinkedHashSet<String>()
            val st = SearchCount()
            fun saw(u: String?) { if (!u.isNullOrBlank()) seen += u }
            val items = j.optJSONArray("output") ?: JSONArray()
            for (k in 0 until items.length()) {
                val it = items.getJSONObject(k)
                when (it.str("type")) {
                    // 完成就算有結果；有列出來源而且是空的，才算沒有找到
                    "web_search_call" -> {
                        out.split()
                        st.calls++
                        val sources = it.optJSONObject("action")?.optJSONArray("sources")
                        when (it.str("status")) {
                            "completed" -> { st.done++; if (sources == null || sources.length() > 0) st.results = -1 }
                            "failed" -> st.failed++
                        }
                        if (sources != null) for (m in 0 until sources.length()) saw(sources.optJSONObject(m)?.str("url"))
                        saw(it.optJSONObject("page")?.str("url"))   // DeepSeek 打開的網頁
                    }
                    "message" -> {
                        val cs = it.optJSONArray("content") ?: continue
                        val to = if (it.str("phase") == "commentary") notes else out
                        for (m in 0 until cs.length()) {
                            val c = cs.getJSONObject(m)
                            if (c.str("type") == "refusal") to.add(c.str("refusal"))
                            if (c.str("type") != "output_text") continue
                            to.add(c.str("text"))
                            val an = c.optJSONArray("annotations") ?: continue
                            for (n in 0 until an.length()) {
                                val a = an.getJSONObject(n)
                                if (a.str("type") == "url_citation") src.putIfAbsent(a.str("url"), a.str("title").takeUnless { t -> Sources.numTitle(t) }.orEmpty())
                            }
                        }
                    }
                }
            }
            // Grok 把看過的網頁放在最外層
            j.optJSONArray("citations")?.let { a -> for (n in 0 until a.length()) saw(a.opt(n) as? String ?: a.optJSONObject(n)?.str("url")) }
            if (st.calls == 0 && search && seen.isNotEmpty()) { st.calls++; st.done++; st.results = -1 }
            val status = when {
                !search -> if (cfg.search) Search.UNSUPPORTED else Search.OFF
                else -> st.status()
            }
            keepWebUrls(src, log)
            log("搜尋：$status（呼叫 ${st.calls}，完成 ${st.done}，失敗 ${st.failed}，引用 ${src.size}，看過 ${seen.size}），狀態 $state $why")
            val text = out.text().ifBlank { notes.text() }
            if (text.isBlank() && why == "content_filter") throw ApiError(REFUSED, "")
            return answer(text, src, j.str("model", cfg.model), status, seen + src.keys, state == "incomplete")
        }
    }

    /** 免費額度唯一還能用 Google 搜尋的模型（而且只有以前用過 2.5 系列的帳號可以） */
    private const val GEMINI_FREE_SEARCH = "gemini-2.5-flash-lite"

    /** 這個錯誤是不是因為帳號的額度不含上網搜尋（Gemini 3 以後的模型，免費方案不能搜尋） */
    private fun searchDenied(e: ApiError) = e.code == 429 || (e.code in setOf(400, 403) &&
        Regex("search|ground|billing|free tier|paid|quota", RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty()))

    /**
     * Gemini。免費方案不能搜尋時不要整個失敗：先換成免費也能搜尋的小模型；
     * 再不行就不搜尋（畫面會說明原因），總比什麼都沒有好。
     */
    private fun gemini(cfg: LlmCfg, q: Prompt.Parts, plain: Prompt.Parts, imgs: List<Img>, quick: Boolean, log: (String) -> Unit): Answer {
        val model = cfg.model.removePrefix("models/")
        if (!cfg.search) return geminiCall(cfg, model, q, imgs, quick, Search.OFF, log)
        val first = try { return geminiCall(cfg, model, q, imgs, quick, null, log) } catch (e: ApiError) { e }
        if (!searchDenied(first)) throw first
        // 模型本身不支援搜尋（不是額度的問題）：照使用者選的模型，不搜尋
        val cannot = first.code == 400 && Regex("not (supported|enabled)|unsupported", RegexOption.IGNORE_CASE).containsMatchIn(first.message.orEmpty())
        if (!cannot && model != GEMINI_FREE_SEARCH) {
            log("搜尋被拒絕（HTTP ${first.code}），改用 $GEMINI_FREE_SEARCH 搜尋")
            try { return geminiCall(cfg, GEMINI_FREE_SEARCH, q, imgs, quick, null, log) } catch (e: ApiError) { log("還是不行：HTTP ${e.code}") }
        }
        log("改成不上網查")
        return try { geminiCall(cfg, model, plain, imgs, quick, if (cannot) Search.UNSUPPORTED else Search.NO_QUOTA, log) }
            catch (e: ApiError) { throw if (e.code == REFUSED || e.code == NO_ANSWER) e else first }
    }

    /** noSearch：null = 要搜尋；不搜尋時是要回報的狀態 */
    private fun geminiCall(cfg: LlmCfg, model: String, q: Prompt.Parts, imgs: List<Img>, quick0: Boolean, noSearch: Search?, log: (String) -> Unit): Answer {
        var quick = quick0
        val parts = JSONArray()
        parts.putImages(imgs, { JSONObject().put("text", it) }) {
            JSONObject().put("inline_data", JSONObject().put("mime_type", it.mime).put("data", it.b64)) }
        parts.put(JSONObject().put("text", q.user))
        while (true) {
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            if (q.system.isNotEmpty()) body.put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", q.system))))
            if (noSearch == null) body.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
            // 2.5 系列用思考的字數，3 以後改成高低；不支援的模型回 400，就改成一般方式
            if (quick) body.put("generationConfig", JSONObject().put("thinkingConfig",
                if (model.startsWith("gemini-2")) JSONObject().put("thinkingBudget", 0) else JSONObject().put("thinkingLevel", "low")))
            val (code, resp) = post("${cfg.base}/models/$model:generateContent", authHeaders(cfg), body, log)
            log("Gemini 回應：$model HTTP $code，${resp.length} 字")
            if (code == 400 && quick && resp.contains("thinking", true)) { log("這個模型不能調整思考，改成一般方式"); quick = false; continue }
            if (code !in 200..299) throw ApiError(code, errorText(resp))
            val j = JSONObject(resp)
            val cand = j.optJSONArray("candidates")?.optJSONObject(0)
                ?: throw ApiError(REFUSED, j.optJSONObject("promptFeedback")?.str("blockReason").orEmpty())
            val out = StringBuilder()
            val ps = cand.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
            for (k in 0 until ps.length()) {
                val p = ps.getJSONObject(k)
                if (!p.optBoolean("thought")) out.append(p.str("text"))
            }
            val src = LinkedHashMap<String, String>()
            val gm = cand.optJSONObject("groundingMetadata")
            val chunks = gm?.optJSONArray("groundingChunks")
            // 來源網址是 Google 的轉址，看不出真正的網頁：核對時只能比網域（標題、domain 欄位）
            val seen = LinkedHashSet<String>()
            if (chunks != null) for (k in 0 until chunks.length()) {
                val w = chunks.getJSONObject(k).optJSONObject("web") ?: continue
                src.putIfAbsent(w.str("uri"), w.str("title"))
                for (f in listOf("uri", "title", "domain")) w.str(f).trim().takeIf { it.isNotEmpty() }?.let { seen += it }
            }
            // 只有標題、沒有網址的來源打不開，不算佐證（搜尋狀態照實際紀錄，畫面會提醒沒有可用來源）
            keepWebUrls(src, log)
            val finish = cand.str("finishReason")
            // 有 groundingMetadata 才是真的用了 Google 搜尋；webSearchQueries 是實際搜的關鍵字
            val queries = gm?.optJSONArray("webSearchQueries")?.length() ?: 0
            val status = when {
                noSearch != null -> noSearch
                gm == null -> Search.SKIPPED
                (chunks?.length() ?: 0) > 0 -> Search.DONE
                queries > 0 -> Search.EMPTY
                else -> Search.UNKNOWN
            }
            log("finishReason=$finish，搜尋：$status（關鍵字 $queries，來源 ${chunks?.length() ?: 0}）")
            if (out.isBlank() && finish in setOf("SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII", "RECITATION")) throw ApiError(REFUSED, finish)
            return answer(out.toString(), src, j.str("modelVersion", model), status, seen, finish !in setOf("STOP", ""))
        }
    }

    /** Groq 的 GPT-OSS 才有內建的 browser_search（其他 Groq 模型不能上網） */
    private fun groqSearch(model: String) = model.startsWith("openai/gpt-oss")

    private fun chat(cfg: LlmCfg, q: Prompt.Parts, plain: Prompt.Parts, imgs: List<Img>, quick0: Boolean, log: (String) -> Unit): Answer {
        fun content(text: String): Any = if (imgs.isEmpty()) text else JSONArray().apply {
            put(JSONObject().put("type", "text").put("text", text))
            putImages(imgs, { JSONObject().put("type", "text").put("text", it) }) {
                JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:${it.mime};base64,${it.b64}")) }
        }
        val groq = cfg.llm == Llm.GROQ
        var search = cfg.search && (!groq || groqSearch(cfg.model))
        var quick = quick0 && groq
        var code: Int; var resp: String
        while (true) {
            val messages = JSONArray()
            val p = if (search || !cfg.search) q else plain   // 本來要查、結果不能查：換成不查的規則
            if (p.system.isNotEmpty()) messages.put(JSONObject().put("role", "system").put("content", p.system))
            messages.put(JSONObject().put("role", "user").put("content", content(p.user)))
            val body = JSONObject().put("model", cfg.model).put("messages", messages)
            if (search && cfg.llm == Llm.OPENROUTER) body.put("plugins", JSONArray().put(JSONObject().put("id", "web")))
            if (search && groq) body.put("tools", JSONArray().put(JSONObject().put("type", "browser_search"))).put("tool_choice", "required")
            if (quick) body.put("reasoning_effort", "low")
            val r = post("${cfg.base.trimEnd('/')}/chat/completions", authHeaders(cfg), body, log)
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
        val choice = j.optJSONArray("choices")?.optJSONObject(0)
        val msg = choice?.optJSONObject("message") ?: throw ApiError(200, errorText(resp))
        // 有些模型（DeepSeek R1、本地模型）會把思考過程包在 <think> 裡；Groq 上網查的引用標記【2†L6-L10】也拿掉
        var out = msg.str("content").replace(Regex("(?s)<think>.*?</think>"), "")
            .replace(Regex("【[^】]*†[^】]*】"), "").trim()
        val src = LinkedHashMap<String, String>()
        j.optJSONArray("search_results")?.let { a ->
            for (k in 0 until a.length()) a.optJSONObject(k)?.let { src.putIfAbsent(it.str("url"), it.str("title")) }
        }
        val cites = j.optJSONArray("citations")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        cites.forEach { src.putIfAbsent(it, "") }
        // Perplexity 只在文字裡寫 [1][2]，網址另外放：換成點得開的連結
        if (cfg.llm == Llm.PERPLEXITY) out = linkCites(out, cites.ifEmpty { src.keys.toList() })
        msg.optJSONArray("annotations")?.let { a ->
            for (k in 0 until a.length()) a.optJSONObject(k)?.optJSONObject("url_citation")?.let {
                src.putIfAbsent(it.str("url"), it.str("title"))
            }
        }
        // Groq 上網查：實際執行過的工具列在 executed_tools
        val tools = msg.optJSONArray("executed_tools")
        var ran = 0; var got = 0
        if (tools != null) for (k in 0 until tools.length()) {
            val t = tools.optJSONObject(k) ?: continue
            if (!t.str("type").contains("search") && !t.str("type").contains("browser")) continue
            ran++
            if (t.str("output").isNotBlank()) got++
            t.optJSONObject("search_results")?.optJSONArray("results")?.let { a ->
                for (m in 0 until a.length()) a.optJSONObject(m)?.let { src.putIfAbsent(it.str("url"), it.str("title")) }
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
        return answer(out, src, j.str("model", cfg.model), status, src.keys, choice.str("finish_reason") == "length")
    }

    /** 文字裡的 [1] → [[1]](第 1 個來源的網址)。已經是連結的、超出範圍的不動 */
    internal fun linkCites(t: String, urls: List<String>) = Regex("(?<!\\[)\\[(\\d{1,2})](?![(\\]])").replace(t) { m ->
        urls.getOrNull(m.groupValues[1].toInt() - 1)?.takeIf { TextTools.isWebUrl(it) }?.let { "[[${m.groupValues[1]}]]($it)" } ?: m.value
    }

    // ───── 模型清單 ─────

    private val notChat = Regex("embed|tts|whisper|transcribe|dall-e|image|audio|realtime|moderation|davinci|babbage|" +
        "search-preview|deep-research|computer-use|guard|safeguard|veo|imagen|imagine|sora|banana|robotics|live|aqa|lyria|ocr|rerank", RegexOption.IGNORE_CASE)

    fun listModels(cfg: LlmCfg): List<String> {
        stopped = false
        Net.requireKeyedUrl(cfg.base, cfg.lanHttp)
        val (url, field) = when (cfg.llm.kind) {
            Kind.ANTHROPIC -> "${cfg.base}/models?limit=100" to "data"
            Kind.GEMINI -> "${cfg.base}/models?pageSize=200" to "models"
            else -> "${cfg.base.trimEnd('/')}/models" to "data"   // DeepSeek、Grok 也是這個格式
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
                out.add(m.str("name").removePrefix("models/"))
            } else out.add(m.str("id"))
        }
        return out.filter { it.isNotEmpty() && !notChat.containsMatchIn(it) && !Llm.retired(cfg.llm, it) }.sorted()
    }
}
