package hook.HyperBackscreen.lyric

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 背屏实时歌词的纯逻辑：选哪个 SuperLyric 服务、会话匹配、什么时候把歌词写进音乐卡片、文本整形。
 * 不依赖 Android / 宿主类，单元测试直接覆盖。
 */

/**
 * SuperLyric 两代服务名。4.x 优先。
 *
 * - 4.1 Release 只提供 3.x 协议（`super_lyric`）；
 * - 4.2 起两代都提供，并在 system_server 里按调用方裁剪：系统应用（背屏中心）两代都给，第三方应用（模块 App）
 *   只给清单 meta-data `superlyricapi_version_code` 对应的那一代（4.0 库自带 40 → 只有 v4）。
 *   另外 4.2 对没有该 meta-data 的 3.x 接收方只推当前句、不推全量歌词，背屏中心走 3.x 就没有时间轴，所以必须优先 v4。
 */
internal object SuperLyricServices {
    const val V4 = "super_lyric.v4"
    const val LEGACY = "super_lyric"
}

/** 选中的订阅后端。两个后端只能选一个，不能同时注册（v4 拒绝时也不能退到 3.x 重复注册）。 */
internal enum class SuperLyricBackend {
    /** `super_lyric.v4`：用 SuperLyricApi 4.0 的 `SuperLyric.receiver()`。 */
    V4,

    /**
     * `super_lyric`：直连 3.x 冻结 ABI（`ISuperLyricManager.registerReceiver`）。
     * 不能用 4.0 库自带的旧协议适配：它遇到不带全量歌词的 3.x 单行包只生成一帧空 STATE，回调直接丢掉。
     */
    LEGACY,

    /** 两个服务都拿不到：SuperLyric 没装、没启用，或 system 作用域没生效 / 更新后还没重启。 */
    NONE;

    companion object {
        /** [lookup] 按服务名查 Binder（`ServiceManager.getService`），查不到返回 null。 */
        fun select(lookup: (String) -> Any?): SuperLyricBackend = when {
            runCatching { lookup(SuperLyricServices.V4) }.getOrNull() != null -> V4
            runCatching { lookup(SuperLyricServices.LEGACY) }.getOrNull() != null -> LEGACY
            else -> NONE
        }
    }
}

/** 一段歌词会话：发布方包名 + 歌词 id，两者都可能缺失。 */
internal data class LyricSession(
    val publisher: String?,
    val lyricId: String?,
) {
    /**
     * 收到 Stop 时是否结束这段会话。缺失的标识当作「未知」，而不是「去停掉另一段已知会话」：
     * 发布方都已知且不同 → 不是我；id 都已知且不同 → 不是我；其余都算。
     */
    fun acceptsStop(stop: LyricSession): Boolean {
        val mine = publisher?.takeIf { it.isNotBlank() }
        val theirs = stop.publisher?.takeIf { it.isNotBlank() }
        if (mine != null && theirs != null && mine != theirs) return false
        val myId = lyricId?.takeIf { it.isNotBlank() }
        val theirId = stop.lyricId?.takeIf { it.isNotBlank() }
        return myId == null || theirId == null || myId == theirId
    }
}

/** 带时间戳的一句歌词（毫秒）。 */
internal data class TimedLine(val text: String?, val start: Long, val end: Long)

/**
 * 一首歌的完整时间轴。SuperLyric 发布方有时只推一次全量歌词、之后不再逐句推送（例如 QQ 音乐冷启动后的
 * 第一首），这时背屏按播放进度自己从时间轴里取当前句，和状态栏歌词的本地时间轴一致。
 */
