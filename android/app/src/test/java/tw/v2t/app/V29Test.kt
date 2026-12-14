package tw.v2t.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** 2.9：在手機上從影片挑出圖表、數據畫面；字幕、聽寫的時間 */
class V29Test {
    private val W = 320
    private val H = 180

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    private fun rect(px: IntArray, x0: Int, y0: Int, x1: Int, y1: Int, c: Int) {
        for (y in y0 until y1) for (x in x0 until x1) px[y * W + x] = c
    }

    /** 一塊「文字」：底色上一排排深色筆畫（像資訊框、跑馬燈） */
    private fun text(px: IntArray, x0: Int, y0: Int, x1: Int, y1: Int, bg: Int, seed: Int) {
        val r = Random(seed)
        rect(px, x0, y0, x1, y1, bg)
        for (y in y0 + 2 until y1 - 2) {
            if ((y - y0) % 8 >= 5) continue   // 行距
            for (x in x0 + 2 until x1 - 2) if (r.nextInt(3) == 0) px[y * W + x] = rgb(15, 15, 15)
        }
    }

    /** 白底長條圖：黑色座標軸、幾根彩色長條、標題字 */
    private fun chart(seed: Int = 1): IntArray {
        val r = Random(seed)
        val px = IntArray(W * H) { rgb(250, 250, 250) }
        rect(px, 40, 20, 42, 160, rgb(20, 20, 20)); rect(px, 40, 158, 300, 160, rgb(20, 20, 20))
        val colors = listOf(rgb(66, 133, 244), rgb(219, 68, 55), rgb(244, 180, 0), rgb(15, 157, 88))
        for (i in 0 until 6) rect(px, 56 + i * 40, 158 - r.nextInt(40, 130), 80 + i * 40, 158, colors[i % 4])
        for (row in 0 until 2) for (x in 60 until 280) if (r.nextInt(3) == 0) { px[(6 + row * 6) * W + x] = rgb(30, 30, 30); px[(7 + row * 6) * W + x] = rgb(30, 30, 30) }
        return px
    }

    /** 像實拍：大片漸層、顏色很雜，加上雜訊 */
    private fun photo(seed: Int = 2): IntArray {
        val r = Random(seed)
        val dx = r.nextInt(0, 80)
        return IntArray(W * H) { i ->
            val x = i % W; val y = i / W
            rgb(40 + (x + dx) / 2 + r.nextInt(-10, 10), 80 + y / 2 + x / 6 + r.nextInt(-10, 10), 150 - y / 2 + r.nextInt(-10, 10))
        }
    }

    /** 人臉特寫：膚色大塊＋雜訊 */
    private fun face(seed: Int = 3): IntArray {
        val r = Random(seed)
        return IntArray(W * H) { i ->
            val x = i % W; val y = i / W
            val inFace = (x - 160) * (x - 160) / 6400.0 + (y - 90) * (y - 90) / 6400.0 < 1
            if (inFace) rgb(200 + y / 4 + r.nextInt(-15, 15), 150 + y / 4 + r.nextInt(-15, 15), 120 + x / 8 + r.nextInt(-15, 15))
            else rgb(40 + x / 3 + r.nextInt(-20, 20), 50 + y / 2 + r.nextInt(-20, 20), 55 + x / 5 + r.nextInt(-20, 20))
        }
    }

    /** 新聞畫面：底下一條一直都在的跑馬燈 */
    private fun news(base: IntArray, seed: Int): IntArray = base.copyOf().also { text(it, 0, 150, W, 180, rgb(200, 220, 255), seed) }

    private fun samples(frames: List<IntArray>, step: Double = 1.0) =
        frames.mapIndexed { i, px -> FrameScore.Sample(i * step + step / 2, FrameScore.look(px, W, H)) }

    @Test fun chartScoresHighPhotoFaceBlackDoNot() {
        val c = FrameScore.look(chart(), W, H)
        val p = FrameScore.look(photo(), W, H)
        val f = FrameScore.look(face(), W, H)
        val black = FrameScore.look(IntArray(W * H) { rgb(0, 0, 0) }, W, H)
        assertTrue("chart ${c.graphic} colors=${c.colors} edges=${c.edges}", FrameScore.score(c, 0) >= 0.5)
        assertTrue("photo ${p.graphic} colors=${p.colors}", FrameScore.score(p, 0) < FrameScore.MIN_SCORE)
        assertTrue("face ${f.graphic} colors=${f.colors} skin=${f.skin}", FrameScore.score(f, 0) < FrameScore.MIN_SCORE)
        // 轉場的全黑畫面：顏色很少，但沒有線條，不能算圖表
        assertEquals(0.0, FrameScore.score(black, 0), 1e-9)
    }

