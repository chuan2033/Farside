package hook.HyperBackscreen.lyric

import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.lyric.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import io.github.proify.lyricon.lyric.model.LyricWord as LyriconWord

class LyriconSourceTest {
    private val song = Song(
        id = "song-1",
        name = "晴天",
        artist = "周杰伦",
        duration = 10_000L,
        lyrics = listOf(
            RichLyricLine(
                begin = 0L, end = 2_000L, text = "故事的小黄花",
                words = listOf(LyriconWord(0L, 1_000L, text = "故事"), LyriconWord(1_000L, 2_000L, text = "的小黄花")),
                translation = "little yellow flower", roma = "gu shi",
            ),
            RichLyricLine(begin = 2_000L, end = 4_000L, text = "从出生那年就飘着"),
        ),
    )

    @Test fun songMapsToTimelineAndDocument() {
        val mapped = LyriconSongMapper.map(song)
        val timeline = mapped.timeline!!
        assertEquals(2, timeline.lines.size)
        assertEquals("晴天", timeline.title)
        assertEquals(1, timeline.indexAt(2_500L))
        val document = mapped.document!!
        assertEquals("晴天", document.title)
        assertEquals(2, document.lines.size)
        val first = document.lines[0]
        assertEquals("little yellow flower", first.translation)
        assertEquals("gu shi", first.phonetic)
        assertTrue(first.wordTimed)
        assertEquals(listOf("故事", "的小黄花"), first.words.map { it.text })
    }

    @Test fun songWithoutLyricsMapsToNothing() {
        val mapped = LyriconSongMapper.map(Song(name = "纯音乐", lyrics = null))
        assertNull(mapped.timeline)
        assertNull(mapped.document)
    }

    @Test fun pickPrefersTheCardsAppThenTheRicherLyric() {
        val superLine = LyricLineUpdate(LyricSession("com.salt.music", "a"), "故事的小黄花", source = LyricSourceKind.SUPER_LYRIC)
        val mapped = LyriconSongMapper.map(song)
        val lyriconLine = LyricLineUpdate(
            LyricSession("com.salt.music", "song-1"), null, title = "晴天",
            timeline = mapped.timeline, document = mapped.document, source = LyricSourceKind.LYRICON,
        )
        val other = LyricLineUpdate(LyricSession("com.tencent.qqmusic", "b"), "别的歌", source = LyricSourceKind.SUPER_LYRIC)

        // 两个来源都属于这张卡片：取有逐字整首歌词的那份，不论谁最近收到。
        assertSame(lyriconLine, RearLyricPolicy.pickLine(listOf(superLine, lyriconLine), "com.salt.music", "晴天"))
        // 只有一个属于卡片：用它，即使另一份最近收到。
        assertSame(superLine, RearLyricPolicy.pickLine(listOf(other, superLine), "com.salt.music", "晴天"))
        // 都不属于：返回最近收到的，判定会给出 other_source。
        assertSame(other, RearLyricPolicy.pickLine(listOf(other, superLine), "com.netease.cloudmusic", null))
        assertNull(RearLyricPolicy.pickLine(emptyList(), "com.salt.music", null))
    }

    @Test fun equallyRichLinesKeepTheMostRecent() {
        val newer = LyricLineUpdate(LyricSession("com.salt.music", "a"), "新的一句", source = LyricSourceKind.LYRICON)
        val older = LyricLineUpdate(LyricSession("com.salt.music", "a"), "旧的一句", source = LyricSourceKind.SUPER_LYRIC)
        assertSame(newer, RearLyricPolicy.pickLine(listOf(newer, older), "com.salt.music", null))
    }

    @Test fun lyriconLineShowsThroughTheTimelineOnTheStockCard() {
        val mapped = LyriconSongMapper.map(song)
        val line = LyricLineUpdate(
            LyricSession("com.salt.music", "song-1"), null, title = "晴天",
            timeline = mapped.timeline, document = mapped.document, source = LyricSourceKind.LYRICON,
        )
        val card = LyricCardState(
            enabled = true, cardPackage = "com.salt.music", cardPlaying = true,
            cardVisible = true, launcherResumed = true, inAod = false, cardTitle = "晴天",
        )
        val resolved = RearLyricPolicy.resolveLine(line, 2_500L, "晴天")
        assertEquals("从出生那年就飘着", RearLyricPolicy.lyricToShow(resolved, card))
        assertEquals(LyricVerdict.SHOWING, RearLyricPolicy.musicCardVerdict(true, line, "com.salt.music", "晴天"))
    }
}
