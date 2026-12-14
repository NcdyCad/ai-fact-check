package tw.v2t.app

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.InputStream

/**
 * 一段一段讀 16-bit PCM 的 WAV 檔，轉成 -1～1 的浮點數（多聲道會平均成單聲道）。
 * 不一次讀進記憶體，一小時的影片也不會爆記憶體。
 */
class WavStream(file: File) : Closeable {
    private val ins: InputStream = BufferedInputStream(file.inputStream(), 1 shl 16)
    val sampleRate: Int
    val channels: Int
    /** 總樣本數（單聲道） */
    val totalSamples: Long
    private var left: Long

    init {
        fun u8() = ins.read().also { if (it < 0) throw EOFException("WAV 檔不完整") }
        fun u16() = u8() or (u8() shl 8)
        fun u32() = (u16().toLong() or (u16().toLong() shl 16))
        fun id() = String(ByteArray(4) { u8().toByte() }, Charsets.US_ASCII)
        fun skip(n: Long) { var r = n; while (r > 0) { val s = ins.skip(r); if (s <= 0) { u8(); r-- } else r -= s } }

        var pos = 12L
        if (id() != "RIFF") throw IllegalArgumentException("不是 WAV 檔")
        u32()
        if (id() != "WAVE") throw IllegalArgumentException("不是 WAV 檔")
        var sr = 0; var ch = 0; var bits = 0
        var data = -1L
        while (data < 0) {
            val cid = id(); val size = u32(); pos += 8
            when (cid) {
                "fmt " -> {
                    val fmt = u16(); ch = u16(); sr = u32().toInt(); u32(); u16(); bits = u16()
                    if (fmt != 1 && fmt != 0xFFFE) throw IllegalArgumentException("WAV 不是 PCM 格式（$fmt）")
                    skip(size - 16 + (size and 1)); pos += size + (size and 1)
                }
                "data" -> data = size
                else -> { skip(size + (size and 1)); pos += size + (size and 1) }
            }
        }
        if (bits != 16) throw IllegalArgumentException("WAV 不是 16-bit（$bits）")
        // ffmpeg 有時寫不出正確長度（0 或 0xFFFFFFFF），改用檔案大小推算
        val remain = file.length() - pos
        if (data == 0L || data > remain) data = remain
        sampleRate = sr; channels = ch
        totalSamples = data / (2L * ch)
        left = totalSamples
    }

    /** 讀最多 len 個樣本放到 buf[off] 開始的位置，回傳實際讀到的數量；讀完回傳 0 */
    fun read(buf: FloatArray, off: Int = 0, len: Int = buf.size - off): Int {
        var n = 0
        while (n < len && left > 0) {
            var sum = 0
            for (c in 0 until channels) {
                val lo = ins.read(); val hi = ins.read()
                if (lo < 0 || hi < 0) { left = 0; return n }
                sum += ((hi shl 8) or lo).toShort().toInt()
            }
            buf[off + n++] = sum / (32768f * channels)
            left--
        }
        return n
    }

    override fun close() = ins.close()
}

/** 把長音訊切成一段一段給辨識模型：每段 15～25 秒，切在最安靜的地方，避免把一句話切斷 */
object Chunker {
    /** 在 a[min..max) 之間找能量最低的 frame，回傳切點（相對 a 的開頭） */
    fun findCut(a: FloatArray, min: Int, max: Int, frame: Int): Int {
        var best = Double.MAX_VALUE
        var cut = max
        var s = min
        while (s + frame <= max) {
            var e = 0.0
            for (i in s until s + frame) e += a[i] * a[i]
            if (e < best) { best = e; cut = s + frame / 2 }
            s += frame / 2
        }
        return cut
    }

    fun rms(a: FloatArray, from: Int, to: Int): Double {
        if (to <= from) return 0.0
        var e = 0.0
        for (i in from until to) e += a[i] * a[i]
        return Math.sqrt(e / (to - from))
    }

    /** 大概有幾秒「有聲音」：每 0.1 秒算一次音量，比整段較大聲部分的 30% 還大聲才算 */
    fun activeSeconds(a: FloatArray, sr: Int): Double {
        val f = sr / 10
        val r = (0 until a.size / f).map { rms(a, it * f, it * f + f) }
        if (r.isEmpty()) return 0.0
        val loud = r.sorted()[(r.size * 0.8).toInt().coerceAtMost(r.size - 1)]
        val th = maxOf(0.008, loud * 0.3)
        return r.count { it > th } / 10.0
    }
}
