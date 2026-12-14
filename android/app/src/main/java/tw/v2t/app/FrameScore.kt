package tw.v2t.app

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * 從影片挑出「可能有圖表、數據、字卡、新聞截圖」的畫面：全部在手機上算，不用問 AI。
 * 這裡只放純計算（像素陣列進、分數出），方便寫單元測試；讀影片在 [FrameGrab]。
 *
 * 用真實影片調過（電視新聞、資料視覺化影片），兩種畫面要分開看：
 * 1. 資訊框：新聞常把數字放在畫面一角的小框裡，背後的實拍畫面一直在換。整張圖算顏色會被實拍蓋過，
 *    所以把畫面切成 8×6 格，找「像文字」的格子：銳利的邊夠多，而且大多是銳利的邊
 *    （字是在平的底色上的清楚筆畫；貨架、人群、草地的紋理到處都是不太銳利的邊）。
 *    跑馬燈、台標、QR code 整部影片都在，同一格在四成以上的畫面都很密的就當成固定外框，不算。
 * 2. 整張圖表、字卡：顏色少、邊緣清楚（暗場、純色轉場、人臉不算）。
 * 另外：同一個資訊框配不同背景會出現好幾次，只挑一次；片尾 [OUTRO] 秒多是頻道宣傳，打折扣。
 */
object FrameScore {
    /** 一段有時間的逐字稿：開始秒數、文字（字幕的一句、雲端聽寫的一段、本地辨識的一塊） */
    data class Cue(val t: Double, val text: String)

    /**
     * 一張縮圖的分析結果。graphic：整張像圖表、字卡的程度；dense：筆畫很密的格子（位元遮罩）；
     * sig：每一格切 4×4 的平均亮度（判斷兩張的資訊框是不是同一個）。
     */
    class Look(val hash: Long, val graphic: Double, val colors: Int, val edges: Double, val skin: Double,
               val dense: Long, val sig: ByteArray)

    /** 一個取樣點：秒數＋縮圖分析 */
    data class Sample(val t: Double, val look: Look)

    /** 畫面沒換的一段：開始、結束秒數，分數最高的那張（代表）；text：文字辨識讀到的字（有開才有） */
    /** figs：畫面上的數據（見 [figures]），比對兩張是不是同一份數據用 */
    class Scene(val start: Double, val end: Double, val best: Double, val look: Look, val score: Double, val text: String = "",
                val figs: Set<String> = emptySet()) {
        fun with(score: Double, text: String, figs: Set<String> = emptySet()) = Scene(start, end, best, look, score, text, figs)
    }

    /** 挑中的畫面：秒數、場景範圍、分數、那幾秒的旁白、畫面上的字 */
    data class Pick(val t: Double, val start: Double, val end: Double, val score: Double, val said: String, val text: String = "")

    /** 文字辨識讀到的一行字；位置是占整張畫面的比例（0～1）；conf：辨識信心（0～1） */
    data class Line(val text: String, val top: Double, val bottom: Double, val left: Double, val right: Double, val conf: Double = 1.0)

    const val GX = 8
    const val GY = 6
    private const val NB = GX * GY

    /** 取樣間隔：大約取 300 張，最密 1 秒、最疏 10 秒 */
    fun step(dur: Double): Double = (dur / 300).coerceIn(1.0, 10.0)

    /** 要取樣的秒數：每 [step] 秒一張，取在每一段的中間 */
    fun times(dur: Double): List<Double> {
        val st = step(dur)
        val n = ceil(dur / st).toInt().coerceAtLeast(1)
        return (0 until n).map { i -> min((i + 0.5) * st, dur - 0.1).coerceAtLeast(0.0) }
    }

    /** 同一個場景的門檻：dHash 差幾個位元以內算同一個畫面（64 位元） */
    const val SAME_SCENE = 12
    /** 同一個場景裡，小方塊亮度變了這麼多就切開（見 [scenes]） */
    const val SPLIT = 0.25
    /** 差這麼少就是同一張畫面（又出現一次） */
    const val SAME_PICTURE = 6
    /** 挑中的畫面彼此至少要差這麼多，避免同一張圖表挑兩次（例如影片前後各出現一次） */
    const val DISTINCT = 14
    /** 分數低於這個就不挑（寧可少挑，不要塞一堆人臉給 AI） */
    const val MIN_SCORE = 0.35
    /**
     * 一格裡相鄰像素亮度差很大（>48）的比例超過這個，而且至少占有點差（>12）的一半，算「像文字」。
     * 用 6 支真實影片標記調的：只看比例的話，貨架、人群、草地的紋理和大字卡分不開。
     */
    const val DENSE = 0.08
    private const val SHARP = 0.5
    /** 幾格筆畫很密就算滿分（一個資訊框大約占 6 格） */
    private const val FULL_TEXT = 6.0

