package tw.v2t.app

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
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
                (a == 169 && b == 254) ||
                // 100.64.0.0/10：Tailscale 這類 VPN 給裝置的位址（流量在 VPN 裡已經加密）。
                // 這段也是電信業者的共用位址，但要使用者自己輸入這種位址又打開開關才會用到
                (a == 100 && b in 64..127)
        }
        if (':' in h) {
            val v6 = h.substringBefore('%')
            if (v6 == "::1") return true
            val first = v6.substringBefore(':').toIntOrNull(16) ?: return false
            return (first and 0xfe00) == 0xfc00 || (first and 0xffc0) == 0xfe80
        }
        return false
    }

    /**
     * App 自動去抓的網址（網頁轉址的下一站、網頁裡挑出的圖片）是不是指向自己網路裡的位址：
     * 字面上的 IP、localhost／.local 這類名稱，或 DNS 解析出來的任何一個位址是私有、本機、link-local 的都算。
     * 惡意網頁可以用這種網址讓 App 去連家裡的路由器、攝影機或手機上其他 App 的本機服務，所以不跟。
     * 解析不到（沒網路、網域不存在）回 false：之後連線本來就會失敗。
     */
    fun privateTarget(url: String, resolve: (String) -> Array<InetAddress> = { InetAddress.getAllByName(it) }): Boolean {
        val u = runCatching { URL(url) }.getOrNull() ?: return false
        val h = u.host?.lowercase()?.trim()?.removePrefix("[")?.removeSuffix("]").orEmpty()
        if (h.isEmpty()) return false
        if (h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local") || h.endsWith(".home.arpa") ||
            h.endsWith(".internal")) return true
        val addrs = try { resolve(h) } catch (_: Exception) { return false }
        return addrs.any { isPrivateIp(it) }
    }

    /** 私有、本機、link-local、電信共用（CGNAT）、群播和保留的位址 */
    fun isPrivateIp(a: InetAddress): Boolean {
        if (a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return true
        val b = a.address
        if (b.size == 4) {
            val x = b[0].toInt() and 0xff
            val y = b[1].toInt() and 0xff
            return x == 0 || x == 10 || x == 127 || (x == 100 && y in 64..127) || (x == 169 && y == 254) ||
                (x == 172 && y in 16..31) || (x == 192 && y == 168) || (x == 198 && y in 18..19) || x >= 224
        }
        if (b.size != 16) return false
        // fc00::/7（IPv6 的私有位址）
        if ((b[0].toInt() and 0xfe) == 0xfc) return true
        // IPv4 包在 IPv6 裡的寫法（::ffff:a.b.c.d、::a.b.c.d、NAT64 的 64:ff9b::a.b.c.d）：看裡面的 IPv4
        val head = b.copyOfRange(0, 12)
        val mapped = ByteArray(10) + byteArrayOf(-1, -1)
        val compat = ByteArray(12)
        val nat64 = byteArrayOf(0, 0x64, -1, -101) + ByteArray(8)
        if (head.contentEquals(mapped) || head.contentEquals(compat) || head.contentEquals(nat64))
            return isPrivateIp(InetAddress.getByAddress(b.copyOfRange(12, 16)))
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