internal class LyricTimeline private constructor(
    val lines: List<TimedLine>,
    /** 全量歌词所属的歌名；和卡片正在播的歌名都已知且不同时不用这条时间轴（防止上一首残留）。 */
    val title: String?,
) {
    /** [position] 时正在唱的那一句的下标；还没到第一句返回 -1。 */
    fun indexAt(position: Long): Int {
        var low = 0
        var high = lines.size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].start <= position) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return found
    }

    private val texts: Set<String> by lazy {
        lines.mapNotNullTo(HashSet()) { it.text?.trim()?.takeIf { text -> text.isNotEmpty() } }
    }

    /** 时间轴里有没有这一句（去掉首尾空白比较）。 */
    fun containsLine(text: String): Boolean = text.trim() in texts

    /** [position] 之后下一句开始的时间；已经是最后一句返回 null。 */
    fun nextStartAfter(position: Long): Long? = lines.getOrNull(indexAt(position) + 1)?.start

    companion object {
        /** 时间戳不可用（少于两句、全部同一时刻）时返回 null，只能依赖逐句推送。 */
        fun of(raw: List<TimedLine>?, title: String?): LyricTimeline? {
            if (raw == null) return null
            val lines = raw.filter { it.start >= 0 }.sortedBy { it.start }
            if (lines.size < 2 || lines.first().start == lines.last().start) return null
            return LyricTimeline(lines, title?.trim()?.takeIf { it.isNotEmpty() })
        }
    }
}

/**
 * 播放进度快照：[position] 是 [elapsedAt]（`SystemClock.elapsedRealtime()` 时钟）那一刻的进度，按 [speed] 外推。
 * 两个来源：卡片的 MediaController（PlaybackState.lastPositionUpdateTime），以及 v4 帧（收到帧的时刻）。
 */
internal data class ProgressAnchor(
    val position: Long,
    val speed: Float,
    val elapsedAt: Long,
    /** 只有明确在播放（PLAYING）时才外推；暂停 / 缓冲 / 未知都停在快照位置。 */
    val playing: Boolean,
) {
    fun positionAt(now: Long): Long {
        if (!playing) return position
        // v4 约定 speed <= 0 表示冻结或未知；已经确定在播放，未知按 1 倍速。
        val rate = if (speed > 0f) speed else 1f
        val elapsed = (now - elapsedAt).coerceAtLeast(0L)
        return position + (elapsed * rate).toLong()
    }

    companion object {
        /**
         * 取更新的那份快照。切歌时 SuperLyric 先推新歌的全量歌词，卡片的 MediaController 进度还停在上一首末尾，
         * 用旧进度在新歌时间轴上取句会闪一句错的；v4 帧的快照更新，用它。
         */
        fun freshest(a: ProgressAnchor?, b: ProgressAnchor?): ProgressAnchor? = when {
            a == null -> b
            b == null -> a
            b.elapsedAt > a.elapsedAt -> b
            else -> a
        }
    }
}

/** 最近一次收到的歌词行。[paused] 只有 v4 服务端能给（3.x 没有暂停信号，以卡片自己的播放状态为准）。 */
internal data class LyricLineUpdate(
    val session: LyricSession,
    val text: String?,
    val paused: Boolean = false,
    /**
     * 歌名。主动拉取（getLatestLyric）得到的歌词不带发布方包名，只能靠歌名和卡片当前播放的歌对上。
     */
    val title: String? = null,
    /** 这段会话的完整时间轴（拿到过全量歌词才有）。 */
    val timeline: LyricTimeline? = null,
    /** v4 帧里的进度快照；3.x 没有。 */
    val anchor: ProgressAnchor? = null,
    /** 带逐字时间、翻译、音译的完整歌词（拿到过全量歌词才有），Farside 音乐卡片用。 */
    val document: LyricDocument? = null,
    /** 来自哪个来源，由 RearLyricHost 收到时填上，写进运行状态日志。 */
    val source: LyricSourceKind? = null,
)

/** 宿主 updateAlbum 的三个参数。 */
internal data class AlbumText(val title: String?, val artist: String?, val album: String?)

