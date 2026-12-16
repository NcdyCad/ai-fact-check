package tw.v2t.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private fun release(bin: String, sums: String = YtdlpUpdate.DL_PREFIX + "2026.12.12/SHA2-256SUMS",
                        tag: String = "2026.12.12", published: String = "2026-12-13T00:16:44Z") = """
        {"tag_name":"$tag","name":"yt-dlp $tag","published_at":"$published","assets":[
          {"name":"yt-dlp","browser_download_url":"$bin"},
          {"name":"SHA2-256SUMS","browser_download_url":"$sums"},
          {"name":"SHA2-256SUMS.sig","browser_download_url":"${YtdlpUpdate.DL_PREFIX}$tag/SHA2-256SUMS.sig"}]}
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

    // ───── 1.0.4：GPG 簽章、不降級、發布滿幾天才裝 ─────

    private fun res(name: String) = javaClass.getResourceAsStream("/ytdlp/$name")!!.use { it.readBytes() }

    @Test fun pinnedKeyIsTheOfficialOne() {
        assertEquals(YtdlpUpdate.KEY_FPR, YtdlpUpdate.key.fingerprint)
        assertEquals(4096, YtdlpUpdate.key.n.bitLength())
    }

    /** 2026.12.12 官方發布的 SHA2-256SUMS 和簽章（用 gpg --verify 確認過） */
    @Test fun realReleaseSignatureVerifies() {
        val sums = res("SHA2-256SUMS"); val sig = res("SHA2-256SUMS.sig")
        assertTrue(Pgp.verify(sums, sig, YtdlpUpdate.key))
        assertEquals(64, YtdlpUpdate.verifiedHash(sums, sig).length)
    }

    @Test fun tamperedSumsOrSignatureRejected() {
        val sums = res("SHA2-256SUMS"); val sig = res("SHA2-256SUMS.sig")
        // 改一個字（例如把 yt-dlp 的雜湊換掉）
        val bad = sums.copyOf().also { it[10] = (it[10].toInt() xor 1).toByte() }
        assertFalse(Pgp.verify(bad, sig, YtdlpUpdate.key))
        try { YtdlpUpdate.verifiedHash(bad, sig); fail() } catch (_: YtdlpUpdate.BadSignature) { }
        // 簽章本身被改
        val badSig = sig.copyOf().also { it[it.size - 5] = (it[it.size - 5].toInt() xor 1).toByte() }
        assertFalse(Pgp.verify(sums, badSig, YtdlpUpdate.key))
        // 簽章類型被改成「文字文件」（雜湊過的欄位變了，簽章就不對）
        assertFalse(Pgp.verify(sums, sig.copyOf().also { it[4] = 1 }, YtdlpUpdate.key))
        // 空的、亂的、截斷的
        assertFalse(Pgp.verify(sums, ByteArray(0), YtdlpUpdate.key))
        assertFalse(Pgp.verify(sums, ByteArray(566) { 7 }, YtdlpUpdate.key))
        assertFalse(Pgp.verify(sums, sig.copyOf(300), YtdlpUpdate.key))
    }

    @Test fun otherKeyRejected() {
        // 同樣格式、但不是 yt-dlp 的金鑰（模數改掉一點）：簽章驗不過
        val other = Pgp.RsaKey(Pgp.hex("0463FBF02E011000" + "F5".padEnd(1024, 'A') + "0011010001"))
        assertFalse(Pgp.verify(res("SHA2-256SUMS"), res("SHA2-256SUMS.sig"), other))
    }

    @Test fun versionOrder() {
        assertTrue(YtdlpUpdate.newer("2026.12.12", "2026.11.30"))
        assertTrue(YtdlpUpdate.newer("2026.12.12.1", "2026.12.12"))
        assertTrue(YtdlpUpdate.newer("2027.01.02", "2026.12.31"))
        assertFalse(YtdlpUpdate.newer("2026.12.12", "2026.12.12"))
        assertFalse(YtdlpUpdate.newer("2026.11.30", "2026.12.12"))
        assertTrue(YtdlpUpdate.newer("2026.12.12", null))
        assertFalse(YtdlpUpdate.newer("nightly", "2026.12.12"))
    }

    private val day = 24 * 3600_000L
    private val now = 1_797_000_000_000L   // 2026-12-12 左右
    private fun iso(t: Long) = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
        .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(t))
    private fun list(vararg r: Pair<String, Long>) = "[" + r.joinToString(",") { (tag, t) ->
        release(YtdlpUpdate.DL_PREFIX + "$tag/yt-dlp", YtdlpUpdate.DL_PREFIX + "$tag/SHA2-256SUMS", tag, iso(t))
    } + "]"

    @Test fun picksNewestOldEnoughRelease() {
        val json = list("2026.12.10" to now - 1 * day, "2026.12.05" to now - 6 * day, "2026.11.20" to now - 21 * day)
        // 最新版才 1 天：先裝上一版，並告訴使用者新版在等
        val p = YtdlpUpdate.pick(json, now, "2026.11.20")
        assertEquals("2026.12.05", p.release?.tag)
        assertEquals("2026.12.10", p.waiting)
        // 已經是上一版了：這次不用裝，新版在等
        val q = YtdlpUpdate.pick(json, now, "2026.12.05")
        assertNull(q.release); assertEquals("2026.12.10", q.waiting)
        // 滿 2 天後就裝最新版
        assertEquals("2026.12.10", YtdlpUpdate.pick(json, now + 2 * day, "2026.12.05").release?.tag)
    }

    @Test fun neverDowngrades() {
        val json = list("2026.12.05" to now - 6 * day, "2026.11.20" to now - 21 * day)
        // 手上已經比這些都新（例如之前裝過更新的版本）：什麼都不裝，也不算在等
        val p = YtdlpUpdate.pick(json, now, "2026.12.10")
        assertNull(p.release); assertNull(p.waiting)
        assertNull(YtdlpUpdate.pick(json, now, "2026.12.05").release)
    }

    @Test fun skipsPrereleaseDraftAndForeignUrls() {
        val good = release(YtdlpUpdate.DL_PREFIX + "2026.12.01/yt-dlp", YtdlpUpdate.DL_PREFIX + "2026.12.01/SHA2-256SUMS", "2026.12.01", iso(now - 10 * day))
        val pre = release(YtdlpUpdate.DL_PREFIX + "2026.12.08/yt-dlp", YtdlpUpdate.DL_PREFIX + "2026.12.08/SHA2-256SUMS", "2026.12.08", iso(now - 5 * day))
            .replaceFirst("{", "{\"prerelease\":true,")
        val draft = release(YtdlpUpdate.DL_PREFIX + "2026.12.09/yt-dlp", YtdlpUpdate.DL_PREFIX + "2026.12.09/SHA2-256SUMS", "2026.12.09", iso(now - 4 * day))
            .replaceFirst("{", "{\"draft\":true,")
        val foreign = release("https://example.com/yt-dlp", YtdlpUpdate.DL_PREFIX + "2026.12.07/SHA2-256SUMS", "2026.12.07", iso(now - 5 * day))
        val noDate = release(YtdlpUpdate.DL_PREFIX + "2026.12.06/yt-dlp", YtdlpUpdate.DL_PREFIX + "2026.12.06/SHA2-256SUMS", "2026.12.06", "")
        val p = YtdlpUpdate.pick("[$pre,$draft,$foreign,$noDate,$good]", now, null)
        assertEquals("2026.12.01", p.release?.tag)
        assertNull(p.waiting)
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
