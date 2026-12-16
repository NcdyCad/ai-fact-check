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

    @Test fun readLimitedStopsAtLimit() {
        val ok = ByteArray(1000) { it.toByte() }
        assertArrayEquals(ok, Net.readLimited(ok.inputStream(), 1000))
        try {
            Net.readLimited(ByteArray(1001).inputStream(), 1000)
            fail("should stop")
        } catch (e: TooLarge) { assertEquals(1000L, e.limit) }
    }
}