/** 一张音乐卡片此刻的状态，加上背屏桌面 / 息屏这两个全局状态。 */
internal data class LyricCardState(
    val enabled: Boolean,
    val cardPackage: String?,
    val cardPlaying: Boolean,
    val cardVisible: Boolean,
    val launcherResumed: Boolean,
    val inAod: Boolean,
    /** 卡片当前播放的歌名（MediaMetadata 的 title），用于核对主动拉取的歌词。 */
    val cardTitle: String? = null,
    /** 「息屏时也显示歌词」：AOD 下不看卡片可见性 / 背屏桌面前台（AOD 时卡片根是暂停的）。 */
    val showInAod: Boolean = false,
)

/** 背屏歌词的来源。订阅哪几个由 [LyricSourceMode] 决定，订阅了两个时按卡片正在播放的 App 挑一份用（见 [RearLyricPolicy.pickLine]）。 */
internal enum class LyricSourceKind(val stateName: String) {
    SUPER_LYRIC("superlyric"),
    LYRICON("lyricon"),
}

/**
 * 歌词来源选项，[prefValue] 存进偏好。AUTO 两家都订阅，由 [RearLyricPolicy.pickLine] 按卡片 App 和内容完整程度挑选；
 * 另外两项只订阅一家。
 */
@Serializable
internal enum class LyricSourceMode(val prefValue: String) {
    @SerialName("auto") AUTO("auto"),
    @SerialName("superlyric") SUPER_LYRIC("superlyric"),
    @SerialName("lyricon") LYRICON("lyricon");

    fun allows(kind: LyricSourceKind): Boolean = when (this) {
        AUTO -> true
        SUPER_LYRIC -> kind == LyricSourceKind.SUPER_LYRIC
        LYRICON -> kind == LyricSourceKind.LYRICON
    }

    companion object {
        /** 未知值（手改的备份、旧版本没写过）按 AUTO 处理。 */
        @JvmStatic
        fun fromPref(value: String?): LyricSourceMode = entries.firstOrNull { it.prefValue == value } ?: AUTO
    }
}

/** 歌词显不显示的判定结果，按检查顺序排列；[stateName] 写进运行状态日志。 */
internal enum class LyricVerdict(val stateName: String) {
    SHOWING("showing"),
    /** 歌词开关关着。 */
    DISABLED("disabled"),
    /** 还没收到 SuperLyric 的歌词（没装、没订阅上，或播放器没推送）。 */
    NO_LYRIC("no_lyric"),
    /** 收到了歌词，但当前这句是空的。 */
    EMPTY_LINE("empty_line"),
    /** 歌词来自别的 App，或者没带发布方、歌名也和卡片对不上。 */
    OTHER_SOURCE("other_source"),
    /** 歌词属于另一首歌（上一首残留），见 [RearLyricPolicy.isOtherSong]。 */
    OTHER_SONG("other_song"),
    NOT_PLAYING("not_playing"),
    /** 息屏中，「息屏时也显示歌词」没开。 */
    AOD_OFF("aod_off"),
    CARD_HIDDEN("card_hidden"),
    LAUNCHER_BACKGROUND("launcher_background"),
}

internal object RearLyricPolicy {
    /** 按播放进度取句时提前量：进度来自 MediaSession 外推，略早一点切句，避免逐句推送先到后又被时间轴拉回上一句。 */
    const val TIMELINE_LEAD_MS = 150L

    /**
     * 有可用时间轴和播放进度时，用时间轴里 [position] 处的那一句替换推送来的文本；
     * 否则原样返回（只能靠逐句推送）。还没到第一句时文本为 null（显示原歌手名）。
     */
    fun resolveLine(line: LyricLineUpdate, position: Long?, cardTitle: String?): LyricLineUpdate {
        val timeline = usableTimeline(line, position, cardTitle) ?: return line
        val index = timeline.indexAt(position!! + TIMELINE_LEAD_MS)
        val text = timeline.lines.getOrNull(index)?.text
        // 时间轴已经和卡片核对过是同一首：歌名对齐卡片，主动拉取（不带发布方）的歌词才能通过歌名核对。
        val title = cardTitle?.trim()?.takeIf { it.isNotEmpty() } ?: line.title ?: timeline.title
        return line.copy(text = text, title = title)
    }

