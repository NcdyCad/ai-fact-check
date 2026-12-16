package tw.v2t.app

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URL

/** 網址不安全，不能把 Key 或要查證的內容送過去 */
class InsecureUrl(val url: String) : Exception("insecure url")

/** 回應超過大小上限 */
class TooLarge(val limit: Long) : Exception("response too large")

/** 網路相關的安全檢查 */
object Net {
    /**
     * 帶 Key（或要查證的內容）的請求能不能送到這個網址：
     * - https:// 都可以
     * - http:// 只有使用者打開「允許區網 http://」、而且是自己網路裡的伺服器（192.168.x.x、localhost 等）才可以
     * - 其他協定都不行
     */
    fun keyedUrlOk(url: String, allowLanHttp: Boolean): Boolean {
        val u = runCatching { URL(url) }.getOrNull() ?: return false
        if (u.host.isNullOrEmpty()) return false
        return when (u.protocol.lowercase()) {
            "https" -> true
            "http" -> allowLanHttp && isLocalHost(u.host)
            else -> false
        }
    }

    fun requireKeyedUrl(url: String, allowLanHttp: Boolean) {
        if (!keyedUrlOk(url, allowLanHttp)) throw InsecureUrl(url)
    }

    /** 網址是 http:// 而且是區網位址（設定頁用來提示要不要打開「允許區網 http://」） */
    fun isLanHttp(url: String): Boolean {
        val u = runCatching { URL(url) }.getOrNull() ?: return false
        return u.protocol.equals("http", true) && isLocalHost(u.host)
    }

    /**
     * 是不是自己網路裡的位址。只看網址本身寫的（IP 或 localhost、.local 這類名稱），
     * 不去查 DNS：一般網域名稱就算解析到區網 IP 也不算（避免被 DNS 騙）。
     */
    fun isLocalHost(host: String?): Boolean {
        val h = host?.lowercase()?.trim()?.removePrefix("[")?.removeSuffix("]") ?: return false
        if (h.isEmpty()) return false
        if (h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local") || h.endsWith(".home.arpa")) return true
        ipv4(h)?.let { (a, b) ->
            return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) ||
                (a == 169 && b == 254) || (a == 100 && b in 64..127)
        }
        if (':' in h) {
            val v6 = h.substringBefore('%')
            if (v6 == "::1") return true
            val first = v6.substringBefore(':').toIntOrNull(16) ?: return false
            return (first and 0xfe00) == 0xfc00 || (first and 0xffc0) == 0xfe80
        }
        return false
    }

    private fun ipv4(h: String): Pair<Int, Int>? {
        val p = h.split('.')
        if (p.size != 4) return null
        val n = p.map { s -> if (s.isEmpty() || s.length > 3 || !s.all { it.isDigit() }) return null else s.toInt() }
        if (n.any { it > 255 }) return null
        return n[0] to n[1]
    }

    /** 邊讀邊算大小：超過 max 位元組就丟出 TooLarge（不會先整份讀進記憶體） */
    fun readLimited(input: InputStream, max: Long): ByteArray = input.use { i ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1 shl 14)
        var total = 0L
        while (true) {
            val n = i.read(buf)
            if (n < 0) break
            total += n
            if (total > max) throw TooLarge(max)
            out.write(buf, 0, n)
        }
        out.toByteArray()
    }

    fun readTextLimited(input: InputStream, max: Long): String = String(readLimited(input, max), Charsets.UTF_8)

    /** 只讀前 max 位元組，讀到就停（內容太長時截斷，不算錯誤） */
    fun readUpTo(input: InputStream, max: Int): ByteArray = input.use { i ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1 shl 14)
        while (out.size() < max) {
            val n = i.read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        out.toByteArray()
    }

    /** AI、聽寫 API 的回應最多多大（正常的回答遠小於這個） */
    const val MAX_API_RESPONSE = 8L * 1024 * 1024
}