    @Test fun textBlocksAreDense() {
        val px = photo()
        text(px, 20, 20, 140, 110, rgb(240, 240, 240), 4)   // 左上角的資訊框，大約 3×3 格
        val l = FrameScore.look(px, W, H)
        val n = java.lang.Long.bitCount(l.dense)
        assertTrue("dense=$n", n in 4..12)
        assertEquals(0L, FrameScore.look(photo(), W, H).dense)
        assertTrue(FrameScore.score(l, 0) >= 0.6)
    }

    @Test fun tickerIsIgnoredAndOverlayPickedOnce() {
        // 20 秒：前 8 秒人臉、接著 8 秒實拍＋同一個資訊框（背景一直換）、最後 4 秒人臉；跑馬燈一直都在
        val frames = ArrayList<IntArray>()
        repeat(8) { frames.add(news(face(it), 100 + it)) }
        repeat(8) { k -> frames.add(news(photo(10 + k * 7), 200 + k).also { text(it, 20, 20, 140, 110, rgb(240, 240, 240), 4) }) }
        repeat(4) { frames.add(news(face(50 + it), 300 + it)) }
        val s = samples(frames)
        val chrome = FrameScore.chrome(s)
        assertTrue("chrome=${java.lang.Long.bitCount(chrome)}", java.lang.Long.bitCount(chrome) >= 6)
        // 只有跑馬燈的人臉畫面不能挑
        val l0 = s[0].look
        assertTrue("score=${FrameScore.score(l0, chrome)} g=${l0.graphic} colors=${l0.colors} edges=${l0.edges} text=${FrameScore.textSize(l0.dense and chrome.inv())}", FrameScore.score(l0, chrome) < FrameScore.MIN_SCORE)
        val picks = FrameScore.pick(FrameScore.scenes(s, 1.0, chrome), emptyList(), 4, 20.0, chrome)
        assertEquals(1, picks.size)
        assertTrue(picks[0].t in 8.0..16.0)
    }

    @Test fun differentBoxesAreNotTheSame() {
        // 跑馬燈那一排（最下面一排格子）已經當成固定外框排除
        val ticker = (40 until 48).fold(0L) { m, b -> m or (1L shl b) }
        val a = news(photo(1), 1).also { text(it, 20, 20, 140, 110, rgb(240, 240, 240), 4) }
        val b = news(photo(2), 2).also { text(it, 180, 20, 300, 110, rgb(255, 230, 120), 9) }
        val a2 = news(photo(3), 3).also { text(it, 20, 20, 140, 110, rgb(240, 240, 240), 4) }
        val la = FrameScore.look(a, W, H); val lb = FrameScore.look(b, W, H); val la2 = FrameScore.look(a2, W, H)
        assertFalse(FrameScore.same(la, lb, ticker))
        // 同一個資訊框、背景不同：算同一張
        assertTrue(FrameScore.same(la, la2, ticker))
    }

    @Test fun pickPrefersChartsAndSkipsFaces() {
        val s = samples(listOf(face(), face(), face(), chart(1), chart(1), chart(1), chart(1), photo(), photo(), face()), 2.0)
        val scenes = FrameScore.scenes(s, 2.0, 0L)
        assertEquals(4, scenes.size)   // 人臉、圖表、實拍、人臉
        val picks = FrameScore.pick(scenes, emptyList(), 4)
        assertEquals(1, picks.size)
        assertTrue(picks[0].t in 6.0..14.0)
    }

    @Test fun outroIsDownWeighted() {
        // 200 秒的影片，圖表只出現在最後幾秒（片尾宣傳）：不挑
        val s = listOf(FrameScore.Sample(10.0, FrameScore.look(face(), W, H)), FrameScore.Sample(193.0, FrameScore.look(chart(), W, H)))
        val scenes = s.map { FrameScore.Scene(it.t - 1, it.t + 1, it.t, it.look, FrameScore.score(it.look, 0)) }
        assertTrue(FrameScore.pick(scenes, emptyList(), 4, 200.0).isEmpty())
        assertEquals(1, FrameScore.pick(scenes, emptyList(), 4, 0.0).size)
    }