    /**
     * 下一次需要按时间轴重新取句的延迟（毫秒，按播放速度换算）；不需要时间轴驱动时返回 null。
     * 最长 [maxDelay]：拖动进度条不一定有回调，定期按进度校正。
     */
    fun nextTimelineDelay(
        line: LyricLineUpdate,
        position: Long?,
        speed: Float,
        cardTitle: String?,
        maxDelay: Long,
    ): Long? {
        val timeline = usableTimeline(line, position, cardTitle) ?: return null
        val lead = position!! + TIMELINE_LEAD_MS
        val next = timeline.nextStartAfter(lead) ?: return maxDelay
        val rate = if (speed > 0f) speed else 1f
        return ((next - lead) / rate).toLong().coerceIn(16L, maxDelay)
    }

    private fun usableTimeline(line: LyricLineUpdate, position: Long?, cardTitle: String?): LyricTimeline? {
        val timeline = line.timeline ?: return null
        if (position == null || position < 0) return null
        // 开了「车载 / 蓝牙歌词」时播放器把当前句写进元数据标题：标题是这首歌里的一句也算同一首。
        return timeline.takeIf { timelineFitsTitle(it, cardTitle) }
    }

    /**
     * 这张卡片现在该显示的歌词；返回 null 表示恢复原来的歌手名。
     *
     * 全部条件同时成立才显示：开关开着、有歌词行、歌词来源与卡片当前播放的是同一个 App
     * （防止 A 的歌词出现在 B 的卡片上）、正在播放、卡片可见、背屏桌面在前台、不在息屏。
     */
    fun lyricToShow(line: LyricLineUpdate?, card: LyricCardState): String? =
        if (verdict(line, card) == LyricVerdict.SHOWING) normalize(line?.text) else null

    /** [lyricToShow] 的判定结果；不显示时给出第一个不满足的条件，写进运行状态日志。 */
    fun verdict(line: LyricLineUpdate?, card: LyricCardState): LyricVerdict = when {
        !card.enabled -> LyricVerdict.DISABLED
        line == null -> LyricVerdict.NO_LYRIC
        normalize(line.text) == null -> LyricVerdict.EMPTY_LINE
        !belongsToCard(line, card.cardPackage, card.cardTitle) -> LyricVerdict.OTHER_SOURCE
        isOtherSong(line, card.cardTitle) -> LyricVerdict.OTHER_SONG
        !card.cardPlaying || line.paused -> LyricVerdict.NOT_PLAYING
        card.inAod -> if (card.showInAod) LyricVerdict.SHOWING else LyricVerdict.AOD_OFF
        !card.cardVisible -> LyricVerdict.CARD_HIDDEN
        !card.launcherResumed -> LyricVerdict.LAUNCHER_BACKGROUND
        else -> LyricVerdict.SHOWING
    }

    /**
     * Farside 音乐卡片能不能用这份歌词：开关、有没有歌词、是不是卡片正在播的 App 的。
     * 播放、可见、息屏这些由卡片自己处理，这里不看。
     */
    fun musicCardVerdict(enabled: Boolean, line: LyricLineUpdate?, cardPackage: String?, cardTitle: String?): LyricVerdict =
        when {
            !enabled -> LyricVerdict.DISABLED
            line == null -> LyricVerdict.NO_LYRIC
            !belongsToCard(line, cardPackage, cardTitle) -> LyricVerdict.OTHER_SOURCE
            isOtherSong(line, cardTitle) -> LyricVerdict.OTHER_SONG
            line.document == null && normalize(line.text) == null -> LyricVerdict.EMPTY_LINE
            else -> LyricVerdict.SHOWING
        }

