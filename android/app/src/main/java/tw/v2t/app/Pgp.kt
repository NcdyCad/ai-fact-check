package tw.v2t.app

import java.math.BigInteger
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.RSAPublicKeySpec

/**
 * 驗證 OpenPGP（GPG）的分離式簽章，只做 yt-dlp 發布檔需要的那一種：
 * 第 4 版簽章、RSA、SHA-256 或 SHA-512、簽的是「二進位文件」（RFC 4880 §5.2）。
 * 用 Android 內建的 RSA 驗證，不另外加函式庫。其他格式一律當作驗證失敗。
 */
object Pgp {

    /** RSA 公鑰（第 4 版公鑰封包的內容）。fingerprint 是 GPG 顯示的 40 個十六進位字 */
    class RsaKey(body: ByteArray) {
        val n: BigInteger
        val e: BigInteger
        val fingerprint: String

        init {
            require(body.size > 10 && body[0].toInt() == 4) { "not a v4 key" }
            require(body[5].toInt() == 1) { "not an RSA key" }
            var p = 6
            val (n0, p1) = mpi(body, p); p = p1
            val (e0, p2) = mpi(body, p); p = p2
            require(p == body.size) { "trailing data" }
            n = n0; e = e0
            val md = MessageDigest.getInstance("SHA-1")
            md.update(byteArrayOf(0x99.toByte(), (body.size shr 8).toByte(), body.size.toByte()))
            md.update(body)
            fingerprint = md.digest().joinToString("") { "%02X".format(it) }
        }
    }

    /** sig 是 data 的有效簽章，而且是 key 簽的才回傳 true；格式不對、不支援、簽章不符都回傳 false */
    fun verify(data: ByteArray, sig: ByteArray, key: RsaKey): Boolean = runCatching {
        val (tag, b) = packet(sig)
        require(tag == 2) { "not a signature" }
        require(b[0].toInt() == 4) { "not a v4 signature" }
        require(b[1].toInt() == 0x00) { "not a binary document signature" }
        require(b[2].toInt() == 1) { "not RSA" }
        val alg = when (b[3].toInt()) { 8 -> "SHA256withRSA"; 10 -> "SHA512withRSA"; else -> throw IllegalArgumentException("hash") }
        val hashedEnd = 6 + be16(b, 4)
        require(hashedEnd <= b.size)
        // 簽章裡寫明了簽章者的指紋：一定要是固定的那把金鑰
        issuerFpr(b, 6, hashedEnd)?.let { require(it == key.fingerprint) { "other key" } }
        var p = hashedEnd + 2 + be16(b, hashedEnd)
        p += 2   // 雜湊值的前 16 位元（只是快速檢查，下面會完整驗證）
        val (s, end) = mpi(b, p)
        require(end == b.size) { "trailing data" }
        val len = (key.n.bitLength() + 7) / 8
        val raw = s.toByteArray().let { if (it.size > len) it.copyOfRange(it.size - len, it.size) else it }
        require(raw.size <= len)
        val sigBytes = ByteArray(len - raw.size) + raw
        val v = Signature.getInstance(alg)
        v.initVerify(KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(key.n, key.e)))
        v.update(data)
        v.update(b, 0, hashedEnd)
        v.update(byteArrayOf(4, 0xff.toByte()) + be32bytes(hashedEnd))
        v.verify(sigBytes)
    }.getOrDefault(false)

    /** 檔案裡只能有一個封包：回傳（種類, 內容） */
    private fun packet(b: ByteArray): Pair<Int, ByteArray> {
        var i = 0
        val ctb = b[i++].toInt() and 0xff
        require(ctb and 0x80 != 0)
        val tag: Int
        val len: Int
        if (ctb and 0x40 != 0) {
            tag = ctb and 0x3f
            val o = b[i++].toInt() and 0xff
            len = when {
                o < 192 -> o
                o < 224 -> { val v = ((o - 192) shl 8) + (b[i].toInt() and 0xff) + 192; i++; v }
                o == 255 -> { val v = be32(b, i); i += 4; v }
                else -> throw IllegalArgumentException("partial length")
            }
        } else {
            tag = (ctb shr 2) and 0xf
            len = when (ctb and 3) {
                0 -> b[i++].toInt() and 0xff
                1 -> { val v = be16(b, i); i += 2; v }
                2 -> { val v = be32(b, i); i += 4; v }
                else -> throw IllegalArgumentException("indeterminate length")
            }
        }
        require(len >= 0 && i + len == b.size) { "bad length" }
        return tag to b.copyOfRange(i, i + len)
    }

    /** 雜湊過的子封包裡的「簽章者指紋」（第 33 種）；沒有就回 null */
    private fun issuerFpr(b: ByteArray, from: Int, to: Int): String? {
        var p = from
        while (p < to) {
            val o = b[p++].toInt() and 0xff
            val len = when {
                o < 192 -> o
                o < 255 -> { val v = ((o - 192) shl 8) + (b[p].toInt() and 0xff) + 192; p++; v }
                else -> { val v = be32(b, p); p += 4; v }
            }
            require(len >= 1 && p + len <= to)
            val type = b[p].toInt() and 0x7f
            if (type == 33 && len == 22 && b[p + 1].toInt() == 4)
                return b.copyOfRange(p + 2, p + 22).joinToString("") { "%02X".format(it) }
            p += len
        }
        return null
    }

    /** OpenPGP 的大整數：2 位元組的位元數，接著數值本身；回傳（數值, 下一個位置） */
    private fun mpi(b: ByteArray, p: Int): Pair<BigInteger, Int> {
        val bits = be16(b, p)
        val n = (bits + 7) / 8
        require(bits > 0 && p + 2 + n <= b.size)
        return BigInteger(1, b.copyOfRange(p + 2, p + 2 + n)) to p + 2 + n
    }

    private fun be16(b: ByteArray, p: Int) = ((b[p].toInt() and 0xff) shl 8) or (b[p + 1].toInt() and 0xff)
    private fun be32(b: ByteArray, p: Int) = (be16(b, p) shl 16) or be16(b, p + 2)
    private fun be32bytes(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

    /** 十六進位字串 → 位元組（公鑰寫在程式裡用） */
    fun hex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