    @Test fun lastChartOfShortNewsIsKept() {
        // 兩分鐘的新聞，最後一張圖表在結束前 20 秒（後面才是訂閱畫面）：照樣挑
        val l = FrameScore.look(chart(), W, H)
        val scenes = listOf(FrameScore.Scene(99.0, 108.0, 104.0, l, FrameScore.score(l, 0)))
        assertEquals(1, FrameScore.pick(scenes, emptyList(), 4, 124.0).size)
    }

    @Test fun axisYearsDoNotMakeChartsTheSame() {
        // 兩張不同的折線圖，橫軸都是年份：不算同一張
        val cpi = "Annual change in consumer price index / US / UK / Eurozone / 2010 / 2012 / 2014 / 2016 / 2018 / 2020 / 2022 / 2024"
        val wage = "Change in hourly average / wage growth and CPI / Wage / Inflation / 2016 / 2018 / 2020 / 2022 / 2024"
        assertFalse(FrameScore.sameText(cpi, wage))
        assertTrue(FrameScore.sameText(cpi, "Annual change in consumer price index / 2016 / 2018"))
    }

    @Test fun strayCjkCharDoesNotTurnEnglishIntoChinese() {
        // 選單圖示被讀成「三」：整段還是英文，比單字；不相干的兩段英文不算一樣
        val econ = "The / Economist / 三Menu / Weekly edition The world in brief / Finance and economics / 2022 has been a year of brutal inflation"
        val wage = "Change in hourly average / wage growth and CPI / BUREAU OF LABOR STATISTICS / growth / Wage / Inflation"
        assertFalse(FrameScore.sameText(econ, wage))
    }

    @Test fun bigFigureCardScoresLikeAChart() {
        // 新聞的大數字圖卡：字很少，但「$5TN」占畫面快兩成高
        val card = listOf(FrameScore.Line("\$5TN", 0.23, 0.40, 0.6, 0.8, 0.8), ln("Nvidia market value", 0.43))
        val small = listOf(FrameScore.Line("\$5TN", 0.23, 0.27, 0.6, 0.7, 0.8), ln("Nvidia market value", 0.43))
        assertTrue(FrameScore.ocrScore(card, 0.5) > FrameScore.ocrScore(small, 0.5) + 0.05)
        // 最下面一條的大字（新聞標題）不加分
        val title = listOf(FrameScore.Line("Nvidia hits \$5tn market cap", 0.84, 0.95, 0.05, 0.6, 0.9))
        val titleSmall = listOf(FrameScore.Line("Nvidia hits \$5tn market cap", 0.84, 0.87, 0.05, 0.6, 0.9))
        assertEquals(FrameScore.ocrScore(titleSmall, 0.0), FrameScore.ocrScore(title, 0.0), 1e-9)
    }

    @Test fun sameFiguresOnDifferentBackgroundsAreOneGraphic() {
        // 同一張 GDP 圖卡疊在兩個不同的實拍畫面上：背景讀到的字不一樣，但數據一樣
        val a = listOf(ln("111年Q1=3.72% 原本3.14", 0.4), ln("辣味雞排 70", 0.5), ln("今年經濟成長率再下修3.76%", 0.9))
        val b = listOf(ln("最新實質GDP統計", 0.3), ln("111年Q1 =3.72% (原本3.14%)", 0.4), ln("今年經濟成長率再下修3.76%", 0.9))
        assertTrue(FrameScore.sameFigures(FrameScore.figures(a), FrameScore.figures(b)))
        // 同一則新聞的另一張圖表：只有最下面的標題（不算）和一個數字一樣，不算重複
        val c = listOf(ln("經濟預測 111年 3.76% 112年 3.05%", 0.4), ln("CPI 2.92% 1.72%", 0.5), ln("今年經濟成長率再下修3.76%", 0.9))
        val d = listOf(ln("111年Q2=初步3.05%", 0.4), ln("7月概估3.08%", 0.5), ln("今年經濟成長率再下修3.76%", 0.9))
        assertFalse(FrameScore.sameFigures(FrameScore.figures(c), FrameScore.figures(d)))
        assertEquals(setOf("3.72", "3.14"), FrameScore.figures(a))
    }