    /**
     * 这份歌词是上一首的残留：整首歌词（没有时看时间轴）的歌名和卡片正在播的对不上，当前这句也出自那一首，
     * 或者没有当前这句。新歌没有歌词时播放器不会再推送，各来源最近的一份就停在上一首的最后一句。
     * 当前这句不在那首里时它是新歌推来的，不算残留。
     */
    fun isOtherSong(line: LyricLineUpdate, cardTitle: String?): Boolean {
        val text = line.text?.trim()?.takeIf { it.isNotEmpty() }
        val document = line.document
        if (document != null) {
            if (documentFitsTitle(document, cardTitle)) return false
            return text == null || document.containsLine(text)
        }
        val timeline = line.timeline ?: return false
        if (timelineFitsTitle(timeline, cardTitle)) return false
        return text == null || timeline.containsLine(text)
    }

    private fun timelineFitsTitle(timeline: LyricTimeline, cardTitle: String?): Boolean {
        val mine = timeline.title
        val theirs = cardTitle?.trim()?.takeIf { it.isNotEmpty() }
        return mine == null || theirs == null || mine == theirs || timeline.containsLine(theirs)
    }

    /**
     * 完整歌词是不是卡片正在播的这首：两边歌名都已知且不同、卡片歌名也不是其中一句（车载歌词）时不是。
     */
    fun documentFitsTitle(document: LyricDocument, cardTitle: String?): Boolean {
        if (document.lines.isEmpty()) return false
        val mine = document.title
        val theirs = cardTitle?.trim()?.takeIf { it.isNotEmpty() }
        return mine == null || theirs == null || mine == theirs || document.containsLine(theirs)
    }

    /**
     * 从各来源最近一次的歌词里挑出给这张卡片用的那份。[candidates] 按收到的先后排列，最近的在前。
     *
     * 属于卡片正在播放的 App 的优先；其中不是上一首残留的（[isOtherSong]）优先，再按内容取最完整的
     * （有逐字时间的整首歌词 > 整首歌词 > 时间轴 > 单行），一样完整时取最近收到的。
     * 都不属于这张卡片时返回最近收到的那份，判定结果会是 [LyricVerdict.OTHER_SOURCE]。
     * [source] 是这个 App 指定的来源（见 [LyricAppSetting]），只在它允许的来源里挑。
     */
    fun pickLine(
        candidates: List<LyricLineUpdate>,
        cardPackage: String?,
        cardTitle: String?,
        source: LyricSourceMode = LyricSourceMode.AUTO,
    ): LyricLineUpdate? {
        val allowed = candidates.filter { line -> line.source?.let(source::allows) ?: true }
        val mine = allowed.filter { belongsToCard(it, cardPackage, cardTitle) }
        if (mine.isEmpty()) return allowed.firstOrNull()
        // maxWithOrNull 在一样大时保留先出现的，也就是最近收到的。
        return mine.maxWithOrNull(
            compareBy<LyricLineUpdate> { !isOtherSong(it, cardTitle) }.thenBy(::richness),
        )
    }

    private fun richness(line: LyricLineUpdate): Int = when {
        line.document?.hasWordTiming == true -> 3
        line.document != null -> 2
        line.timeline != null -> 1
        else -> 0
    }

    /**
     * 歌词是不是卡片正在播放的那个 App 的：有发布方包名时按包名比较；主动拉取的「当前这一句」没有发布方，
     * 歌名和卡片正在播的歌一致才算（防止 A 的歌词出现在 B 的卡片上）。
     */
    fun belongsToCard(line: LyricLineUpdate, cardPackage: String?, cardTitle: String?): Boolean {
        val publisher = line.session.publisher?.takeIf { it.isNotBlank() }
        if (publisher != null) return publisher == cardPackage
        val title = line.title?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return title == cardTitle?.trim()
    }

    /** [title] 是不是当前这首里的一句歌词（时间轴里有，或等于最近推送的那一句）。 */
    fun isLyricTitle(title: String?, line: LyricLineUpdate?): Boolean {
        val shown = title?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (line == null) return false
        return line.timeline?.containsLine(shown) == true || normalize(line.text) == shown
    }

