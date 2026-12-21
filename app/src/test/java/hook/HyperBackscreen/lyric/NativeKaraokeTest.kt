package hook.HyperBackscreen.lyric

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class NativeKaraokeTest {
    /** 每个字 100 ms，从 [start] 开始连续排。 */
    private fun timed(text: List<String>, start: Long): List<LyricWord> =
        text.mapIndexed { index, word -> LyricWord(word, start + index * 100L, start + (index + 1) * 100L) }

    private val document = LyricDocument.of(
        listOf(
            RawLyricLine("故事的小黄花", 1_000, 2_000, timed(listOf("故", "事", "的", "小", "黄", "花"), 1_000)),
            RawLyricLine("Hello my world", 3_000, 4_000, timed(listOf("Hello ", "my ", "world"), 3_000)),
            RawLyricLine("没有逐字", 5_000, 6_000),
            RawLyricLine("故事的小黄花", 7_000, 8_000, timed(listOf("故", "事", "的", "小", "黄", "花"), 7_000)),
        ),
        "晴天",
    )!!

    @Test fun matchLinePrefersTheLineAroundPosition() {
        assertSame(document.lines[0], NativeKaraoke.matchLine(document, "故事的小黄花", 1_200))
        // 同样的歌词出现两次：取播放进度附近的那一句。
        assertSame(document.lines[3], NativeKaraoke.matchLine(document, "故事的小黄花", 7_050))
        // 宿主提前换句（进度还在上一句）：下一句也算附近。
        assertSame(document.lines[1], NativeKaraoke.matchLine(document, "Hello my world", 2_950))
    }

    @Test fun matchLineIgnoresWhitespaceDifferences() {
        assertSame(document.lines[1], NativeKaraoke.matchLine(document, "Hello  my\nworld", 3_100))
        assertNull(NativeKaraoke.matchLine(document, "不在歌词里", 3_100))
        assertNull(NativeKaraoke.matchLine(document, "  ", 3_100))
    }

    @Test fun wordsCarryTheirCharacterRangeAndFill() {
        val words = NativeKaraoke.words("故事的小黄花", document.lines[0], 1_250)!!
        assertEquals(6, words.size)
        assertEquals(NativeKaraoke.Word(1, 2, 1f, 100), words[1])
        assertEquals(NativeKaraoke.Word(2, 3, 0.5f, 100), words[2])
        assertEquals(0f, words[3].fill, 0f)
    }

    @Test fun wordsBeforeTheLineAreUnsung() {
        val words = NativeKaraoke.words("故事的小黄花", document.lines[0], 900)!!
        assertEquals(listOf(0f, 0f, 0f, 0f, 0f, 0f), words.map { it.fill })
    }

    @Test fun latinWordsMapOntoDisplayedTextWithoutTrailingSpaces() {
        val words = NativeKaraoke.words("Hello my world", document.lines[1], 3_150)!!
        assertEquals(listOf(0 until 5, 6 until 8, 9 until 14), words.map { it.start until it.end })
        assertEquals(0.5f, words[1].fill, 0.001f)
        // 显示文字换了行：空白不参与对齐。
        val wrapped = NativeKaraoke.words("Hello my\nworld", document.lines[1], 3_150)!!
        assertEquals(listOf(0 until 5, 6 until 8, 9 until 14), wrapped.map { it.start until it.end })
    }

    @Test fun wordsAreNullWithoutWordTiming() {
        assertNull(NativeKaraoke.words("没有逐字", document.lines[2], 5_500))
    }

    @Test fun wordsAreNullWhenDisplayedTextDiffers() {
        val line = document.lines[0]
        assertNull(NativeKaraoke.words("故事的小白花", line, 1_550))
        // 显示的文字比逐字文字多出一截。
        assertNull(NativeKaraoke.words("故事的小黄花开了", line, 1_250))
    }
}