    @Test fun narrationAboutDataRanksHigher() {
        val l = FrameScore.look(chart(1), W, H)
        val l2 = FrameScore.look(chart(9).also { rect(it, 0, 0, 160, 90, rgb(0, 90, 200)) }, W, H)
        val sc = FrameScore.score(l, 0)
        val scenes = listOf(FrameScore.Scene(0.0, 4.0, 2.0, l, sc), FrameScore.Scene(100.0, 104.0, 102.0, l2, sc))
        val cues = listOf(FrameScore.Cue(0.0, "大家好歡迎收看"), FrameScore.Cue(99.0, "根據統計，去年成長了 35%，是前年的 3 倍"))
        val picks = FrameScore.pick(scenes, cues, 1)
        assertEquals(102.0, picks.single().t, 1e-9)
        assertTrue(picks.single().said.contains("35%"))
    }

    @Test fun saidTakesOnlyTheOverlappingPartOfALongChunk() {
        // 本地辨識一塊 20 秒：只要 10～15 秒那一段
        val text = "一".repeat(10) + "二".repeat(5) + "三".repeat(5)
        val cues = listOf(FrameScore.Cue(0.0, text), FrameScore.Cue(20.0, "下一段"))
        assertEquals("二".repeat(5), FrameScore.said(cues, 10.0, 15.0, 80))
        assertEquals("", FrameScore.said(emptyList(), 0.0, 10.0, 80))
        assertTrue(FrameScore.said(listOf(FrameScore.Cue(0.0, "字".repeat(300))), 0.0, 100.0, 80).endsWith("…"))
    }

    @Test fun stepAndTimeFormat() {
        assertEquals(1.0, FrameScore.step(60.0), 1e-9)
        assertEquals(2.0, FrameScore.step(600.0), 1e-9)
        assertEquals(10.0, FrameScore.step(7200.0), 1e-9)
        assertEquals("0:05", FrameScore.mmss(5))
        assertEquals("12:34", FrameScore.mmss(754))
        assertEquals("1:02:05", FrameScore.mmss(3725))
    }

    @Test fun subtitleTimes() {
        val json3 = """{"events":[{"tStartMs":0,"segs":[{"utf8":"第一句"}]},{"tStartMs":1500},
            {"tStartMs":65250,"segs":[{"utf8":"第二"},{"utf8":"句"}]},{"tStartMs":70000,"segs":[{"utf8":"第二句"}]}]}"""
        val c1 = ArrayList<FrameScore.Cue>()
        assertEquals("第一句\n第二句", TextTools.parseSubs("sub.zh.json3", json3, c1))
        assertEquals(listOf(FrameScore.Cue(0.0, "第一句"), FrameScore.Cue(65.25, "第二句")), c1)

        val vtt = "WEBVTT\nKind: captions\nLanguage: en\n\n1\n00:00:01.000 --> 00:00:03.000\nHello <c>world</c>\n\n" +
            "2\n01:02:03.500 --> 01:02:05.000 align:start\nGrowth was 35%\n"
        val c2 = ArrayList<FrameScore.Cue>()
        assertEquals("Hello world\nGrowth was 35%", TextTools.parseSubs("sub.en.vtt", vtt, c2))
        assertEquals(listOf(FrameScore.Cue(1.0, "Hello world"), FrameScore.Cue(3723.5, "Growth was 35%")), c2)
        // 不給 cues 也照常回傳文字（舊的用法）
        assertEquals("Hello world\nGrowth was 35%", TextTools.parseSubs("sub.en.vtt", vtt))
    }

    @Test fun whisperSegmentsKeepTimes() {
        val body = """{"language":"zh","text":"x","segments":[
            {"start":0.0,"end":4.0,"text":"大家好","no_speech_prob":0.1,"avg_logprob":-0.2},
            {"start":4.0,"end":9.0,"text":"字幕by索兰娅","no_speech_prob":0.1,"avg_logprob":-0.2},
            {"start":9.5,"end":12.0,"text":"成長了三成","no_speech_prob":0.1,"avg_logprob":-0.2}]}"""
        val cues = ArrayList<FrameScore.Cue>()
        assertEquals("大家好\n成長了三成", TextTools.cleanWhisper(body, MainActivity.ZH_PROMPT, cues))
        assertEquals(listOf(FrameScore.Cue(0.0, "大家好"), FrameScore.Cue(9.5, "成長了三成")), cues)
    }

    // ---- 畫面文字辨識（ML Kit 讀到的字）打分數：用假的辨識結果測 ----

    private fun ln(t: String, top: Double, left: Double = 0.1, conf: Double = 1.0) = FrameScore.Line(t, top, top + 0.06, left, left + 0.5, conf)
    private fun scene(t: Double, hash: Long, text: String, score: Double = 0.8) =
        FrameScore.Scene(t, t + 6, t + 3, FrameScore.Look(hash, 0.1, 30, 0.02, 0.0, 0L, ByteArray(48 * 16)), score, text)