    fun look(px: IntArray, w: Int, h: Int): Look {
        val luma = IntArray(w * h)
        for (i in luma.indices) {
            val c = px[i]
            luma[i] = (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
        }
        // 每一格：筆畫密度、4×4 亮度摘要
        var dense = 0L
        val sig = ByteArray(NB * 16)
        for (by in 0 until GY) for (bx in 0 until GX) {
            val x0 = bx * w / GX; val x1 = (bx + 1) * w / GX
            val y0 = by * h / GY; val y1 = (by + 1) * h / GY
            var hit = 0; var weak = 0; var pairs = 0
            for (y in y0 until y1) for (x in x0 until x1 - 1) {
                pairs++
                val d = abs(luma[y * w + x] - luma[y * w + x + 1])
                if (d > 12) weak++
                if (d > 48) hit++
            }
            val b = by * GX + bx
            if (pairs > 0 && hit.toDouble() / pairs >= DENSE && hit >= SHARP * weak) dense = dense or (1L shl b)
            for (sy in 0 until 4) for (sx in 0 until 4) {
                val ax = x0 + (x1 - x0) * sx / 4; val bx2 = max(ax + 1, x0 + (x1 - x0) * (sx + 1) / 4)
                val ay = y0 + (y1 - y0) * sy / 4; val by2 = max(ay + 1, y0 + (y1 - y0) * (sy + 1) / 4)
                var s = 0L; var n = 0
                for (y in ay until min(by2, h)) for (x in ax until min(bx2, w)) { s += luma[y * w + x]; n++ }
                sig[b * 16 + sy * 4 + sx] = (if (n == 0) 0 else (s / n).toInt()).toByte()
            }
        }
        // 整張的特徵在一半大小上算（門檻是用 160 寬的縮圖調的）
        val hw = max(1, w / 2); val hh = max(1, h / 2)
        val half = IntArray(hw * hh)
        for (y in 0 until hh) for (x in 0 until hw) {
            var r = 0; var g = 0; var b = 0; var n = 0
            for (dy in 0..1) for (dx in 0..1) {
                val xx = min(w - 1, x * 2 + dx); val yy = min(h - 1, y * 2 + dy)
                val c = px[yy * w + xx]
                r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF; n++
            }
            half[y * hw + x] = (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
        }
        val (colors, edges, skin) = whole(half, hw, hh)
        return Look(dHash(luma, w, h), graphic(colors, edges, skin), colors, edges, skin, dense, sig)
    }

    /** 整張：最多的幾種顏色占八成要幾種、邊緣比例、膚色比例 */
    private fun whole(px: IntArray, w: Int, h: Int): Triple<Int, Double, Double> {
        val n = w * h
        val bins = IntArray(4096)
        var skin = 0
        val luma = IntArray(n)
        for (i in 0 until n) {
            val c = px[i]
            val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            bins[(r shr 4 shl 8) or (g shr 4 shl 4) or (b shr 4)]++
            luma[i] = (r * 299 + g * 587 + b * 114) / 1000
            // 膚色（YCbCr 常見範圍）：人臉、手多的畫面通常不是圖表
            val cb = 128 + (-168736 * r - 331264 * g + 500000 * b) / 1000000
            val cr = 128 + (500000 * r - 418688 * g - 81312 * b) / 1000000
            if (cb in 77..127 && cr in 133..173 && luma[i] > 40) skin++
        }
        bins.sortDescending()
        var acc = 0; var colors = 0
        val need = n * 0.8
        while (acc < need && colors < bins.size) { acc += bins[colors]; colors++ }
        var e = 0; var pairs = 0
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (x + 1 < w) { pairs++; if (abs(luma[i] - luma[i + 1]) > 40) e++ }
            if (y + 1 < h) { pairs++; if (abs(luma[i] - luma[i + w]) > 40) e++ }
        }
        return Triple(colors, if (pairs == 0) 0.0 else e.toDouble() / pairs, skin.toDouble() / n)
    }

    /**
     * 整張像圖表、字卡的程度 0～1：顏色少 × 邊緣夠多（實測圖表 0.05 以上；暗場、片尾卡 0.025 以下）× 膚色少。
     */
    fun graphic(colors: Int, edges: Double, skin: Double): Double {
        val few = ((45.0 - colors) / 35.0).coerceIn(0.0, 1.0)
        val lines = ((edges - 0.015) / 0.035).coerceIn(0.0, 1.0)
        val face = 1.0 - (skin * 2).coerceIn(0.0, 1.0) * 0.5
        return few * lines * face
    }

    /** dHash：縮成 9×8 灰階，每一列比較左右兩格誰比較亮，得到 64 位元 */
    fun dHash(luma: IntArray, w: Int, h: Int): Long {
        val g = DoubleArray(9 * 8)
        for (gy in 0 until 8) for (gx in 0 until 9) {
            val x0 = gx * w / 9; val x1 = max(x0 + 1, (gx + 1) * w / 9)
            val y0 = gy * h / 8; val y1 = max(y0 + 1, (gy + 1) * h / 8)
            var s = 0L; var c = 0
            for (y in y0 until min(y1, h)) for (x in x0 until min(x1, w)) { s += luma[y * w + x]; c++ }
            g[gy * 9 + gx] = if (c == 0) 0.0 else s.toDouble() / c
        }
        var hash = 0L
        for (gy in 0 until 8) for (gx in 0 until 8)
            if (g[gy * 9 + gx] < g[gy * 9 + gx + 1]) hash = hash or (1L shl (gy * 8 + gx))
        return hash
    }

    fun dist(a: Long, b: Long) = java.lang.Long.bitCount(a xor b)

    /**
     * 整部影片都在的外框（跑馬燈、台標、QR code）：同一格在六成以上的取樣都筆畫很密。
     * 超過一半的格子都是的話，大概是整部都是字卡或投影片，就不排除任何格子。
     */
    fun chrome(samples: List<Sample>): Long {
        if (samples.size < 5) return 0L
        var m = 0L
        for (b in 0 until NB) {
            val c = samples.count { (it.look.dense shr b) and 1L == 1L }
            if (c >= samples.size * 0.6) m = m or (1L shl b)
        }
        return if (java.lang.Long.bitCount(m) > NB / 2) 0L else m
    }

    /**
     * 文字區塊有多大：筆畫很密的格子連成一塊（上下左右相鄰）才算，取最大的那塊。
     * 資訊框、圖表是連成一大塊的；海報牆、包裝上零散的字不太會。
     * 下面三分之一（燒在畫面上的字幕、人名條）只算四分之一格：那些字逐字稿裡已經有了。
     */
    fun textSize(mask: Long): Double {
        var left = mask
        var best = 0.0
        while (left != 0L) {
            val start = java.lang.Long.numberOfTrailingZeros(left)
            var comp = 0L
            val stack = ArrayDeque<Int>().apply { add(start) }
            while (stack.isNotEmpty()) {
                val b = stack.removeLast()
                if ((left shr b) and 1L == 0L) continue
                left = left and (1L shl b).inv(); comp = comp or (1L shl b)
                val x = b % GX; val y = b / GX
                if (x > 0) stack.add(b - 1); if (x < GX - 1) stack.add(b + 1)
                if (y > 0) stack.add(b - GX); if (y < GY - 1) stack.add(b + GX)
            }
            var size = 0.0
            for (b in 0 until NB) if ((comp shr b) and 1L == 1L) size += if (b / GX >= GY - 2) 0.25 else 1.0
            best = max(best, size)
        }
        return best
    }

    /** 一張的分數：不算外框的文字區塊大小，或整張像圖表（打七折：整張的判斷比較容易誤判） */
    fun score(l: Look, chrome: Long): Double {
        val text = (textSize(l.dense and chrome.inv()) / FULL_TEXT).coerceAtMost(1.0)
        return max(text, 0.7 * l.graphic)
    }

    /**
     * 連續、長得差不多的取樣點合成一個場景；分數最高的那張當代表（同分取後面的：動畫通常越後面越完整）。
     * 整張輪廓差不多、但有 [SPLIT] 以上的小方塊亮度變了，也切開：主播或預報員站在旁邊，
     * 背後的字卡換了一張（降雨圖→氣溫圖），整張的輪廓幾乎不變。
     */
    fun scenes(samples: List<Sample>, step: Double, chrome: Long = chrome(samples), split: Double = SPLIT): List<Scene> {
        val out = ArrayList<Scene>()
        var cur = ArrayList<Sample>()
        fun flush() {
            if (cur.isEmpty()) return
            val best = cur.withIndex().maxWith(compareBy({ score(it.value.look, chrome) }, { it.index })).value
            out.add(Scene(cur.first().t - step / 2, cur.last().t + step / 2, best.t, best.look, score(best.look, chrome)))
            cur = ArrayList()
        }
        for (s in samples) {
            if (cur.isNotEmpty() && (dist(cur.last().look.hash, s.look.hash) > SAME_SCENE || changed(cur.last().look, s.look) > split)) flush()
            cur.add(s)
        }
        flush()
        return out
    }

    /** 兩張有多少比例的小方塊（每格 4×4）亮度變了 */
    fun changed(a: Look, b: Look): Double {
        var n = 0
        for (i in a.sig.indices) if (abs((a.sig[i].toInt() and 0xFF) - (b.sig[i].toInt() and 0xFF)) > 16) n++
        return n.toDouble() / a.sig.size
    }

    /**
     * 兩張是不是同一個畫面：整張幾乎一樣；或是同一個資訊框，只是背後的實拍不一樣——
     * 筆畫很密的格子大半重疊，而且那幾格裡至少三成的小方塊亮度幾乎相同
     * （資訊框通常沒有剛好對齊格子，邊上會混到背景，所以不能要求整格都一樣。
     * 實測：同一個資訊框配不同背景 43～54%，不同畫面 12～15%）。
     */
    fun same(a: Look, b: Look, chrome: Long): Boolean {
        if (dist(a.hash, b.hash) <= DISTINCT) return true
        val da = a.dense and chrome.inv(); val db = b.dense and chrome.inv()
        val both = da and db
        val nb = java.lang.Long.bitCount(both)
        if (nb < 2 || nb < min(java.lang.Long.bitCount(da), java.lang.Long.bitCount(db)) * 0.5) return false
        var match = 0; var n = 0
        for (blk in 0 until NB) {
            if ((both shr blk) and 1L == 0L) continue
            for (k in 0 until 16) {
                n++
                if (abs((a.sig[blk * 16 + k].toInt() and 0xFF) - (b.sig[blk * 16 + k].toInt() and 0xFF)) <= 6) match++
            }
        }
        return n > 0 && match >= n * 0.3
    }

    /**
     * 兩個場景算重複、只挑一張：讀到的字大半相同、有兩個以上一樣的數據（見 [sameFigures]）；或畫面很像（見 [same]、[nearSame]）。
     * 但兩張都讀到不少字、字又不一樣時，就算版面很像（例如同一個位置換一張白底的新聞截圖）也是不同內容。
     */
    private fun dup(a: Scene, b: Scene, chrome: Long): Boolean {
        if (sameText(a.text, b.text) || sameFigures(a.figs, b.figs)) return true
        if (norm(a.text).length >= 12 && norm(b.text).length >= 12) return false
        return same(a.look, b.look, chrome) || nearSame(a, b)
    }

    /** 兩個場景緊接著、畫面又很像（例如慢慢長出來的動畫圖表），也只挑一張 */
    private fun nearSame(a: Scene, b: Scene) =
        max(a.start, b.start) - min(a.end, b.end) <= 3.0 && dist(a.look.hash, b.look.hash) <= 24

    /** 旁白提到這些，表示畫面上很可能有數據或圖表 */
    private val DATA_WORDS = Regex(
        "\\d|%|％|百分|成長|增加|減少|下降|上升|增长|减少|倍|萬|万|億|亿|統計|统计|數據|数据|調查|调查|研究|報告|报告|圖表|图表|這張|这张|" +
            "比例|比率|趨勢|趋势|根據|根据|顯示|显示|排名|percent|chart|graph|data|statistic|survey|study|report|according|" +
            "figure|rate|million|billion|グラフ|データ|調査|統計|그래프|데이터|조사|통계", RegexOption.IGNORE_CASE)

    fun dataWords(t: String) = DATA_WORDS.findAll(t).count()

    /**
     * 排名：畫面分數為主，停留越久、旁白提到數據就加分；片尾 [OUTRO] 秒（多是頻道宣傳）打折扣。
     * 挑最多 [max] 張、彼此不重複，最後照時間排。
     */
    fun pick(scenes: List<Scene>, cues: List<Cue>, max: Int, dur: Double = 0.0, chrome: Long = 0L): List<Pick> =
        rank(scenes, cues, max, dur, chrome, MIN_SCORE).sortedBy { it.first.best }.map { (sc, total) ->
            Pick(sc.best, sc.start, sc.end, total, said(cues, sc.start - 1, sc.end + 1, 80), sc.text)
        }

    /** 照總分排、去掉重複，取前 [max] 個 */
    private fun rank(scenes: List<Scene>, cues: List<Cue>, max: Int, dur: Double, chrome: Long, min: Double): List<Pair<Scene, Double>> {
        val chosen = ArrayList<Pair<Scene, Double>>()
        for (r in ranked(scenes, cues, dur, min)) {
            if (chosen.size >= max) break
            if (chosen.any { dup(it.first, r.first, chrome) }) continue
            chosen.add(r)
        }
        return chosen
    }

    /**
     * 片尾幾秒算頻道宣傳（訂閱、推薦影片），打折扣。YouTube 片尾畫面最長 20 秒，新聞台的訂閱畫面 5～8 秒；
     * 以前抓 30 秒，兩分鐘的新聞最後一張圖表常被打折（實測：19 支影片 12 秒最好，不打折反而多挑片尾宣傳）
     */
    const val OUTRO = 12.0

    /** 總分：畫面分數為主，停留越久、旁白提到數據就加分；片尾 [OUTRO] 秒打折扣。低於 [min] 的不要 */
    private fun ranked(scenes: List<Scene>, cues: List<Cue>, dur: Double, min: Double): List<Pair<Scene, Double>> =
        scenes.mapNotNull { sc ->
            if (sc.score < min) return@mapNotNull null
            val said = said(cues, sc.start - 3, sc.end + 3, 200)
            val stay = ((sc.end - sc.start) / 8.0).coerceIn(0.0, 1.0)
            val talk = (dataWords(said) / 3.0).coerceIn(0.0, 1.0)
            val outro = if (dur > 90 && sc.start >= dur - OUTRO) 0.3 else 1.0
            val total = (sc.score * (1 + 0.3 * stay) + 0.25 * talk) * outro
            if (total < min) null else sc to total
        }.sortedByDescending { it.second }

    // ---- 有下載「畫面文字辨識」時：先用上面的方法多找一些候選，再讀出畫面上的字重新打分數 ----

    /** 候選畫面的門檻（比 [MIN_SCORE] 低：資訊框小、整張不像圖表的，靠讀到的字救回來） */
    const val MIN_CANDIDATE = 0.2
    /**
     * 讀字後的分數 = 字的分數 ×（[LOOKS_FLOOR] + 其餘 × 畫面本身的分數）。
     * 只看字會挑到月曆、儀表板、透析機面板、名牌這種「字很多但不是資料畫面」的；
     * 畫面本身也像圖表、字卡的才拿滿分（實測：14 支影片挑錯的比例 29%→23%，該挑的沒少）。
     */
    const val LOOKS_FLOOR = 0.5

    /**
     * 先挑出要讀字的候選場景（照分數排、去掉重複）。分數夠的不到 [n] 張時，用停留比較久的場景補滿：
     * 整部都是行情圖、字卡位置固定的節目，字的格子會被當成外框，分數都很低，要靠讀字才分得出來。
     */
    fun candidates(scenes: List<Scene>, cues: List<Cue>, n: Int, dur: Double): List<Scene> {
        val good = ranked(scenes, cues, dur, MIN_CANDIDATE).map { it.first }
        val rest = scenes.filter { it !in good }
            .sortedByDescending { it.score + 0.3 * ((it.end - it.start) / 8.0).coerceAtMost(1.0) }
        // 這裡只去掉幾乎一樣的畫面（同一張字卡又出現一次）：還沒讀字，同一個版型的字卡、
        // 同一個位置的資訊框不一定是同一個內容（實測：同版型不同字卡差 11～14 位元），讀完字再用字比
        val out = ArrayList<Scene>()
        for (sc in good + rest) {
            if (out.size >= n) break
            if (out.none { dist(it.look.hash, sc.look.hash) <= SAME_PICTURE }) out.add(sc)
        }
        return out
    }

    /** 有文字辨識時先讀幾張候選 */
    fun candidateCount(max: Int) = minOf(16, max * 4)

    /** 讀一張候選畫面的結果；lines 是 null：讀字失敗（還是可以挑，只是沒有字） */
    class Read(val lines: List<Line>?)

    /**
     * 整個挑法（不碰影片檔，所以也能在電腦上拿真實影片的取樣重跑、調門檻）。
     * 有 [read]（文字辨識）：先挑候選、讀字、重新打分數；一張都讀不出來就改用一般挑法。
     * read(第幾張, 共幾張, 場景) 回傳 null 表示這張取不到畫面，不挑。
     */
    fun choose(scenes: List<Scene>, chrome: Long, cues: List<Cue>, max: Int, dur: Double,
               read: ((Int, Int, Scene) -> Read?)?, log: (String) -> Unit = {}): List<Pick> {
        if (read != null) {
            val cands = candidates(scenes, cues, candidateCount(max), dur)
            val t0 = System.currentTimeMillis()
            val got = cands.mapIndexed { k, sc -> read(k + 1, cands.size, sc) }
            if (got.any { it?.lines != null }) {
                val reads = got.map { it?.lines.orEmpty() }
                val oc = ocrChrome(reads)
                val scored = cands.mapIndexed { k, sc ->
                    val ls = ocrLines(reads[k], oc[k])
                    val s = if (isAd(reads[k])) 0.0 else ocrScore(ls, sc.look.graphic) * (LOOKS_FLOOR + (1 - LOOKS_FLOOR) * sc.score)
                    sc.with(s, ocrText(ls), figures(ls))
                }
                val fixed = oc.flatten().map { it.text.trim() }.distinctBy { norm(it) }
                log("畫面文字辨識：${cands.size} 張候選，${(System.currentTimeMillis() - t0) / 1000.0}s，固定的字 ${fixed.size} 種" +
                    if (fixed.isEmpty()) "" else "（${fixed.take(4).joinToString("、") { it.take(12) }}…）")
                for ((k, sc) in scored.withIndex())
                    log("  ${mmss(sc.best.toInt())} 分數 ${"%.2f".format(cands[k].score)}→${"%.2f".format(sc.score)}「${sc.text.take(40)}」")
                return pick(scored.filterIndexed { k, _ -> got[k] != null }, cues, max, dur, chrome)
            }
            if (cands.isNotEmpty()) log("畫面文字辨識：一張都讀不出來，改用一般挑法")
        }
        return pick(scenes, cues, max, dur, chrome)
    }

    private fun norm(t: String) = t.lowercase().filter { it.isLetterOrDigit() || it == '%' || it == '％' }

    /**
     * 每張候選裡「很多候選都有」的那幾行（台標、節目名稱、頻道帳號、廣告條、跑馬燈）：不算分，也不交給 AI。
     * 辨識常有錯字（「志祺七七」讀成「志棋t七」），所以比的是 [sameSpot]：同一個位置、字有一半以上一樣。
     * 至少 4 張候選、四分之一以上（至少 3 張）都有的才算（廣告條、節目名稱常常只出現在影片的一部分）。
     */
    fun ocrChrome(reads: List<List<Line>>): List<Set<Line>> {
        if (reads.size < 4) return reads.map { emptySet() }
        val need = maxOf(3, ceil(reads.size * 0.25).toInt())
        return reads.mapIndexed { i, r ->
            r.filter { l -> 1 + reads.indices.count { j -> j != i && sameSpot(l, reads[j]) } >= need }.toSet()
        }
    }

    /**
     * 這行字在另一張畫面的同一個位置也有：上下位置差不多、左右有一半以上重疊，字有一半以上一樣
     * （容許辨識錯字，也容許兩個元素被讀成一行、或一行被拆成兩行）；兩邊都有數字的話，數字要對得上。
     */
    fun sameSpot(l: Line, other: List<Line>): Boolean {
        val near = other.filter { o ->
            abs((l.top + l.bottom) - (o.top + o.bottom)) / 2 <= 0.02 + 0.3 * max(l.bottom - l.top, o.bottom - o.top) &&
                min(l.right, o.right) - max(l.left, o.left) >= 0.5 * min(l.right - l.left, o.right - o.left)
        }
        if (near.isEmpty()) return false
        val y = near.sortedBy { it.left }.joinToString(" ") { it.text }
        val dx = l.text.filter { it.isDigit() }; val dy = y.filter { it.isDigit() }
        if (dx.isNotEmpty() && dy.isNotEmpty() && dx !in dy && dy !in dx) return false
        return similar(l.text, y)
    }

    /**
     * 兩串字大半一樣（容許辨識錯字）。英文比單字（字母比例每段英文都差不多，不能比字母）；
     * 中文短的比字元、長的比相鄰兩字（常用字到處都有，長句只比字元會把不同的句子當成一樣）。
     */
    fun similar(a: String, b: String): Boolean {
        val x = norm(a); val y = norm(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        if (min(x.length, y.length) < 3) return false
        if (latin(x, y)) {
            val wa = words(a); val wb = words(b)
            return wa.isNotEmpty() && wb.isNotEmpty() && 2.0 * wa.count { it in wb } / (wa.size + wb.size) >= 0.5
        }
        val cy = y.groupingBy { it }.eachCount().toMutableMap()
        var common = 0
        for (c in x) { val k = cy[c] ?: 0; if (k > 0) { common++; cy[c] = k - 1 } }
        val chars = 2.0 * common / (x.length + y.length)
        if (min(x.length, y.length) < 8) return chars >= 0.5
        val ga = x.windowed(2).toSet(); val gb = y.windowed(2).toSet()
        return chars >= 0.7 || 2.0 * ga.count { it in gb } / (ga.size + gb.size) >= 0.5
    }

    /**
     * 兩串字都是英文（字母占一半以上、幾乎沒有中日韓文）。容許一兩個中文字：辨識常把選單圖示讀成「三」，
     * 整篇英文因此被當成中文、改比相鄰兩字母，不相干的兩段英文就變成「一樣」
     */
    private fun latin(x: String, y: String) =
        (x + y).count { it.code >= 0x2E80 } * 20 < x.length + y.length && (x + y).count { it in 'a'..'z' } > (x.length + y.length) / 2

    private fun words(t: String) = t.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.toSet()

    /** 畫面最下面一條（多半是字幕、人名條）：算分只算四分之一，沒有數字的不交給 AI（旁白已經有了） */
    private fun bottom(l: Line) = (l.top + l.bottom) / 2 > 0.83

    /** 有意義的字數：中日韓文一個字算 1，英文字母算 0.5（一個英文字大約等於一兩個中文字的資訊），數字算 1 */
    fun chars(t: String): Double = t.sumOf { ch ->
        when {
            ch.isDigit() -> 1.0
            ch in 'a'..'z' || ch in 'A'..'Z' -> 0.5
            ch.isLetter() -> 1.0   // 中、日、韓文
            else -> 0.0
        }
    }

    private val NUMBER = Regex("\\d+(?:[.,]\\d+)*")
    /** 序號、條碼、電話（鈔票號碼 LB15062048、新聞稿編號 1151210）：不是數據 */
    private val SERIAL = Regex("[A-Za-z]+\\d{4,}|\\d{7,}")

    /** 時鐘、時間碼（新聞台角落的 19:17:23）：不是數據 */
    private val CLOCK = Regex("(?<![\\d.])\\d{1,2}[:：]\\d{2}(?:[:：]\\d{2})?(?![\\d.%])")

    /** 去掉序號、時鐘之後的字（算分用） */
    private fun content(t: String) = CLOCK.replace(SERIAL.replace(t, " "), " ")

    /** 一行字裡的數據個數（不算序號、時鐘） */
    private fun numbers(t: String) = NUMBER.findAll(content(t)).count()
    private val PERCENT = Regex("%|％|百分|億|亿|萬|万|兆|元|\\$|€|¥|million|billion", RegexOption.IGNORE_CASE)

    /** 影片裡的業配（角落單獨一行「廣告」「Advertisement」）：不是要查證的內容 */
    private val AD = Regex("\\s*(廣告|广告|advertisement|sponsored|業配)\\s*", RegexOption.IGNORE_CASE)

    /** 這張是業配廣告（看沒去掉固定外框的字：整段業配都有這個標示，會被當成固定的字） */
    fun isAd(lines: List<Line>) = lines.any { it.conf >= MIN_CONF && AD.matches(it.text) }

    /** 辨識信心低於這個的多半是材質、花紋被誤認成字（鈔票、機櫃、衣服），不算 */
    const val MIN_CONF = 0.2

    /** 去掉固定外框、雜訊後，要算分和交給 AI 的那幾行 */
    fun ocrLines(lines: List<Line>, chrome: Set<Line> = emptySet()): List<Line> =
        lines.filter { l -> l !in chrome && l.conf >= MIN_CONF && norm(l.text).length >= 2 && chars(l.text) >= 1.5 && !garbled(l.text) }

    /** 花紋誤認成的一長串字母（VwTTTTTwwwerreve…）：很長、用到的字母卻很少 */
    fun garbled(t: String) = Regex("[A-Za-z]{10,}").findAll(t).any { m ->
        m.value.length > 25 || m.value.lowercase().toSet().size < m.value.length * 0.35
    }

    /**
     * 讀到的字打分數（0～1）：字越多越像字卡、資訊框，有數字、百分比、金額再加分。
     * 畫面上幾乎沒有字的（人像、街景、照片牆）分數很低；整張很像圖表但沒讀到字的保留三成（低於 [MIN_SCORE]：
     * 不會挑。黑白老照片顏色也很少，常被當成圖表；讀不到字的畫面交給 AI 也沒什麼用）。
     */
    fun ocrScore(lines: List<Line>, graphic: Double): Double {
        var eff = 0.0; var nums = 0.0; var unit = false
        for (l in lines) {
            val c = content(l.text)
            // 只有數字、沒有字也沒有單位的一行（座標軸刻度、月曆、儀表板、球衣號碼）：不知道在講什麼，打折
            val bare = c.none { it.isLetter() } && !PERCENT.containsMatchIn(c)
            val w = (if (bottom(l)) 0.25 else 1.0) * min(1.0, l.conf / 0.5) * (if (bare) 0.3 else 1.0)   // 信心不高的打折
            eff += w * chars(c)
            nums += w * numbers(l.text) * (if (big(l) && PERCENT.containsMatchIn(c)) 2 else 1)
            if (PERCENT.containsMatchIn(l.text)) unit = true
        }
        val text = (eff / 24).coerceAtMost(1.0)
        val num = (nums / 3).coerceAtMost(1.0)
        val s = 0.6 * text + 0.3 * num + if (unit && nums > 0) 0.1 else 0.0
        return max(s.coerceAtMost(1.0), 0.3 * graphic)
    }

    /**
     * 很大的字（占畫面一成高以上）：新聞的大數字圖卡（$5TN、41.7%）。字很少，照字數算分會太低。
     * 片尾宣傳、廣告的大字通常沒這麼大（實測 7～9%）
     */
    private fun big(l: Line) = !bottom(l) && l.bottom - l.top >= BIG_TEXT
    const val BIG_TEXT = 0.1

    /** 交給 AI 的畫面文字（一行一段，太長截掉） */
    fun ocrText(lines: List<Line>, maxChars: Int = 300): String {
        val keep = lines.filter { !bottom(it) || NUMBER.containsMatchIn(it.text) }
            .sortedWith(compareBy({ ((it.top + it.bottom) / 2 * 20).toInt() }, { it.left }))
            .map { it.text.trim() }.filter { it.isNotEmpty() }
        val t = keep.joinToString(" / ")
        return if (t.length > maxChars) t.take(maxChars).trimEnd() + "…" else t
    }

    /**
     * 兩個畫面讀到的字大半相同（同一張字卡、同一個資訊框配不同背景、同一段文章）：只挑一張。
     * 中文比相鄰兩字，英文比四個字母以上的單字（the、and 這種每篇都有）。
     * 只有數字的不比：不同的折線圖，橫軸都是 2016、2018、2020…（數據一樣的看 [sameFigures]）
     */
    fun sameText(a: String, b: String): Boolean {
        val x = norm(a); val y = norm(b)
        if (x.length < 6 || y.length < 6) return false
        val latin = latin(x, y)
        fun grams(t: String, n: String) =
            (if (latin) words(t).filter { it.length >= 4 }.toSet() else n.windowed(2).toSet()).filter { g -> g.any { it.isLetter() } }.toSet()
        val ga = grams(a, x)
        val gb = grams(b, y)
        if (ga.isEmpty() || gb.isEmpty()) return false
        return ga.count { it in gb } >= 0.5 * minOf(ga.size, gb.size)
    }

    /** 帶小數或百分比的數字（3.72%、15.99、49,653.03、40%）：比整數（年份、序號）更能認出是哪一份數據 */
    private val FIGURE = Regex("\\d+(?:[.,]\\d+)+%?|\\d+\\s*[%％]")

    /** 畫面上的數據；不算最下面一條（新聞標題、字幕常重複講同一個數字，不能拿來認是哪一張圖卡） */
    fun figures(lines: List<Line>): Set<String> = lines.filter { !bottom(it) }.flatMap { l ->
        FIGURE.findAll(content(l.text)).map { m -> m.value.filter { it.isDigit() || it == '.' } }.filter { it.length >= 2 }.toList()
    }.toSet()

    /**
     * 兩張有兩個以上一樣的數據：同一個資訊框配不同的背景（新聞的圖卡疊在不同的實拍上），
     * 背景的字也被讀進來，[sameText] 比不出來（實測：GDP 圖卡疊在兩個不同的店家畫面上）。
     */
    fun sameFigures(a: Set<String>, b: Set<String>) = a.count { it in b } >= 2

    /**
     * 這段時間（a～b 秒）的旁白。每段逐字稿當成講到下一段開始為止；
     * 一段很長（本地辨識一塊 15～25 秒）時，照時間比例只取重疊的那部分文字。
     */
    fun said(cues: List<Cue>, a: Double, b: Double, maxChars: Int): String {
        if (cues.isEmpty() || b <= a) return ""
        val sorted = cues.sortedBy { it.t }
        val sb = StringBuilder()
        for ((i, c) in sorted.withIndex()) {
            val text = c.text.trim()
            if (text.isEmpty()) continue
            val cs = c.t
            val ce = min(sorted.getOrNull(i + 1)?.t ?: (cs + max(3.0, text.length / 4.0)), cs + 30.0)
            if (ce <= cs) { if (cs in a..b) sb.append(text).append(' '); continue }
            val from = max(cs, a); val to = min(ce, b)
            if (to <= from) continue
            val len = text.length
            val i0 = floor((from - cs) / (ce - cs) * len).toInt().coerceIn(0, len)
            val i1 = ceil((to - cs) / (ce - cs) * len).toInt().coerceIn(i0, len)
            if (i1 > i0) sb.append(text, i0, i1).append(' ')
        }
        val t = sb.toString().replace(Regex("\\s+"), " ").trim()
        return if (t.length > maxChars) t.take(maxChars).trimEnd() + "…" else t
    }

    /** 秒數 → 「1:05」或「1:02:05」 */
    fun mmss(sec: Int): String {
        val s = sec.coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }
}
