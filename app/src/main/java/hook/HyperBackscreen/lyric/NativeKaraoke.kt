package hook.HyperBackscreen.lyric

/**
 * 沉浸式歌词页当前句的逐字进度：把整首歌词（SuperLyric / 词幕）里这一句的逐字时间对到宿主显示的文字上，
 * 算出唱到了第几个字。纯逻辑，不依赖 Android，单元测试直接覆盖。
 *
 * 宿主显示的文字经过 `Html.fromHtml`（连续空白合成一个）和去首尾空白，所以按非空白字符逐个对齐，空白不参与比较。
 */
internal object NativeKaraoke {
    /** 在 [position] 附近找文字和 [displayed] 一样的那一句；找不到返回 null。 */
    fun matchLine(document: LyricDocument, displayed: String, position: Long): LyricLine? {
        val key = compact(displayed)
        if (key.isEmpty()) return null
        val around = document.indexAt(position)
        // 换句动画期间显示的可能是前后一句，先看附近，再整首找。
        for (index in listOf(around, around + 1, around - 1)) {
            val line = document.lines.getOrNull(index) ?: continue
            if (compact(line.text) == key) return line
        }
        return document.lines.firstOrNull { compact(it.text) == key }
    }

    /** 显示文字里的一个字：字符下标范围 [start, end)，[position] 时唱过的比例和这个字的时长。 */
    data class Word(val start: Int, val end: Int, val fill: Float, val duration: Long)

    /**
     * [position] 时 [displayed] 里每个字（全是空白的字跳过）唱到了多少。
     * 这一句没有逐字时间、或者逐字文字和显示的对不上时返回 null（按宿主原样画）。
     */
    fun words(displayed: String, line: LyricLine, position: Long): List<Word>? {
        if (!line.wordTimed || line.words.isEmpty()) return null
        val spans = spans(displayed, line.words) ?: return null
        return line.words.mapIndexedNotNull { index, word ->
            spans[index]?.let { Word(it.first, it.last + 1, word.fill(position), word.duration) }
        }
    }

    /**
     * 每个字在 [displayed] 里占的字符下标范围（全是空白的字为 null）。
     * 逐字文字和显示文字去掉空白后不完全一样时返回 null。
     */
    private fun spans(displayed: String, words: List<LyricWord>): List<IntRange?>? {
        var cursor = 0
        val spans = words.map { word ->
            var start = -1
            var end = -1
            for (char in word.text) {
                if (char.isWhitespace()) continue
                while (cursor < displayed.length && displayed[cursor].isWhitespace()) cursor++
                if (cursor >= displayed.length || displayed[cursor] != char) return null
                if (start < 0) start = cursor
                end = cursor
                cursor++
            }
            if (start < 0) null else start..end
        }
        while (cursor < displayed.length && displayed[cursor].isWhitespace()) cursor++
        return if (cursor < displayed.length) null else spans
    }

    /** 去掉全部空白后的文字，用来比较两句是不是同一句。 */
    private fun compact(text: String): String = text.filterNot { it.isWhitespace() }
}