    @Test fun ocrScoresInfoBoxesAboveFacesAndSubtitles() {
        val box = listOf(ln("主計處上修今年GDP", 0.55), ln("經濟成長率 4.45%", 0.62), ln("出口年增 8.01%", 0.69))
        val face = listOf(ln("TVBS", 0.05))                         // 人像畫面只讀到台標
        val subs = listOf(ln("我們今天要來談一下這件事情", 0.9))       // 只有最下面一行字幕
        val chart = listOf(ln("2019", 0.75, 0.1), ln("2020", 0.75, 0.3), ln("2021", 0.75, 0.5), ln("2022", 0.75, 0.7),
            ln("單位：億元", 0.1))
        val sBox = FrameScore.ocrScore(box, 0.1)
        val sFace = FrameScore.ocrScore(face, 0.1)
        val sSubs = FrameScore.ocrScore(subs, 0.1)
        val sChart = FrameScore.ocrScore(chart, 0.6)
        assertTrue("資訊框 $sBox", sBox >= 0.8)
        assertTrue("圖表 $sChart", sChart >= FrameScore.MIN_SCORE)   // 只有年份的刻度打折，但有單位還是夠格
        assertTrue("人像 $sFace", sFace < FrameScore.MIN_SCORE)
        assertTrue("字幕 $sSubs", sSubs < FrameScore.MIN_SCORE)
        // 沒讀到字、整張很像圖表：不夠格（實測多半是黑白照片、無字的動畫）
        assertEquals(0.27, FrameScore.ocrScore(emptyList(), 0.9), 1e-9)
        assertTrue(FrameScore.ocrScore(emptyList(), 1.0) < FrameScore.MIN_SCORE)
    }

    @Test fun sponsoredSegmentsAreRecognised() {
        assertTrue(FrameScore.isAd(listOf(ln("初日控糖減重門診", 0.5), ln("廣告", 0.03))))
        assertTrue(FrameScore.isAd(listOf(ln("Advertisement", 0.94))))
        assertFalse(FrameScore.isAd(listOf(ln("廣告收入年增 12%", 0.5))))   // 在講廣告的新聞不算
        assertFalse(FrameScore.isAd(listOf(ln("廣告", 0.5, conf = 0.1))))      // 讀不太出來的不算
    }

    @Test fun bareNumbersCountLessThanLabelledData() {
        // 月曆、儀表板、座標刻度：只有數字，不知道在講什麼
        val calendar = FrameScore.ocrScore(listOf(ln("24 25 26 27 28", 0.4), ln("1 2 3 4", 0.6), ln("65", 0.2)), 0.1)
        val data = FrameScore.ocrScore(listOf(ln("失業率 3.4%", 0.4), ln("去年同期 3.7%", 0.6)), 0.1)
        assertTrue("月曆 $calendar 資料 $data", calendar < data)
    }

