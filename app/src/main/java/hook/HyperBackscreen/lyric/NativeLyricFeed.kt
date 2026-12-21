package hook.HyperBackscreen.lyric

import java.util.Locale

/**
 * 背屏自带音乐卡片「沉浸式歌词」页的歌词供给：把 SuperLyric / 词幕的整首歌词写成 LRC，交给宿主
 * `MusicControlScreenElement.handleLyric` 用它自己的解析器解析，之后上一句、当前句、下两句和行号都由宿主按播放进度算。
 * 纯逻辑，不依赖 Android，单元测试直接覆盖。
 */
internal object NativeLyricFeed {
    /** 宿主解析出的歌词少于这么多句时当作没有歌词（`MusicControlScreenElement.MIN_VALID_LYRIC_LINES`）。 */
    const val MIN_LINES = 5

    /**
     * 这张卡片现在能交给宿主的整首歌词；不能给返回 null。
     *
     * 开关开着、歌词属于卡片正在播放的 App、有整首歌词、句数够宿主认作歌词、并且是卡片正在播的这首
     * （歌名对不上、卡片歌名也不是其中一句时是上一首残留）。
     */
    fun documentFor(enabled: Boolean, line: LyricLineUpdate?, cardPackage: String?, cardTitle: String?): LyricDocument? {
        if (!enabled || line == null) return null
        if (!RearLyricPolicy.belongsToCard(line, cardPackage, cardTitle)) return null
        val document = line.document ?: return null
        if (document.lines.size < MIN_LINES) return null
        return document.takeIf { RearLyricPolicy.documentFitsTitle(it, cardTitle) }
    }

    /**
     * 卡片正在播放的 App 能不能打开沉浸式歌词页：这个 App 自己推送过整首歌词。只看发布方，不看是不是当前这首，
     * 换歌时新歌词到之前歌词页保持打开（和宿主原生支持的 App 换歌时一样等新歌词）。
     */
    fun appSupported(enabled: Boolean, line: LyricLineUpdate?, cardPackage: String?): Boolean {
        if (!enabled || line == null || line.document == null) return false
        val publisher = line.session.publisher?.takeIf { it.isNotBlank() } ?: return false
        return publisher == cardPackage
    }

    /**
     * 整首歌词写成宿主能解析的 LRC，一句一行，只用原文。[offsetMs] 是按应用设置的歌词偏移（正数让歌词提前），
     * 写成 `[offset:]` 标签，由宿主加到每句的时间上。
     *
     * 宿主解析后对每句调用 `Html.fromHtml`，文字里的 HTML 特殊字符和方括号都写成字符引用：
     * 方括号原样留着会被当成时间标签的边界。
     */
    fun lrc(document: LyricDocument, offsetMs: Int): String = buildString {
        if (offsetMs != 0) append("[offset:").append(-offsetMs).append("]\r\n")
        document.lines.forEach { line ->
            append(timestamp(line.start)).append(escape(line.text)).append("\r\n")
        }
    }

    /** `[分:秒.毫秒]`，分钟不进位到小时（宿主按「最后一段是秒、往前每段乘 60」解析）。 */
    fun timestamp(ms: Long): String {
        val value = ms.coerceAtLeast(0L)
        val minutes = value / 60_000
        val seconds = value % 60_000 / 1_000
        val millis = value % 1_000
        // 固定用 ROOT：有的语言环境格式化出的不是 ASCII 数字，宿主解析不了。
        return String.format(Locale.ROOT, "[%02d:%02d.%03d]", minutes, seconds, millis)
    }

    fun escape(text: String): String = buildString(text.length) {
        text.forEach { char ->
            when (char) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                '[' -> append("&#91;")
                ']' -> append("&#93;")
                else -> append(char)
            }
        }
    }
}
