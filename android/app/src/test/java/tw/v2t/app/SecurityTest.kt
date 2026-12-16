package tw.v2t.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 1.0.2 資安修補：網址檢查、讀取上限 */
class SecurityTest {

    @Test fun httpsAlwaysAllowed() {
        assertTrue(Net.keyedUrlOk("https://api.anthropic.com/v1", false))
        assertTrue(Net.keyedUrlOk("https://192.168.1.10:8443/v1", false))
    }

    @Test fun publicHttpNeverAllowed() {
        assertFalse(Net.keyedUrlOk("http://api.example.com/v1", false))
        assertFalse(Net.keyedUrlOk("http://api.example.com/v1", true))
        // 名稱看起來像區網、其實是公網網域
        assertFalse(Net.keyedUrlOk("http://192.168.1.10.example.com/v1", true))
        assertFalse(Net.keyedUrlOk("http://8.8.8.8/v1", true))
    }

    @Test fun lanHttpOnlyWhenTurnedOn() {
        for (u in listOf("http://192.168.1.10:8000/v1", "http://10.0.0.5/v1", "http://172.20.1.1/v1", "http://127.0.0.1:11434/v1",
                "http://localhost:1234/v1", "http://nas.local:8000/v1", "http://[fd00::1]:8000/v1", "http://[::1]/v1",
                "http://100.100.1.1/v1", "http://router.home.arpa/v1")) {
            assertFalse(u, Net.keyedUrlOk(u, false))
            assertTrue(u, Net.keyedUrlOk(u, true))
        }
        // 172.32.x.x 不是私有網段
        assertFalse(Net.keyedUrlOk("http://172.32.0.1/v1", true))
    }

    @Test fun otherSchemesAndJunkRejected() {
        for (u in listOf("file:///data/data/tw.v2t.app/shared_prefs/cfg.xml", "ftp://192.168.1.1/", "", "not a url", "https://")) {
            assertFalse(u, Net.keyedUrlOk(u, true))
        }
    }

    @Test fun lanHttpDetection() {
        assertTrue(Net.isLanHttp("http://192.168.1.10:8000/v1"))
        assertFalse(Net.isLanHttp("https://192.168.1.10:8000/v1"))
        assertFalse(Net.isLanHttp("http://example.com/v1"))
    }

    /** 1.0.4：App 自動抓的網址（轉址、網頁圖片）不能連到區網 */
    private fun ip(s: String) = java.net.InetAddress.getByName(s)   // 只給 IP 字面值，不會查 DNS

    @Test fun privateIpRanges() {
        for (a in listOf("10.0.0.1", "172.16.0.1", "172.31.255.255", "192.168.1.1", "127.0.0.1", "169.254.1.1",
            "100.64.0.1", "100.127.255.255", "0.0.0.0", "0.1.2.3", "198.18.0.1", "224.0.0.1", "255.255.255.255",
            "::1", "::", "fe80::1", "fc00::1", "fd12:3456::1", "::ffff:192.168.1.1", "64:ff9b::c0a8:0101"))
            assertTrue(a, Net.isPrivateIp(ip(a)))
        for (a in listOf("8.8.8.8", "1.1.1.1", "172.15.0.1", "172.32.0.1", "100.63.0.1", "100.128.0.1", "192.169.0.1",
            "2001:4860:4860::8888", "::ffff:8.8.8.8", "64:ff9b::808:808"))
            assertFalse(a, Net.isPrivateIp(ip(a)))
    }

    @Test fun privateTargetByNameAndDns() {
        val dns = mapOf("evil.example" to "192.168.0.1", "good.example" to "93.184.216.34", "rebind.example" to "127.0.0.1")
        val resolve: (String) -> Array<java.net.InetAddress> = { h ->
            arrayOf(ip(dns[h] ?: if (h.any { it.isLetter() } && ':' !in h) throw java.net.UnknownHostException(h) else h))
        }
        assertTrue(Net.privateTarget("http://192.168.1.1/admin", resolve))
        assertTrue(Net.privateTarget("http://[::1]:8080/", resolve))
        assertTrue(Net.privateTarget("http://localhost/", resolve))
        assertTrue(Net.privateTarget("http://printer.local/", resolve))
        assertTrue(Net.privateTarget("https://evil.example/a.jpg", resolve))
        assertTrue(Net.privateTarget("https://rebind.example/", resolve))
        assertFalse(Net.privateTarget("https://good.example/a.jpg", resolve))
        assertFalse(Net.privateTarget("https://8.8.8.8/", resolve))
        // 解析不到、或不是網址：交給連線自己失敗
        assertFalse(Net.privateTarget("https://nowhere.example/", resolve))
        assertFalse(Net.privateTarget("not a url", resolve))
        // 一個網域解析出好幾個位址，只要有一個在區網就不行
        assertTrue(Net.privateTarget("https://mixed.example/") { arrayOf(ip("93.184.216.34"), ip("10.0.0.5")) })
    }

    @Test fun readLimitedStopsAtLimit() {
        val ok = ByteArray(1000) { it.toByte() }
        assertArrayEquals(ok, Net.readLimited(ok.inputStream(), 1000))
        try {
            Net.readLimited(ByteArray(1001).inputStream(), 1000)
            fail("should stop")
        } catch (e: TooLarge) { assertEquals(1000L, e.limit) }
    }
}
