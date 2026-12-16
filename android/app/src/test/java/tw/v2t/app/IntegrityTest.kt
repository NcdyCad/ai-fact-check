package tw.v2t.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/** 下載的東西（yt-dlp 更新、本地模型）要和公布的雜湊一樣才用 */
class IntegrityTest {

    private val sums = """
        0c0a2b3f3a7cd6e5cb6a1e2ad1c7c2b4d8a1d24c5ec5a0c3bbd3d3d4a4c1b2f0  yt-dlp.exe
        64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf  yt-dlp
        5f5f0e8e1b4b0c1a7b2c2f7e8e1d9c6b5a4f3e2d1c0b9a8f7e6d5c4b3a2f1e0d  yt-dlp_linux
    """.trimIndent()

    @Test fun picksExactFileFromSums() {
        assertEquals("64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf", YtdlpUpdate.hashFor(sums))
        assertEquals("5f5f0e8e1b4b0c1a7b2c2f7e8e1d9c6b5a4f3e2d1c0b9a8f7e6d5c4b3a2f1e0d", YtdlpUpdate.hashFor(sums, "yt-dlp_linux"))
        assertNull(YtdlpUpdate.hashFor(sums, "yt-dlp_macos"))
        // 雜湊格式不對的行不算
        assertNull(YtdlpUpdate.hashFor("not-a-hash  yt-dlp"))
        // sha256sum 的二進位模式（檔名前有 *）也認得
        assertEquals("64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf",
            YtdlpUpdate.hashFor("64DC23FCD1838B1C085D20B4E60C63ADD7D8847F93348F58F28DC91DDF9A07CF *yt-dlp"))
    }

    private fun release(bin: String, sums: String = YtdlpUpdate.DL_PREFIX + "2026.12.12/SHA2-256SUMS") = """
        {"tag_name":"2026.12.12","name":"yt-dlp 2026.12.12","assets":[
          {"name":"yt-dlp","browser_download_url":"$bin"},
          {"name":"SHA2-256SUMS","browser_download_url":"$sums"}]}
    """.trimIndent()

    @Test fun releaseFromOfficialRepoOnly() {
        val r = YtdlpUpdate.parseRelease(release(YtdlpUpdate.DL_PREFIX + "2026.12.12/yt-dlp"))
        assertEquals("2026.12.12", r.tag)
        assertEquals("yt-dlp 2026.12.12", r.name)
        assertTrue(r.bin.endsWith("/yt-dlp"))
        for (bad in listOf("https://example.com/yt-dlp", "http://github.com/yt-dlp/yt-dlp/releases/download/x/yt-dlp",
                "https://github.com/someone/yt-dlp/releases/download/x/yt-dlp")) {
            try { YtdlpUpdate.parseRelease(release(bad)); fail(bad) } catch (_: Exception) { }
        }
        try { YtdlpUpdate.parseRelease(release(YtdlpUpdate.DL_PREFIX + "x/yt-dlp", "https://example.com/SHA2-256SUMS")); fail() } catch (_: Exception) { }
    }

    @Test fun sha256OfFile() {
        val f = File.createTempFile("sha", ".bin")
        try {
            f.writeText("abc")
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", SafeInput.sha256(f))
            f.writeBytes(ByteArray(200_000) { (it % 251).toByte() })   // 比緩衝區大，要分好幾次讀
            assertEquals(64, SafeInput.sha256(f).length)
        } finally { f.delete() }
    }

    @Test fun modelsArePinnedWithHashes() {
        for (m in LocalModel.entries) {
            assertTrue(m.rev.matches(Regex("[0-9a-f]{40}")))
            for (f in m.files) {
                assertTrue(m.url(f.name), m.url(f.name).startsWith("https://huggingface.co/") && "/resolve/${m.rev}/" in m.url(f.name))
                assertTrue(f.sha256.matches(Regex("[0-9a-f]{64}")))
            }
        }
    }
}