    /**
     * 写进运行状态日志的歌名：车载歌词模式下歌名是当前这句歌词，每换一句都会变，记成 `(lyric line)`；
     * 没有歌名记成 `none`。
     */
    fun titleForState(title: String?, line: LyricLineUpdate?): String = when {
        title.isNullOrBlank() -> "none"
        isLyricTitle(title, line) -> "(lyric line)"
        else -> title.trim()
    }

    /**
     * [album] 的标题能不能当作真实歌名记下来：不是歌词；手上还没有歌词可比时，只认车载格式里
     * 歌手字段以「标题-」开头的（这时标题就是歌名）。
     */
    fun isTrustedTitle(album: AlbumText, line: LyricLineUpdate?): Boolean {
        val title = album.title?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (isLyricTitle(title, line)) return false
        if (line != null) return true
        val artist = album.artist?.trim() ?: return false
        return artist.startsWith("$title-") || artist.startsWith("$title - ")
    }

    /**
     * 播放器开了「车载 / 蓝牙歌词」时把元数据改成 标题=当前这句、歌手=「歌名-歌手」，背屏卡片就会
     * 歌名行显示歌词、和歌手行的歌词重复。标题是当前这首里的一句时，从「歌名-歌手」拆回歌名和歌手，
     * 返回改写后的参数；不是这种情况、或拆不出来时返回 null（原样交给宿主）。
     *
     * 歌名里也可能有「-」，所以先用候选歌名去对前缀：[knownTitle]（同一首歌里宿主最近一次收到的
     * 「不是歌词」的标题）、SuperLyric 给的歌名（服务端会用元数据标题覆盖，车载模式下常常也是歌词，
     * 所以同样要先排除歌词）。都对不上时，只有恰好一个「-」才直接拆。
     *
     * [line] 必须来自卡片正在播放的 App（[cardPackage]），否则不改。
     */
    fun restoreCarLyricAlbum(
        album: AlbumText,
        line: LyricLineUpdate?,
        cardPackage: String?,
        knownTitle: String?,
    ): AlbumText? {
        if (line == null) return null
        val publisher = line.session.publisher?.takeIf { it.isNotBlank() }
        if (publisher != null && publisher != cardPackage) return null
        if (!isLyricTitle(album.title, line)) return null
        val combined = album.artist?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val candidates = listOfNotNull(knownTitle, line.timeline?.title, line.title)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !isLyricTitle(it, line) }
            .distinct()
        for (title in candidates) {
            for (separator in CAR_SEPARATORS) {
                if (!combined.startsWith(title + separator)) continue
                val artist = combined.removePrefix(title + separator).trim()
                if (artist.isNotEmpty()) return AlbumText(title, artist, album.album)
            }
        }
        val parts = combined.split('-')
        if (parts.size == 2 && parts.all { it.isNotBlank() }) {
            return AlbumText(parts[0].trim(), parts[1].trim(), album.album)
        }
        return null
    }

    private val CAR_SEPARATORS = listOf("-", " - ")

    /**
     * 显示歌词时歌手行的文字：「歌名 - 歌手」。歌名本身是歌词（车载歌词没能换回真实歌名）时，
     * 播放器给的歌手字段已经是「歌名-歌手」，原样用。
     */
    fun songLine(title: String?, artist: String?, line: LyricLineUpdate?): String {
        val song = title?.trim()?.takeIf { it.isNotEmpty() && !isLyricTitle(it, line) }
        val singer = artist?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            song == null -> singer.orEmpty()
            singer == null -> song
            else -> "$song - $singer"
        }
    }

    /**
     * 歌手行只有一行：统一换行符后取第一行（有的发布方把翻译拼在第二行），去掉首尾空白，空串当没有。
     */
    fun normalize(raw: String?): String? {
        if (raw == null) return null
        val firstLine = raw.replace("\r\n", "\n").replace('\r', '\n')
            .split('\n')
            .firstOrNull { it.isNotBlank() }
            ?: return null
        return firstLine.trim().takeIf { it.isNotEmpty() }
    }
}
