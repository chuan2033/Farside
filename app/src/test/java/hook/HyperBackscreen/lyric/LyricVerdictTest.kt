package hook.HyperBackscreen.lyric

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricVerdictTest {
    private val line = LyricLineUpdate(LyricSession("com.netease.cloudmusic", "song-1"), "晴天的风")
    private val card = LyricCardState(
        enabled = true,
        cardPackage = "com.netease.cloudmusic",
        cardPlaying = true,
        cardVisible = true,
        launcherResumed = true,
        inAod = false,
    )
    private val document = LyricDocument.of(
        listOf(RawLyricLine("第一句", 0L, 1_000L), RawLyricLine("第二句", 1_000L, 2_000L)),
        "晴天",
    )!!

    @Test fun stockCardVerdictNamesTheFirstFailedCondition() {
        assertEquals(LyricVerdict.SHOWING, RearLyricPolicy.verdict(line, card))
        assertEquals(LyricVerdict.DISABLED, RearLyricPolicy.verdict(null, card.copy(enabled = false)))
        assertEquals(LyricVerdict.NO_LYRIC, RearLyricPolicy.verdict(null, card))
        assertEquals(LyricVerdict.EMPTY_LINE, RearLyricPolicy.verdict(line.copy(text = " "), card))
        assertEquals(LyricVerdict.OTHER_SOURCE, RearLyricPolicy.verdict(line, card.copy(cardPackage = "com.tencent.qqmusic")))
        assertEquals(LyricVerdict.NOT_PLAYING, RearLyricPolicy.verdict(line, card.copy(cardPlaying = false)))
        assertEquals(LyricVerdict.NOT_PLAYING, RearLyricPolicy.verdict(line.copy(paused = true), card))
        assertEquals(LyricVerdict.AOD_OFF, RearLyricPolicy.verdict(line, card.copy(inAod = true)))
        assertEquals(LyricVerdict.SHOWING, RearLyricPolicy.verdict(line, card.copy(inAod = true, showInAod = true)))
        assertEquals(LyricVerdict.CARD_HIDDEN, RearLyricPolicy.verdict(line, card.copy(cardVisible = false)))
        assertEquals(LyricVerdict.LAUNCHER_BACKGROUND, RearLyricPolicy.verdict(line, card.copy(launcherResumed = false)))
    }

    @Test fun musicCardNeedsLyricFromTheSameApp() {
        val verdict = { l: LyricLineUpdate?, pkg: String?, title: String? ->
            RearLyricPolicy.musicCardVerdict(true, l, pkg, title)
        }
        assertEquals(LyricVerdict.DISABLED, RearLyricPolicy.musicCardVerdict(false, line, "com.netease.cloudmusic", null))
        assertEquals(LyricVerdict.NO_LYRIC, verdict(null, "com.netease.cloudmusic", null))
        assertEquals(LyricVerdict.OTHER_SOURCE, verdict(line, "com.tencent.qqmusic", null))
        assertEquals(LyricVerdict.SHOWING, verdict(line, "com.netease.cloudmusic", null))
    }

    @Test fun musicCardRejectsLeftoverDocumentWithoutLineText() {
        val leftover = line.copy(text = null, document = document)
        assertEquals(LyricVerdict.OTHER_SONG, RearLyricPolicy.musicCardVerdict(true, leftover, "com.netease.cloudmusic", "稻香"))
        assertEquals(LyricVerdict.SHOWING, RearLyricPolicy.musicCardVerdict(true, leftover, "com.netease.cloudmusic", "晴天"))
        // 当前这句也出自上一首：残留，不显示。
        assertEquals(
            LyricVerdict.OTHER_SONG,
            RearLyricPolicy.musicCardVerdict(true, leftover.copy(text = "第二句"), "com.netease.cloudmusic", "稻香"),
        )
        // 当前这句不在上一首里：新歌推来的单行，退回单行显示。
        assertEquals(
            LyricVerdict.SHOWING,
            RearLyricPolicy.musicCardVerdict(true, leftover.copy(text = "还记得你说家是唯一的城堡"), "com.netease.cloudmusic", "稻香"),
        )
    }

    @Test fun stockCardHidesLastLineOfPreviousSong() {
        val timeline = LyricTimeline.of(listOf(TimedLine("第一句", 0L, 1_000L), TimedLine("第二句", 1_000L, 2_000L)), "晴天")
        val leftover = line.copy(text = "第二句", timeline = timeline)
        assertEquals(LyricVerdict.OTHER_SONG, RearLyricPolicy.verdict(leftover, card.copy(cardTitle = "稻香")))
        assertEquals(LyricVerdict.SHOWING, RearLyricPolicy.verdict(leftover, card.copy(cardTitle = "晴天")))
        // 车载歌词：卡片歌名是这首里的一句，仍是同一首。
        assertEquals(LyricVerdict.SHOWING, RearLyricPolicy.verdict(leftover, card.copy(cardTitle = "第一句")))
        // 没有时间轴和整首歌词时无从判断，照常显示。
        assertEquals(LyricVerdict.SHOWING, RearLyricPolicy.verdict(line, card.copy(cardTitle = "稻香")))
    }

    @Test fun pickLinePrefersCurrentSongOverRicherLeftover() {
        val leftover = line.copy(text = "第二句", document = document)
        val fresh = LyricLineUpdate(LyricSession("com.netease.cloudmusic", "song-2"), "还记得你说家是唯一的城堡", title = "稻香")
        assertEquals(fresh, RearLyricPolicy.pickLine(listOf(leftover, fresh), "com.netease.cloudmusic", "稻香"))
        assertEquals(leftover, RearLyricPolicy.pickLine(listOf(fresh, leftover), "com.netease.cloudmusic", "晴天"))
    }

    @Test fun documentFitsWhenTitlesMatchOrCardShowsALine() {
        assertTrue(RearLyricPolicy.documentFitsTitle(document, "晴天"))
        assertTrue(RearLyricPolicy.documentFitsTitle(document, null))
        assertTrue(RearLyricPolicy.documentFitsTitle(document, " 第二句 "))
        assertFalse(RearLyricPolicy.documentFitsTitle(document, "稻香"))
    }

    @Test fun carLyricTitleIsMaskedInState() {
        val withDocument = line.copy(document = document, timeline = LyricTimeline.of(
            listOf(TimedLine("第一句", 0L, 1_000L), TimedLine("第二句", 1_000L, 2_000L)), "晴天",
        ))
        assertEquals("(lyric line)", RearLyricPolicy.titleForState("第二句", withDocument))
        assertEquals("晴天", RearLyricPolicy.titleForState(" 晴天 ", withDocument))
        assertEquals("none", RearLyricPolicy.titleForState(null, withDocument))
    }
}
