package hook.HyperBackscreen.lyric

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeLyricFeedTest {
    private val player = "com.salt.music"

    private fun document(title: String? = "晴天", count: Int = 6): LyricDocument =
        LyricDocument.of((0 until count).map { RawLyricLine("第${it}句", it * 4_000L, it * 4_000L + 3_000L) }, title)!!

    private fun update(publisher: String? = player, document: LyricDocument? = document(), text: String? = "第1句") =
        LyricLineUpdate(LyricSession(publisher, "id"), text, title = "晴天", document = document)

    @Test fun timestampUsesMinutesSecondsAndMillis() {
        assertEquals("[00:00.000]", NativeLyricFeed.timestamp(0))
        assertEquals("[01:02.345]", NativeLyricFeed.timestamp(62_345))
        // 一小时以上分钟数继续累加，宿主按「最后一段是秒，往前每段乘 60」解析。
        assertEquals("[62:05.042]", NativeLyricFeed.timestamp(3_725_042))
        assertEquals("[00:00.000]", NativeLyricFeed.timestamp(-20))
    }

    @Test fun escapeEncodesHtmlAndBrackets() {
        assertEquals("a&amp;b &lt;3 &gt; &quot;x&quot; it&#39;s &#91;Live&#93;", NativeLyricFeed.escape("a&b <3 > \"x\" it's [Live]"))
        assertEquals("你好 world", NativeLyricFeed.escape("你好 world"))
    }

    @Test fun lrcHasOneTimedLinePerLyricLine() {
        val lrc = NativeLyricFeed.lrc(document(count = 2), 0)
        assertEquals("[00:00.000]第0句\r\n[00:04.000]第1句\r\n", lrc)
    }

    @Test fun lrcWritesOffsetSoPositiveOffsetShowsLyricsEarlier() {
        // 宿主把 offset 加到每句的时间上：歌词提前 300 ms 就是 offset -300。
        assertTrue(NativeLyricFeed.lrc(document(count = 1), 300).startsWith("[offset:-300]\r\n[00:00.000]"))
        assertTrue(NativeLyricFeed.lrc(document(count = 1), -500).startsWith("[offset:500]\r\n"))
    }

    @Test fun lrcEscapesLineText() {
        val doc = LyricDocument.of(listOf(RawLyricLine("[Intro] <3", 1_000, 2_000)), null)!!
        assertEquals("[00:01.000]&#91;Intro&#93; &lt;3\r\n", NativeLyricFeed.lrc(doc, 0))
    }

    @Test fun documentIsFedForTheCardAppAndSong() {
        val line = update()
        assertSame(line.document, NativeLyricFeed.documentFor(true, line, player, "晴天"))
        // 卡片歌名未知时不拦。
        assertNotNull(NativeLyricFeed.documentFor(true, line, player, null))
    }

    @Test fun documentIsNotFedWhenDisabledOrMissing() {
        assertNull(NativeLyricFeed.documentFor(false, update(), player, "晴天"))
        assertNull(NativeLyricFeed.documentFor(true, null, player, "晴天"))
        assertNull(NativeLyricFeed.documentFor(true, update(document = null), player, "晴天"))
    }

    @Test fun documentFromAnotherAppIsNotFed() {
        assertNull(NativeLyricFeed.documentFor(true, update(publisher = "com.other"), player, "晴天"))
    }

    @Test fun documentWithTooFewLinesIsNotFed() {
        assertNull(NativeLyricFeed.documentFor(true, update(document = document(count = 4)), player, "晴天"))
        assertNotNull(NativeLyricFeed.documentFor(true, update(document = document(count = 5)), player, "晴天"))
    }

    @Test fun documentOfThePreviousSongIsNotFed() {
        assertNull(NativeLyricFeed.documentFor(true, update(), player, "七里香"))
    }

    @Test fun carLyricTitleStillMatchesTheDocument() {
        // 播放器开了车载歌词：元数据标题是当前这句。
        assertNotNull(NativeLyricFeed.documentFor(true, update(), player, "第3句"))
    }

    @Test fun appIsSupportedOnceItPublishedAWholeLyric() {
        assertTrue(NativeLyricFeed.appSupported(true, update(), player))
        // 换歌后新歌词还没到：上一首的整首歌词仍来自这个 App，歌词页保持。
        assertTrue(NativeLyricFeed.appSupported(true, update(text = null), player))
    }

    @Test fun appIsNotSupportedWithoutWholeLyricOrFromAnotherApp() {
        assertFalse(NativeLyricFeed.appSupported(false, update(), player))
        assertFalse(NativeLyricFeed.appSupported(true, null, player))
        assertFalse(NativeLyricFeed.appSupported(true, update(document = null), player))
        assertFalse(NativeLyricFeed.appSupported(true, update(publisher = "com.other"), player))
        // 主动拉取的歌词没有发布方，不能确定是哪个 App 的。
        assertFalse(NativeLyricFeed.appSupported(true, update(publisher = null), player))
        assertFalse(NativeLyricFeed.appSupported(true, update(), null))
    }
}