    @Test fun signBehindPresenterChangesSplitsTheScene() {
        // 預報員站在左邊不動，右邊的圖卡換了：整張輪廓差不多，但右半邊的小方塊變了，要切成兩段
        fun frame(card: Int): FrameScore.Look {
            val w = 160; val h = 90
            val px = IntArray(w * h) { i ->
                val x = i % w; val y = i / w
                val v = when {
                    x < 60 -> if ((x / 10 + y / 15) % 2 == 0) 0x40 else 0x60               // 預報員（不變）
                    card == 0 -> if ((y / 6) % 2 == 0) 0xF0 else 0x20                       // 圖卡一：橫條
                    else -> if ((x / 6) % 2 == 0) 0xF0 else 0x20                            // 圖卡二：直條
                }
                (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
            return FrameScore.look(px, w, h)
        }
        val a = frame(0); val b = frame(1)
        val samples = listOf(FrameScore.Sample(1.0, a), FrameScore.Sample(2.0, a), FrameScore.Sample(3.0, b), FrameScore.Sample(4.0, b))
        assertEquals(2, FrameScore.scenes(samples, 1.0, 0L).size)
        assertTrue(FrameScore.changed(a, a) == 0.0)
    }

    @Test fun channelNameOnEveryFrameIsIgnored() {
        // 辨識常有錯字：位置差不多、字大半一樣就算同一個台標
        val names = listOf("志祺七七", "志棋t七", "志祺七七", "マ志棋七七", "志祺t七", "志祺七七")
        val reads = (0 until 6).map { i ->
            listOf(ln(names[i], 0.05), ln("ebc.net.tw", 0.92)) + if (i == 2) listOf(ln("CPI 年增 2.1%", 0.6)) else emptyList()
        }
        val chrome = FrameScore.ocrChrome(reads)
        assertTrue(FrameScore.ocrLines(reads[0], chrome[0]).isEmpty())
        assertTrue(FrameScore.ocrLines(reads[3], chrome[3]).isEmpty())
        assertEquals(listOf("CPI 年增 2.1%"), FrameScore.ocrLines(reads[2], chrome[2]).map { it.text })
        // 候選太少不判斷（避免把唯一的資訊框當成台標）
        assertTrue(FrameScore.ocrChrome(reads.take(3)).all { it.isEmpty() })
        // 同一個版型、數字不一樣的資料卡不是固定的字
        val polls = (0 until 6).map { i -> listOf(ln("支持度 ${30 + i}.5%", 0.5)) }
        assertTrue(FrameScore.ocrChrome(polls).all { it.isEmpty() })
    }

    @Test fun ocrTextReadsTopToBottomAndSkipsPlainSubtitles() {
        val lines = listOf(ln("出口年增 8.01%", 0.62), ln("主計處上修", 0.55), ln("記者 王小明 台北報導", 0.9), ln("GDP 4.45%", 0.88, 0.6))
        assertEquals("主計處上修 / 出口年增 8.01% / GDP 4.45%", FrameScore.ocrText(lines))
    }

    @Test fun sameBoxTextIsPickedOnce() {
        assertTrue(FrameScore.sameText("主計處上修今年GDP 4.45%", "主計處上修今年 GDP 4.45％"))   // 辨識結果稍有不同
        assertFalse(FrameScore.sameText("主計處上修今年GDP 4.45%", "央行理監事會 利率不變 2%"))
        assertFalse(FrameScore.sameText("4.45%", "4.45%"))   // 太短不判斷
        // 畫面完全不同（背景換了），但讀到的字一樣：只挑一張
        val a = scene(10.0, 0L, "主計處上修今年GDP 4.45%")
        val b = scene(60.0, -1L, "主計處上修今年GDP 4.45%", 0.7)
        val c = scene(120.0, 0x00FF00FF00FF00FFL, "出口年增 8.01% 創新高")
        val picks = FrameScore.pick(listOf(a, b, c), emptyList(), 4)
        assertEquals(listOf(13.0, 123.0), picks.map { it.t })
        assertEquals("主計處上修今年GDP 4.45%", picks[0].text)
    }

    @Test fun candidatesGoBelowTheNormalThreshold() {
        val weak = scene(10.0, 0L, "", 0.25)    // 小資訊框：一般挑法分數不夠
        val strong = scene(60.0, -1L, "", 0.9)
        assertEquals(1, FrameScore.pick(listOf(weak, strong), emptyList(), 4).size)
        assertEquals(2, FrameScore.candidates(listOf(weak, strong), emptyList(), 8, 0.0).size)
        // 分數夠的不夠多：分數很低的也拿來讀字（行情圖、位置固定的字卡會被當成外框），幾乎一樣的畫面只讀一張
        val low = scene(100.0, 0x0F0F0F0F0F0F0F0FL, "", 0.0)
        val same = scene(130.0, 0L, "", 0.0)
        assertEquals(listOf(60.0, 10.0, 100.0),
            FrameScore.candidates(listOf(weak, strong, low, same), emptyList(), 8, 0.0).map { it.best - 3 })
    }

    @Test fun clocksAndSerialNumbersAreNotData() {
        fun line(t: String) = FrameScore.Line(t, 0.1, 0.15, 0.05, 0.3)
        // 新聞台角落的時鐘、鈔票號碼：不算數據
        assertEquals(0.0, FrameScore.ocrScore(listOf(line("19:17:23")), 0.0), 1e-9)
        assertTrue(FrameScore.ocrScore(listOf(line("LB15062048 P")), 0.0) < 0.1)
        // 真的數據照算
        assertTrue(FrameScore.ocrScore(listOf(line("108年1~7月 81人死(77件)")), 0.0) > 0.5)
        assertTrue(FrameScore.ocrScore(listOf(line("支持度 41.7% 40.5%")), 0.0) > 0.5)
    }
}
