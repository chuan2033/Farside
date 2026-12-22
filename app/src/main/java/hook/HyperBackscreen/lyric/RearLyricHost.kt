package hook.HyperBackscreen.lyric

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaMetadata
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import hook.HyperBackscreen.bridge.PrefsBridge
import hook.HyperBackscreen.common.BackgroundTasks
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.common.RuntimeStateReporter
import hook.HyperBackscreen.rearmusic.RearMusicCardHost
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap

/**
 * 背屏实时歌词（方案 B1）：把 SuperLyric 的当前歌词行写进背屏音乐卡片的歌名行，歌手行改成「歌名 - 歌手」
 * （和播放器「车载 / 蓝牙歌词」同一种排版）。
 *
 * - 只改背屏自带的音乐卡片（卡片 XML 里有 `album_artist_text`），其余 MusicControl（用户主题里的）
 *   只写 `music_control.lyric_current`，让本来就引用歌词变量的主题也能显示；
 * - 有整首歌词、元数据里又没有宿主能用的歌词时，把整首歌词写成 LRC 交给宿主解析（[lyricMetadata]），
 *   上一句、当前句、后两句和行号由宿主按进度更新，模板的沉浸式歌词页和引用歌词变量的主题都能用；
 * - 自带卡片的模板有沉浸式歌词页（[NativeLyricTemplate]）并且这个 App 能进歌词页时，歌词由歌词页显示，
 *   不改歌名行和歌手行（模板按歌名行判断换歌）；
 * - 条件不满足（见 [RearLyricPolicy.lyricToShow]）时恢复原歌名和歌手名；
 * - 所有 MAML 变量写入和 requestUpdate 都在背屏中心主线程做；SuperLyric 回调在 Binder 线程，先切回来；
 * - 注册 / 注销订阅（Binder 调用）放到后台线程；
 * - 开关和歌词来源选项由模块 App 发签名权限广播 [Constants.ACTION_SYNC_REAR_LYRIC] 通知，不用重启背屏中心。
 *
 * 任何反射失败都只让歌词不显示，不抛给宿主。
 */
internal object RearLyricHost {
    private const val TAG = Constants.LOG_TAG
    private const val MUSIC_CONTROL_CLASS = "com.miui.maml.elements.MusicControlScreenElement"
    private const val LYRIC_PARSER_CLASS = "com.miui.maml.music.MusicLyricParser"
    /** 宿主读歌词的元数据键（`MusicControlScreenElement.METADATA_KEY_LYRIC`）。 */
    private const val METADATA_KEY_LYRIC = "android.media.metadata.LYRIC"

    /**
     * 一张音乐卡片的附加状态。不能引用卡片本身（WeakHashMap 的值强引用键会导致泄漏）。
     * [nativePage]：卡片模板有沉浸式歌词页（已由 [NativeLyricTemplate] 打过补丁）。
     */
    private class Card(val stock: Boolean, val nativePage: Boolean) {
        /** 宿主最近一次 updateAlbum 写入的歌名 / 歌手名（车载歌词已换回真实值）；恢复时用。 */
        var originalTitle: String? = null
        var originalArtist: String? = null
        /** 当前写在歌名行上的歌词；null 表示歌名行和歌手行都是原样。 */
        var showing: String? = null
        /** 是否由我们写过 lyric_current（没有原生歌词时才写，恢复时清空）。 */
        var wroteLyricVar = false
        /** 调试日志去重：只在判定结果变化时记一条。 */
        var lastTrace: String? = null
        /** 宿主最近一次收到的「不是歌词」的歌名，以及当时的媒体时长（同一首才用）。见 [rewriteAlbum]。 */
        var knownTitle: String? = null
        var knownDuration: Long = -1L
        var lastRestoredTitle: String? = null

        // ---- 交给宿主解析的整首歌词（见 [lyricMetadata]），只在主线程读写 ----
        /** 宿主现在用的是我们给的这份 LRC；null 表示宿主用的是元数据里原有的（或没有歌词）。 */
        var fedLrc: String? = null
        var fedLines = 0
        var fedSource: LyricSourceKind? = null
        /** LRC 按（整首歌词对象, 偏移）缓存，同一首每次都是同一个字符串。 */
        var lrcDocument: LyricDocument? = null
        var lrcOffset = 0
        var lrcText: String? = null
        /** 元数据里原有的歌词文本，以及宿主能不能把它解析成歌词。 */
        var hostRaw: String? = null
        var hostRawChecked = false
        var hostHasLyric = false
        /** 最近一次替换出的元数据，按（原元数据对象, LRC）缓存。 */
        var replacementSource: MediaMetadata? = null
        var replacementLrc: String? = null
        var replacement: MediaMetadata? = null

        // ---- 歌词页当前句的逐字高亮（见 [beginKaraoke]），只在主线程读写 ----
        /** 模板里的当前句 Text 元素。 */
        var karaokeText: WeakReference<Any>? = null
        var karaoke: KaraokeSource? = null
        /** 调试日志：上一次记录逐字高亮的那一句的开始时间。 */
        var karaokeLogged: Long? = null
        var karaokeFrames = 0
    }

    /**
     * 一张卡片逐字高亮要用的整首歌词和进度。歌词、播放状态变化时更新，绘制时只按 [anchor] 外推进度。
     * [appOffsetMs] 是这个 App 的歌词偏移；[hostOffsetMs] 是模板的 `lyricOffset`，宿主换句时提前这么多，
     * 只在认句子时加上（和宿主显示的那一句一致），算唱到哪个字时不加。
     */
    private data class KaraokeSource(
        val document: LyricDocument,
        val appOffsetMs: Long,
        val hostOffsetMs: Long,
        val anchor: ProgressAnchor?,
        /** [anchor] 取到的时刻（uptimeMillis）。 */
        val anchorAt: Long,
    )

    /** 一帧逐字高亮：当前句的排版、位置和这一帧每个字唱到了多少。 */
    private class KaraokeFrame(
        val layout: android.text.Layout,
        val left: Float,
        val top: Float,
        val words: List<NativeKaraoke.Word>,
        val playing: Boolean,
        val aod: Boolean,
    )

    /** 歌词页当前句的 Text 元素和它所属的音乐卡片；绘制 Hook 按它挑出要处理的元素。 */
    private class KaraokeTarget(val text: WeakReference<Any>, val music: WeakReference<Any>)

    @Volatile private var karaokeTargets: List<KaraokeTarget> = emptyList()
    /** 已经请求了逐字高亮的下一帧（主线程读写）。 */
    private var karaokeFramePending = false
    private var textMembers: TextMembers? = null
    private var textMembersFailed = false

    /** 按时间轴驱动时最长多久按进度校正一次（拖动进度条不一定有回调）。 */
    private const val TIMELINE_MAX_DELAY_MS = 1500L
    /** 写回歌手名后等多久再把 enterAod 交给卡片：等歌手行按新文字重新测宽（AOD 动画按它算居中位置）。 */
    private const val ENTER_AOD_DEFER_MS = 80L
    /** 退出 AOD 后歌手行要先播完回位动画（约 0.5s），期间不写歌词，否则歌词按歌手名的居中位置滑回来。 */
    private const val EXIT_AOD_HOLD_MS = 700L
    /** 逐字高亮播放中多久重新取一次进度快照。 */
    private const val KARAOKE_ANCHOR_REFRESH_MS = 1000L
    // 逐字效果和 Farside 音乐卡片一致（RearMusicCardView.drawLineAt）：唱过的部分提亮，唱的时候字往上浮，
    // 一秒以上的长音唱的时候略微放大并发光。长度都按字号的比例。
    /** 唱过的部分在宿主歌词颜色上往白色靠近的比例。 */
    private const val KARAOKE_SUNG_LIGHTEN = 0.6f
    /** 唱到的位置之前渐变的宽度；唱到的位置之后不提亮。 */
    private const val KARAOKE_SOFT_EDGE = 0.35f
    /** 唱完的字往上浮的高度（Farside 音乐卡片 5 / 50）。 */
    private const val KARAOKE_LIFT = 0.1f
    private const val KARAOKE_LONG_WORD_MS = 1_000L
    private const val KARAOKE_EMPHASIS_SCALE = 0.06f
    private const val KARAOKE_GLOW_RADIUS = 0.4f
    private const val KARAOKE_GLOW_ALPHA = 150
    /** 息屏时逐字高亮两帧之间的间隔。 */
    private const val KARAOKE_AOD_FRAME_MS = 33L

    private val lock = Any()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val cards = WeakHashMap<Any, Card>()
    private var module: XposedModule? = null
    private var source: RearLyricSource? = null
    private var lyricon: LyriconLyricSource? = null
    /** 词幕订阅端要用的 Context（背屏桌面的 Application），第一次回到前台时记下。 */
    private var appContext: Context? = null
    /** system_server 转交的 SuperLyric Binder 已放进本进程的服务缓存（见 [SuperLyricHandover]）。 */
    @Volatile private var superLyricHandedOver = false
    /** `handleLyric` 的 Hook 已装上：只有装上了，主动调用 handleLyric 才会换成我们的歌词。 */
    @Volatile private var nativeFeedHooked = false
    /** 各来源最近一次的歌词，最近收到的在前；按卡片正在播放的 App 挑一份用（[RearLyricPolicy.pickLine]）。 */
    private val latestBySource = LinkedHashMap<LyricSourceKind, LyricLineUpdate>()
    private var launcherResumed = false
    private var inAod = false
    private var receiver: BroadcastReceiver? = null
    private var receiverActivity = WeakReference<Activity>(null)
    private var reflection: Reflection? = null
    private var reflectionFailed = false
    /** 退出 AOD 后这个时刻（uptimeMillis）之前仍按息屏处理。 */
    private var aodHoldUntil = 0L
    /** 被推迟的 enterAod：MamlView → 重发动作。只在主线程读写。 */
    private val pendingEnterAod = LinkedHashMap<Any, Runnable>()
    private val flushEnterAod = Runnable { flushPendingEnterAod() }
    private val timelineTick = Runnable {
        tickAt = 0L
        applyAll()
    }
    /** 已排的时间轴刷新时刻（uptimeMillis），0 表示没排。只在主线程读写。 */
    private var tickAt = 0L

    @JvmStatic
    fun install(module: XposedModule) {
        synchronized(lock) {
            this.module = module
            if (source == null) {
                source = RearLyricSource(
                    onLine = { update -> runOnMain { onLine(LyricSourceKind.SUPER_LYRIC, update) } },
                    onStop = { stop -> runOnMain { onStop(LyricSourceKind.SUPER_LYRIC, stop) } },
                    log = { message -> log(Log.INFO, message) },
                    onState = { state -> report("lyric.subscription", state) },
                )
            }
            if (lyricon == null) {
                lyricon = LyriconLyricSource(
                    onLine = { update -> runOnMain { onLine(LyricSourceKind.LYRICON, update) } },
                    onStop = { stop -> runOnMain { onStop(LyricSourceKind.LYRICON, stop) } },
                    log = { message -> log(Log.INFO, message) },
                    onState = { state -> report("lyric.lyricon", state) },
                )
            }
        }
    }

    // ---- 卡片生命周期（由 Hook 调用，可能不在主线程） ----

    @JvmStatic
    fun onCardCreated(element: Any, stock: Boolean, nativePage: Boolean) {
        synchronized(lock) { cards[element] = Card(stock, nativePage) }
        runOnMain { applyCard(element) }
    }

    // ---- 沉浸式歌词页 ----

    /** 宿主刚解析出的模板 DOM（`ResourceManager.getManifestRoot` 的返回值）：有沉浸式歌词页时放宽应用名单。 */
    @JvmStatic
    fun patchTemplate(root: Any?) {
        val element = root as? org.w3c.dom.Element ?: return
        runCatching { NativeLyricTemplate.patch(element) }
            .onFailure { log(Log.DEBUG, "Native lyric template patch failed: $it") }
    }

    @JvmStatic
    fun onNativeFeedHooked() {
        nativeFeedHooked = true
    }

    /**
     * `handleLyric(MediaMetadata)` 之前：要把整首歌词交给宿主时返回替换后的元数据（歌词写在
     * `android.media.metadata.LYRIC`，清掉宿主优先读的 DISPLAY_DESCRIPTION），否则返回 null 用原参数。
     * 宿主自己能从元数据解析出歌词时不替换。
     */
    @JvmStatic
    fun lyricMetadata(element: Any, metadata: Any?): Any? {
        val original = metadata as? MediaMetadata ?: return null
        val card = synchronized(lock) { cards[element] } ?: return null
        val refl = reflection() ?: return null
        return try {
            val feed = nativeFeed(card, refl, element, original)
            card.fedLrc = null
            card.fedLines = 0
            card.fedSource = null
            if (feed == null) return null
            val replaced = replacementOf(card, original, feed.lrc)
            card.fedLrc = feed.lrc
            card.fedLines = feed.lines
            card.fedSource = feed.source
            replaced
        } catch (error: Throwable) {
            card.fedLrc = null
            log(Log.DEBUG, "Native lyric feed failed: $error")
            null
        }
    }

    private class NativeFeed(val lrc: String, val lines: Int, val source: LyricSourceKind?)

    /** 这张卡片现在该交给宿主的 LRC；不该给（开关关着、没有整首歌词、宿主自己有歌词）返回 null。 */
    private fun nativeFeed(card: Card, refl: Reflection, element: Any, metadata: MediaMetadata): NativeFeed? {
        if (!isEnabled()) return null
        val cardPackage = refl.clientPackage(element)
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
        val appSetting = LyricAppSettings.of(appSettings(), cardPackage)
        val candidates = synchronized(lock) { latestBySource.values.toList() }
        val line = RearLyricPolicy.pickLine(candidates, cardPackage, title, appSetting.source)
        val document = NativeLyricFeed.documentFor(true, line, cardPackage, title) ?: return null
        // 元数据自带歌词时保留宿主的；有逐字时间时换成我们的：自带歌词（如 QQ 音乐的 LRC）每句开始时间和逐字歌词
        // 差 0.2–2 秒，宿主按它换句，逐字点亮就对不上。
        if (hostHasLyric(card, refl, metadata) && !document.hasWordTiming) return null
        if (card.lrcDocument !== document || card.lrcOffset != appSetting.offsetMs || card.lrcText == null) {
            card.lrcText = NativeLyricFeed.lrc(document, appSetting.offsetMs)
            card.lrcDocument = document
            card.lrcOffset = appSetting.offsetMs
        }
        return NativeFeed(card.lrcText!!, document.lines.size, line?.source)
    }

    /** 元数据里原有的歌词（宿主先读 DISPLAY_DESCRIPTION，空时读 LYRIC）用宿主的解析器能解析出歌词。 */
    private fun hostHasLyric(card: Card, refl: Reflection, metadata: MediaMetadata): Boolean {
        val raw = metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION)?.takeIf { it.isNotEmpty() }
            ?: metadata.getString(METADATA_KEY_LYRIC)?.takeIf { it.isNotEmpty() }
        if (card.hostRawChecked && card.hostRaw == raw) return card.hostHasLyric
        if (raw == null) {
            card.hostRaw = null
            card.hostRawChecked = true
            card.hostHasLyric = false
            return false
        }
        card.hostRaw = raw
        card.hostRawChecked = true
        // 解析器不可用时按「宿主有歌词」处理，不替换。
        card.hostHasLyric = (refl.parseLyricSize(raw) ?: Int.MAX_VALUE) >= NativeLyricFeed.MIN_LINES
        return card.hostHasLyric
    }

    private fun replacementOf(card: Card, original: MediaMetadata, lrc: String): MediaMetadata {
        val cached = card.replacement
        if (cached != null && card.replacementSource === original && card.replacementLrc === lrc) return cached
        val built = MediaMetadata.Builder(original)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION, null)
            .putString(METADATA_KEY_LYRIC, lrc)
            .build()
        card.replacementSource = original
        card.replacementLrc = lrc
        card.replacement = built
        return built
    }

    @JvmStatic
    fun onCardFinished(element: Any) {
        synchronized(lock) { cards.remove(element) }
        RearMusicCardHost.onElementFinished(element)
    }

    /** 可见性 / 播放状态 / 根暂停恢复变化后重新判断。 */
    @JvmStatic
    fun onCardChanged(element: Any) {
        if (!isTracked(element)) return
        runOnMain { applyCard(element) }
        RearMusicCardHost.onElementChanged(element)
    }

    /** [root] 里背屏自带音乐卡片的 MusicControl 元素；没有返回 null。Farside 音乐卡片按它挂载。 */
    @JvmStatic
    fun stockElementOf(root: Any): Any? {
        val candidates = synchronized(lock) { cards.entries.filter { it.value.stock }.map { it.key } }
        return candidates.firstOrNull { element ->
            runCatching { element.javaClass.getMethod("getRoot").invoke(element) === root }.getOrDefault(false)
        }
    }

    /**
     * updateAlbum 之前：播放器开了车载 / 蓝牙歌词、把元数据标题换成了当前这句时，换回真实歌名和歌手
     * （见 [RearLyricPolicy.restoreCarLyricAlbum]），返回改写后的三个参数；不用改返回 null。
     * 只在歌词开关打开时、只对背屏自带音乐卡片生效。
     */
    @JvmStatic
    fun rewriteAlbum(element: Any, title: Any?, artist: Any?, album: Any?): Array<Any?>? {
        val (card, candidates) = synchronized(lock) {
            val card = cards[element] ?: return null
            card to latestBySource.values.toList()
        }
        if (!card.stock || !isEnabled()) return null
        val refl = reflection() ?: return null
        return runCatching {
            val original = AlbumText(title as? String, artist as? String, album as? String)
            val cardPackage = refl.clientPackage(element)
            val appSetting = LyricAppSettings.of(appSettings(), cardPackage)
            val line = RearLyricPolicy.pickLine(candidates, cardPackage, original.title, appSetting.source)
            val duration = refl.duration(element)
            if (!RearLyricPolicy.isLyricTitle(original.title, line)) {
                // 正常的歌名：记下来，车载歌词把标题换掉时用它换回。还没收到歌词时判断不了是不是歌词，
                // 只认车载格式里「歌手 = 歌名-歌手」能对上的标题。
                if (RearLyricPolicy.isTrustedTitle(original, line)) synchronized(lock) {
                    card.knownTitle = original.title
                    card.knownDuration = duration
                }
                return@runCatching null
            }
            val knownTitle = synchronized(lock) {
                // 时长对不上说明已经换歌，记下的是上一首的歌名，不能用。
                if (card.knownDuration != duration) null else card.knownTitle
            }
            val fixed = RearLyricPolicy.restoreCarLyricAlbum(
                original, line, cardPackage, knownTitle,
            ) ?: return@runCatching null
            if (hook.HyperBackscreen.BuildConfig.DEBUG && fixed.title != card.lastRestoredTitle) {
                card.lastRestoredTitle = fixed.title
                log(Log.INFO, "lyric album restored: $original -> $fixed")
            }
            arrayOf<Any?>(fixed.title, fixed.artist, fixed.album)
        }.getOrNull()
    }

    /** updateAlbum 之前：记下宿主要写的歌名和歌手名，供恢复用。 */
    @JvmStatic
    fun beforeUpdateAlbum(element: Any, title: Any?, artist: Any?) {
        synchronized(lock) {
            val card = cards[element] ?: return
            card.originalTitle = title as? String
            card.originalArtist = artist as? String
            // 宿主马上会用原值覆盖两行，等 after 里按需再写回歌词。
            card.showing = null
        }
    }

    /** updateAlbum 之后：歌词显示期间宿主刷新元数据不能把歌词冲掉。主线程上同步重写，避免闪一下歌手名。 */
    @JvmStatic
    fun afterUpdateAlbum(element: Any) {
        if (!isTracked(element)) return
        runOnMain { applyCard(element) }
        RearMusicCardHost.onElementChanged(element)
    }

    // ---- 背屏桌面 / 息屏 ----

    @JvmStatic
    fun onLauncherResumed(activity: Activity) {
        ensureReceiver(activity)
        synchronized(lock) {
            launcherResumed = true
            if (appContext == null) appContext = activity.applicationContext
        }
        val enabled = isEnabled()
        val mode = sourceMode()
        report("lyric.enabled", enabled.toString())
        report("lyric.in_aod", isShowInAod().toString())
        report("lyric.source", mode.prefValue)
        reportSettings()
        if (enabled) startSource()
        // SuperLyric 已订阅但还没拿到歌词（刚订阅、或之前一直在息屏）：补拉一次当前句，不等下一次换句。
        // 词幕连上时中心服务会补发当前状态，不用拉。
        val needPull = mode.allows(LyricSourceKind.SUPER_LYRIC) &&
            synchronized(lock) { LyricSourceKind.SUPER_LYRIC !in latestBySource }
        if (needPull) {
            val current = synchronized(lock) { source }
            if (current?.isRegistered == true) runCatching { BackgroundTasks.execute { current.pullLatest() } }
        }
        runOnMain { applyAll() }
        RearMusicCardHost.onLauncherResumed()
        notifyMusicCard()
    }

    @JvmStatic
    fun onLauncherPaused() {
        synchronized(lock) { launcherResumed = false }
        runOnMain { applyAll() }
        RearMusicCardHost.onLauncherPaused()
    }

    @JvmStatic
    fun onLauncherDestroyed(activity: Activity) {
        synchronized(lock) {
            if (receiverActivity.get() === activity) {
                receiver?.let { runCatching { activity.unregisterReceiver(it) } }
                receiver = null
                receiverActivity = WeakReference(null)
            }
            launcherResumed = false
        }
    }

    @JvmStatic
    fun onAodChanged(aod: Boolean) {
        synchronized(lock) {
            if (inAod == aod) return
            inAod = aod
            aodHoldUntil = 0L
        }
        if (hook.HyperBackscreen.BuildConfig.DEBUG) {
            log(Log.INFO, "Rear lyric AOD -> $aod from " + Throwable().stackTrace.drop(1).take(4).joinToString(" < ") { it.methodName })
        }
        // AOD 下也显示歌词时退出前后歌手行都是歌词，不用等回位动画。
        val hold = !aod && !isShowInAod()
        if (hold) synchronized(lock) { aodHoldUntil = SystemClock.uptimeMillis() + EXIT_AOD_HOLD_MS }
        runOnMain {
            applyAll()
            if (hold) main.postDelayed({ applyAll() }, EXIT_AOD_HOLD_MS + 20)
        }
    }

    /**
     * `MamlView.sendCommand` 之前调用，返回 true 表示这次命令先不发（稍后由 [resend] 重发）。
     *
     * 自带音乐卡片的进 AOD 动画按歌名行 / 歌手行**当前文字宽度**算 AOD 下的居中位置，而息屏状态的转发在
     * enterAod 之后才到；两行还是歌词时直接进 AOD，歌名 / 歌手会按歌词的宽度摆放（位置偏移），
     * 普通态和 AOD 态的两份文本也会对不上。所以先写回原值，等一帧重新测宽后再发。
     */
    @JvmStatic
    fun beforeMamlCommand(view: Any, command: String?, resend: Runnable): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) return false
        return runCatching {
            when (command) {
                "enterAod" -> {
                    if (pendingEnterAod.isNotEmpty()) {
                        pendingEnterAod[view] = resend
                        return@runCatching true
                    }
                    val wasShowing = synchronized(lock) { cards.values.any { it.stock && it.showing != null } }
                    onAodChanged(true)
                    // AOD 下也显示歌词：歌手行进 AOD 前后都是歌词，宽度一致，直接放行。
                    if (!wasShowing || isShowInAod()) return@runCatching false
                    pendingEnterAod[view] = resend
                    main.postDelayed(flushEnterAod, ENTER_AOD_DEFER_MS)
                    true
                }
                "exitAod" -> {
                    // enterAod 还没发出去就亮屏了：卡片从没进过 AOD，两条命令都不发。
                    pendingEnterAod.remove(view) ?: return@runCatching false
                    if (pendingEnterAod.isEmpty()) main.removeCallbacks(flushEnterAod)
                    true
                }
                else -> false
            }
        }.getOrDefault(false)
    }

    private fun flushPendingEnterAod() {
        val actions = pendingEnterAod.values.toList()
        pendingEnterAod.clear()
        actions.forEach { action -> runCatching { action.run() }.onFailure { log(Log.DEBUG, "Rear lyric resend enterAod failed: $it") } }
    }

    // ---- 开关 ----

    /** 快捷面板在本进程里改了歌词开关：与收到模块 App 的同步广播走同一套处理。 */
    @JvmStatic
    fun onPanelPreferenceChanged(key: String, value: Boolean) {
        when (key) {
            Constants.KEY_ENABLE_REAR_LYRIC -> setEnabled(value)
            Constants.KEY_REAR_LYRIC_IN_AOD -> setShowInAod(value)
            Constants.KEY_REAR_MUSIC_CARD -> RearMusicCardHost.setEnabled(value)
        }
    }

    /** 把各来源最近的歌词、两个歌词开关和歌词设置交给 Farside 音乐卡片，由它按自己正在播放的 App 挑选。 */
    private fun notifyMusicCard() {
        val candidates = synchronized(lock) { latestBySource.values.toList() }
        RearMusicCardHost.onLyricState(candidates, isEnabled(), isShowInAod(), lyricStyle(), appSettings())
    }

    /** 歌词样式或按应用设置变了：先记下新值（远程偏好回传有延迟），再刷新两种卡片。 */
    private fun setLyricSetting(key: String, value: String) {
        PrefsBridge.setRemoteStringOverride(key, value)
        reportSettings()
        runOnMain { applyAll() }
        notifyMusicCard()
    }

    private fun reportSettings() {
        val style = lyricStyle()
        report(
            "lyric.style",
            "subtitle=${style.subtitle.name.lowercase()} size=${style.sizePercent} " +
                "align=${style.align.name.lowercase()} empty=${style.empty.name.lowercase()}",
        )
        val apps = appSettings()
        report(
            "lyric.apps",
            if (apps.isEmpty()) "none" else apps.entries.joinToString(" ") { (pkg, setting) ->
                "$pkg:source=${setting.source.prefValue},offset=${setting.offsetMs}"
            },
        )
    }

    private fun lyricStyle(): LyricStyle {
        val current = synchronized(lock) { module } ?: return LyricStyle()
        return runCatching { LyricStyle.decode(PrefsBridge.readRearLyricStyle(current)) }.getOrDefault(LyricStyle())
    }

    private fun appSettings(): Map<String, LyricAppSetting> {
        val current = synchronized(lock) { module } ?: return emptyMap()
        return runCatching { LyricAppSettings.decode(PrefsBridge.readRearLyricApps(current)) }.getOrDefault(emptyMap())
    }

    private fun setEnabled(enabled: Boolean) {
        PrefsBridge.setRemoteBooleanOverride(Constants.KEY_ENABLE_REAR_LYRIC, enabled)
        report("lyric.enabled", enabled.toString())
        if (enabled) {
            startSource()
        } else {
            val (superLyric, lyriconSource) = synchronized(lock) { source to lyricon }
            runCatching {
                BackgroundTasks.execute {
                    superLyric?.stop()
                    lyriconSource?.stop()
                }
            }
            synchronized(lock) { latestBySource.clear() }
        }
        runOnMain { applyAll() }
        notifyMusicCard()
    }

    private fun setShowInAod(enabled: Boolean) {
        PrefsBridge.setRemoteBooleanOverride(Constants.KEY_REAR_LYRIC_IN_AOD, enabled)
        report("lyric.in_aod", enabled.toString())
        runOnMain { applyAll() }
        notifyMusicCard()
    }

    /** 换了歌词来源：先记下新值（远程偏好回传有延迟），再按新选项重新订阅，丢掉没选中来源的歌词。 */
    private fun setSourceMode(value: String) {
        val mode = LyricSourceMode.fromPref(value)
        PrefsBridge.setRemoteStringOverride(Constants.KEY_REAR_LYRIC_SOURCE, mode.prefValue)
        report("lyric.source", mode.prefValue)
        synchronized(lock) { latestBySource.keys.retainAll { mode.allows(it) } }
        if (isEnabled()) startSource()
        runOnMain { applyAll() }
        notifyMusicCard()
    }

    private fun sourceMode(): LyricSourceMode {
        val current = synchronized(lock) { module } ?: return LyricSourceMode.AUTO
        return runCatching { LyricSourceMode.fromPref(PrefsBridge.readRearLyricSource(current)) }
            .getOrDefault(LyricSourceMode.AUTO)
    }

    private fun isShowInAod(): Boolean {
        val current = synchronized(lock) { module } ?: return false
        return runCatching { PrefsBridge.shouldShowRearLyricInAod(current) }.getOrDefault(false)
    }

    private fun isEnabled(): Boolean {
        val current = synchronized(lock) { module } ?: return false
        return runCatching { PrefsBridge.shouldShowRearLyric(current) }.getOrDefault(false)
    }

    /** 按歌词来源选项订阅 SuperLyric 和词幕：选中的已订阅就跳过，没选中的注销。 */
    private fun startSource() {
        val mode = sourceMode()
        val (current, lyriconSource, context) = synchronized(lock) { Triple(source, lyricon, appContext) }
        val needSuperLyric = mode.allows(LyricSourceKind.SUPER_LYRIC) && current != null && !current.isRegistered
        val dropSuperLyric = !mode.allows(LyricSourceKind.SUPER_LYRIC) && current?.isRegistered == true
        // 词幕订阅端要 Context：背屏桌面还没回到过前台时先不连，回到前台时会再调用这里。
        val needLyricon = mode.allows(LyricSourceKind.LYRICON) &&
            lyriconSource != null && context != null && !lyriconSource.isActive
        // 词幕连接超时后仍在等中心服务启动的广播，没连上也要停，免得之后自己连上。
        val dropLyricon = !mode.allows(LyricSourceKind.LYRICON) && lyriconSource != null
        if (!needSuperLyric && !needLyricon && !dropSuperLyric && !dropLyricon) return
        runCatching {
            BackgroundTasks.execute {
                if (dropSuperLyric) current?.stop()
                if (dropLyricon) lyriconSource?.stop()
                if (!isEnabled()) return@execute
                if (needSuperLyric && current?.start() == false) {
                    log(Log.INFO, "SuperLyric unavailable: ${current.backendType}")
                    // 进程里没有服务（开机时背屏中心比 SuperLyric 服务先启动）：向 system_server 要 Binder，
                    // 放进本进程的服务缓存后再订阅一次。放进去过就不再要，免得服务缓存有了仍连不上时反复请求。
                    if (current.backendType == SuperLyricBackend.NONE && context != null && !superLyricHandedOver) {
                        runOnMain {
                            SuperLyricHandover.request(
                                context,
                                onState = { state -> report("lyric.superlyric_handover", state) },
                            ) { installed ->
                                if (installed) {
                                    superLyricHandedOver = true
                                    startSource()
                                }
                            }
                        }
                    }
                }
                if (needLyricon && context != null) lyriconSource?.start(context)
            }
        }
    }

    private fun ensureReceiver(activity: Activity) {
        synchronized(lock) {
            if (receiverActivity.get() === activity && receiver != null) return
            val old = receiverActivity.get()
            receiver?.let { r -> old?.let { runCatching { it.unregisterReceiver(r) } } }
            val next = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action != Constants.ACTION_SYNC_REAR_LYRIC) return
                    val key = intent.getStringExtra(Constants.EXTRA_PREFERENCE_KEY)
                    when (key) {
                        Constants.KEY_REAR_LYRIC_SOURCE -> {
                            setSourceMode(intent.getStringExtra(Constants.EXTRA_PREFERENCE_VALUE) ?: return)
                            return
                        }
                        Constants.KEY_REAR_LYRIC_STYLE, Constants.KEY_REAR_LYRIC_APPS -> {
                            setLyricSetting(key, intent.getStringExtra(Constants.EXTRA_PREFERENCE_VALUE) ?: return)
                            return
                        }
                        Constants.KEY_REAR_MUSIC_CARD_COLOR -> {
                            RearMusicCardHost.setColor(intent.getStringExtra(Constants.EXTRA_PREFERENCE_VALUE) ?: return)
                            return
                        }
                    }
                    val value = intent.getBooleanExtra(Constants.EXTRA_PREFERENCE_VALUE, false)
                    when (key) {
                        Constants.KEY_REAR_LYRIC_IN_AOD -> setShowInAod(value)
                        Constants.KEY_REAR_MUSIC_CARD -> RearMusicCardHost.setEnabled(value)
                        Constants.KEY_REAR_MUSIC_CARD_PROGRESS -> RearMusicCardHost.setProgressBar(value)
                        // 旧版模块 App 不带键名：就是总开关。
                        null, Constants.KEY_ENABLE_REAR_LYRIC -> setEnabled(value)
                    }
                }
            }
            val registered = runCatching {
                // 只收持有模块签名权限的发送方（模块 App 自己）。
                activity.registerReceiver(
                    next,
                    IntentFilter(Constants.ACTION_SYNC_REAR_LYRIC),
                    Constants.PERMISSION_SYNC_HOST,
                    null,
                    Context.RECEIVER_EXPORTED,
                )
            }.isSuccess
            if (registered) {
                receiver = next
                receiverActivity = WeakReference(activity)
            }
        }
    }

    // ---- 歌词事件（主线程） ----

    private fun onLine(kind: LyricSourceKind, received: LyricLineUpdate) {
        // 刚换掉的来源在注销完成前可能还会送来一句。
        if (!sourceMode().allows(kind)) return
        val update = received.copy(source = kind)
        synchronized(lock) {
            // 先删再放，让最近收到的来源排在最前。
            val reordered = linkedMapOf(kind to update)
            latestBySource.forEach { (key, value) -> if (key != kind) reordered[key] = value }
            latestBySource.clear()
            latestBySource.putAll(reordered)
        }
        // 只记来源和结构，不记歌词正文：每换一句都写一条没有诊断价值。车载歌词模式下歌名也是当前这句，同样不记。
        report(
            "lyric.latest.${kind.stateName}",
            "publisher=${update.session.publisher ?: "none"} title=${RearLyricPolicy.titleForState(update.title, update)} " +
                "timeline_lines=${update.timeline?.lines?.size ?: 0} document_lines=${update.document?.lines?.size ?: 0} " +
                "word_timed=${update.document?.hasWordTiming == true} paused=${update.paused}",
        )
        applyAll()
        notifyMusicCard()
    }

    private fun onStop(kind: LyricSourceKind, stop: LyricSession) {
        synchronized(lock) {
            val current = latestBySource[kind] ?: return
            if (!current.session.acceptsStop(stop)) return
            latestBySource.remove(kind)
        }
        report("lyric.latest.${kind.stateName}", "stopped publisher=${stop.publisher ?: "none"}")
        applyAll()
        notifyMusicCard()
    }

    // ---- 写卡片（主线程） ----

    private fun applyAll() {
        val elements = synchronized(lock) { cards.keys.toList() }
        elements.forEach(::applyCard)
    }

    private fun applyCard(element: Any) {
        val refl = reflection() ?: return
        val enabled = isEnabled()
        val (card, candidates, resumed, aod) = synchronized(lock) {
            val card = cards[element] ?: return
            Quad(card, latestBySource.values.toList(), launcherResumed, inAod || SystemClock.uptimeMillis() < aodHoldUntil)
        }
        try {
            val title = refl.title(element)
            val cardPackage = refl.clientPackage(element)
            val appSetting = LyricAppSettings.of(appSettings(), cardPackage)
            val pushed = RearLyricPolicy.pickLine(candidates, cardPackage, title, appSetting.source)
            val state = LyricCardState(
                enabled = enabled,
                cardPackage = cardPackage,
                cardPlaying = refl.playing(element),
                cardVisible = refl.visible(element),
                launcherResumed = resumed,
                inAod = aod,
                cardTitle = title,
                showInAod = aod && isShowInAod(),
            )
            // 卡片 MediaController 的进度和 v4 帧里的进度快照，取更新的那份外推到现在，再加上这个 App 的歌词偏移。
            val progress = if (pushed?.timeline != null) {
                ProgressAnchor.freshest(refl.progress(element), pushed.anchor)?.let {
                    Progress(it.positionAt(SystemClock.elapsedRealtime()) + appSetting.offsetMs, it.speed)
                }
            } else {
                null
            }
            val line = pushed?.let { RearLyricPolicy.resolveLine(it, progress?.position, title) }
            val nativeDirty = applyNative(card, refl, element, enabled, pushed, cardPackage)
            updateKaraoke(card, refl, element, enabled, pushed, cardPackage, title, appSetting.offsetMs)
            // 自带卡片的沉浸式歌词页接手了这个 App 的歌词：歌名行、歌手行保持原样。
            val nativeMode = card.stock && card.nativePage &&
                refl.templateLyricPage(element, NativeLyricFeed.appSupported(enabled, pushed, cardPackage))
            // Farside 音乐卡片接管了画面：原卡片的歌名行、歌手行和歌词变量都恢复原样，歌词由新卡片显示。
            val takenOver = card.stock && RearMusicCardHost.isTakenOver(element)
            val text = if (takenOver || nativeMode) null else RearLyricPolicy.lyricToShow(line, state)
            reportCard(card, state, line, takenOver, nativeMode)
            // 发布方只推了全量歌词、不逐句推送时，按时间轴在下一句开始时再刷新。
            val sameApp = pushed?.session?.publisher.let { it.isNullOrBlank() || it == state.cardPackage }
            val onScreen = if (aod) state.showInAod else state.cardVisible && resumed
            if (!takenOver && !nativeMode && pushed != null && sameApp && state.enabled && state.cardPlaying && onScreen) {
                RearLyricPolicy.nextTimelineDelay(pushed, progress?.position, progress?.speed ?: 1f, title, TIMELINE_MAX_DELAY_MS)
                    ?.let(::scheduleTick)
            }
            if (hook.HyperBackscreen.BuildConfig.DEBUG) {
                val trace = "line='${line?.text}' pub=${line?.session?.publisher} paused=${line?.paused} " +
                    "timeline=${pushed?.timeline?.lines?.size} pos=${progress?.position} v4pos=${pushed?.anchor?.position} " +
                    "state=$state stock=${card.stock} native=${refl.describeNative(element)} -> show='${text}'"
                if (trace != card.lastTrace) {
                    card.lastTrace = trace
                    log(Log.INFO, "lyric trace: $trace")
                }
            }
            var dirty = nativeDirty
            synchronized(lock) {
                if (card.stock) {
                    // 显示歌词时：歌名行 = 当前这句，歌手行 = 「歌名 - 歌手」（和车载歌词同一种排版）。
                    if (text != null) {
                        if (card.showing == null && card.originalTitle == null && card.originalArtist == null) {
                            card.originalTitle = refl.titleText(element)
                            card.originalArtist = refl.artist(element)
                        }
                        if (text != card.showing) {
                            refl.setTitleText(element, text)
                            refl.setArtist(element, RearLyricPolicy.songLine(card.originalTitle, card.originalArtist, line))
                            card.showing = text
                            dirty = true
                        }
                    } else if (card.showing != null) {
                        refl.setTitleText(element, card.originalTitle.orEmpty())
                        refl.setArtist(element, card.originalArtist.orEmpty())
                        card.showing = null
                        dirty = true
                    }
                }
                // 宿主自己解析出原生歌词（metadata 里的 LRC）时让它管 lyric_current，不抢。
                if (text != null && !refl.hasNativeLyric(element)) {
                    if (refl.setLyricCurrent(element, text)) {
                        card.wroteLyricVar = true
                        dirty = true
                    }
                } else if (card.wroteLyricVar) {
                    refl.setLyricCurrent(element, "")
                    card.wroteLyricVar = false
                    dirty = true
                }
            }
            if (dirty) refl.requestUpdate(element)
        } catch (error: Throwable) {
            log(Log.DEBUG, "Rear lyric apply failed: $error")
        }
    }

    /**
     * 沉浸式歌词页的应用名单开关写进卡片根变量；我们要给宿主的歌词和宿主现在用的不一致时，
     * 让宿主按当前元数据重新读一次歌词（经过 [lyricMetadata] 换成我们的）。返回是否需要重绘。主线程调用。
     */
    private fun applyNative(
        card: Card,
        refl: Reflection,
        element: Any,
        enabled: Boolean,
        pushed: LyricLineUpdate?,
        cardPackage: String?,
    ): Boolean {
        var dirty = false
        if (card.nativePage) {
            val supported = NativeLyricFeed.appSupported(enabled, pushed, cardPackage)
            if (refl.setRootFlag(element, NativeLyricTemplate.FLAG_VAR, supported)) dirty = true
            // 背屏实时歌词开着时，歌词页息屏也播换句动画（逐字高亮同样息屏也画）。
            if (refl.setRootFlag(element, NativeLyricTemplate.AOD_ANIM_VAR, enabled)) dirty = true
        }
        if (nativeFeedHooked) {
            val metadata = refl.metadata(element)
            if (metadata != null) {
                val want = nativeFeed(card, refl, element, metadata)?.lrc
                if (want != card.fedLrc && refl.handleLyric(element, metadata)) dirty = true
            }
        }
        return dirty
    }

    // ---- 沉浸式歌词页逐字高亮 ----

    /**
     * 记下这张卡片歌词页的当前句 Text 和逐字高亮要用的整首歌词、进度；有歌词时请求重绘一帧，
     * 之后由绘制本身接着请求下一帧（[endKaraoke]）。主线程调用。
     */
    private fun updateKaraoke(
        card: Card,
        refl: Reflection,
        element: Any,
        enabled: Boolean,
        pushed: LyricLineUpdate?,
        cardPackage: String?,
        title: String?,
        appOffsetMs: Int,
    ) {
        if (!card.nativePage) return
        val text = card.karaokeText?.get() ?: refl.findInRoot(element, NativeLyricTemplate.CURRENT_LINE_TEXT)?.also { found ->
            card.karaokeText = WeakReference(found)
            karaokeTargets = karaokeTargets.filter { it.text.get() != null && it.music.get() != null } +
                KaraokeTarget(WeakReference(found), WeakReference(element))
        } ?: return
        // 宿主自带歌词的 App（QQ 音乐等）同样可以用 SuperLyric / 词幕的逐字时间：按显示的文字对齐，对不上就不画。
        val document = NativeLyricFeed.documentFor(enabled, pushed, cardPackage, title)
        card.karaoke = document?.let {
            KaraokeSource(
                document = it,
                appOffsetMs = appOffsetMs.toLong(),
                hostOffsetMs = refl.hostLyricOffset(element),
                anchor = ProgressAnchor.freshest(refl.progress(element), pushed?.anchor),
                anchorAt = SystemClock.uptimeMillis(),
            )
        }
        if (card.karaoke != null) textMembers(text)?.requestUpdate(text)
    }

    /**
     * 当前句 Text 绘制之前（`TextScreenElement.doRender`）：算出这一帧每个字唱到了多少。
     * 返回 null 时宿主原样绘制，否则由 [drawKaraoke] 代替宿主画这一句。主线程调用。
     */
    @JvmStatic
    fun beginKaraoke(text: Any): Any? {
        val targets = karaokeTargets
        if (targets.isEmpty()) return null
        val target = targets.firstOrNull { it.text.get() === text } ?: return null
        return try {
            karaokeFrame(target, text)
        } catch (error: Throwable) {
            log(Log.DEBUG, "Karaoke frame failed: $error")
            null
        }
    }

    private fun karaokeFrame(target: KaraokeTarget, text: Any): KaraokeFrame? {
        val music = target.music.get() ?: return null
        val (card, aod) = synchronized(lock) {
            (cards[music] ?: return null) to (inAod || SystemClock.uptimeMillis() < aodHoldUntil)
        }
        var source = card.karaoke ?: return null
        val now = SystemClock.uptimeMillis()
        // 拖动进度条不一定有回调：播放中每秒重新取一次进度快照。
        if (source.anchor?.playing == true && now - source.anchorAt > KARAOKE_ANCHOR_REFRESH_MS) {
            val refl = reflection() ?: return null
            source = source.copy(anchor = refl.progress(music) ?: source.anchor, anchorAt = now)
            card.karaoke = source
        }
        val anchor = source.anchor ?: return null
        val members = textMembers(text) ?: return null
        val layout = members.layout(text) ?: return null
        val displayed = layout.text.toString()
        val position = anchor.positionAt(SystemClock.elapsedRealtime()) + source.appOffsetMs
        val line = NativeKaraoke.matchLine(source.document, displayed, position + source.hostOffsetMs) ?: return null
        val words = NativeKaraoke.words(displayed, line, position) ?: return null
        if (hook.HyperBackscreen.BuildConfig.DEBUG) {
            if (card.karaokeLogged != line.start) {
                log(
                    Log.INFO,
                    "Karaoke line start=${line.start} pos=$position host=${reflection()?.hostPosition(music)} " +
                        "anchor=${anchor.position}@${anchor.playing} aod=$aod textSize=${layout.paint.textSize} width=${layout.width} words=${line.words.size} chars=${displayed.length} " +
                        "(previous line frames=${card.karaokeFrames})",
                )
                card.karaokeLogged = line.start
                card.karaokeFrames = 0
            }
            card.karaokeFrames++
        }
        // 一句唱完、还没换句的时候不再请求下一帧，停在整句唱完的样子。
        val playing = anchor.playing && words.any { it.fill < 1f }
        return KaraokeFrame(layout, members.left(text), members.top(text), words, playing, aod)
    }

    /**
     * 代替宿主画当前句：画笔的颜色和透明度按宿主 doRender 的算法设置（`getColor()`，透明度再乘元素透明度），
     * 字形、字号、模糊沿用宿主这一帧的画笔。画成功返回 true；失败返回 false，由宿主原样绘制。
     */
    @JvmStatic
    fun drawKaraoke(text: Any, canvas: android.graphics.Canvas, frame: Any?): Boolean {
        val karaoke = frame as? KaraokeFrame ?: return false
        val members = textMembers(text) ?: return false
        val paint = karaoke.layout.paint
        val save = canvas.save()
        try {
            paint.color = members.color(text)
            paint.alpha = mixAlpha(paint.alpha, members.alpha(text))
            canvas.translate(karaoke.left, karaoke.top)
            for (word in karaoke.words) drawWord(canvas, karaoke.layout, word)
        } catch (error: Throwable) {
            log(Log.DEBUG, "Karaoke draw failed: $error")
            return false
        } finally {
            paint.shader = null
            paint.clearShadowLayer()
            canvas.restoreToCount(save)
        }
        if (karaoke.playing && !karaokeFramePending) {
            // 一帧里宿主可能画好几次：下一帧只请求一次。息屏时按模板换句动画的帧率（30）画，亮屏时跟着屏幕刷新。
            karaokeFramePending = true
            val ref = WeakReference(text)
            val next = Runnable {
                karaokeFramePending = false
                ref.get()?.let { textMembers(it)?.requestUpdate(it) }
            }
            if (karaoke.aod) {
                main.postDelayed(next, KARAOKE_AOD_FRAME_MS)
            } else {
                android.view.Choreographer.getInstance().postFrameCallback { next.run() }
            }
        }
        return true
    }

    /**
     * 画一个字（排版坐标）。先按宿主颜色画整个字，再把唱过的部分用提亮的颜色叠上去，唱到的位置之前渐变；
     * 字随唱过的比例往上浮，长音唱的时候略微放大并发光。一个字被换行分开时按行分段，唱过的比例按总宽度分配。
     */
    private fun drawWord(canvas: android.graphics.Canvas, layout: android.text.Layout, word: NativeKaraoke.Word) {
        val paint = layout.paint
        val text = layout.text
        val size = paint.textSize
        val base = paint.color
        val baseAlpha = paint.alpha
        val lift = KARAOKE_LIFT * size * easeOut(word.fill)
        val emphasis = if (word.duration >= KARAOKE_LONG_WORD_MS && word.fill > 0f && word.fill < 1f) {
            kotlin.math.sin(Math.PI * word.fill).toFloat()
        } else {
            0f
        }
        val segments = (layout.getLineForOffset(word.start)..layout.getLineForOffset(word.end - 1)).map { row ->
            val start = maxOf(word.start, layout.getLineStart(row))
            val end = minOf(word.end, layout.getLineEnd(row))
            val x = layout.getPrimaryHorizontal(start)
            Triple(row, start until end, x to x + paint.measureText(text, start, end))
        }.filter { !it.second.isEmpty() }
        val total = segments.sumOf { (it.third.second - it.third.first).toDouble() }.toFloat()
        var sung = total * word.fill
        val sungColor = lighten(base, KARAOKE_SUNG_LIGHTEN)
        for ((row, range, span) in segments) {
            val (left, right) = span
            val baseline = layout.getLineBaseline(row) - lift
            canvas.save()
            if (emphasis > 0f) {
                val grow = 1f + KARAOKE_EMPHASIS_SCALE * emphasis
                canvas.scale(grow, grow, (left + right) / 2f, baseline - size * 0.35f)
            }
            paint.shader = null
            paint.clearShadowLayer()
            paint.color = base
            canvas.drawText(text, range.first, range.last + 1, left, baseline, paint)
            val local = sung.coerceIn(0f, right - left)
            sung -= right - left
            if (local > 0f) {
                paint.color = sungColor
                paint.alpha = baseAlpha
                if (local < right - left) {
                    val edge = left + local
                    paint.shader = android.graphics.LinearGradient(
                        edge - size * KARAOKE_SOFT_EDGE, 0f, edge, 0f,
                        sungColor or 0xFF000000.toInt(), sungColor and 0x00FFFFFF,
                        android.graphics.Shader.TileMode.CLAMP,
                    )
                }
                if (emphasis > 0f) {
                    val glow = (emphasis * KARAOKE_GLOW_ALPHA * baseAlpha / 255f).toInt()
                    paint.setShadowLayer(size * KARAOKE_GLOW_RADIUS, 0f, 0f, android.graphics.Color.argb(glow, 255, 255, 255))
                }
                canvas.drawText(text, range.first, range.last + 1, left, baseline, paint)
            }
            canvas.restore()
        }
        paint.shader = null
        paint.clearShadowLayer()
        paint.color = base
    }

    /** 和 MAML `Utils.mixAlpha` 一样：两个 0–255 的透明度相乘。 */
    private fun mixAlpha(a: Int, b: Int): Int = when {
        a >= 255 -> b
        b >= 255 -> a
        else -> Math.round(a * b / 255f)
    }

    private fun easeOut(t: Float): Float {
        val inv = 1f - t.coerceIn(0f, 1f)
        return 1f - inv * inv * inv
    }

    /** [argb] 的 RGB 往白色靠近 [amount]，透明度不变。 */
    private fun lighten(argb: Int, amount: Float): Int {
        fun channel(value: Int) = (value + (255 - value) * amount).toInt().coerceIn(0, 255)
        return android.graphics.Color.argb(
            android.graphics.Color.alpha(argb),
            channel(android.graphics.Color.red(argb)),
            channel(android.graphics.Color.green(argb)),
            channel(android.graphics.Color.blue(argb)),
        )
    }

    private fun textMembers(text: Any): TextMembers? {
        if (textMembers != null || textMembersFailed) return textMembers
        textMembers = TextMembers.of(text.javaClass)
        if (textMembers == null) {
            textMembersFailed = true
            log(Log.WARN, "Karaoke disabled: TextScreenElement members missing")
        }
        return textMembers
    }

    /** `TextScreenElement` 上要用到的成员，全部是 MAML 稳定名。 */
    private class TextMembers(
        private val textLayout: Field,
        private val getLeft: Method,
        private val getTop: Method,
        private val getWidth: Method,
        private val getHeight: Method,
        private val rendererController: Method,
        private val getColor: Method,
        private val getAlpha: Method,
    ) {
        fun layout(text: Any): android.text.Layout? = textLayout.get(text) as? android.text.Layout

        /** 宿主 doRender 画字用的颜色和元素透明度（0–255）。 */
        fun color(text: Any): Int = getColor.invoke(text) as Int

        fun alpha(text: Any): Int = getAlpha.invoke(text) as Int

        /** 和宿主 doRender 一样，文字的左上角是 `getLeft(0, 宽)`、`getTop(0, 高)`。 */
        fun left(text: Any): Float = getLeft.invoke(text, 0f, getWidth.invoke(text) as Float) as Float

        fun top(text: Any): Float = getTop.invoke(text, 0f, getHeight.invoke(text) as Float) as Float

        /** 让 Text 所在的渲染控制器（歌词页的 Layer）重绘一帧。 */
        fun requestUpdate(text: Any) {
            runCatching {
                val controller = rendererController.invoke(text) ?: return
                controller.javaClass.getMethod("requestUpdate").invoke(controller)
            }
        }

        companion object {
            private const val TEXT_CLASS = "com.miui.maml.elements.TextScreenElement"

            fun of(type: Class<*>): TextMembers? = runCatching {
                var owner: Class<*>? = type
                while (owner != null && owner.name != TEXT_CLASS) owner = owner.superclass
                val text = owner ?: return null
                val float = Float::class.javaPrimitiveType
                TextMembers(
                    textLayout = text.getDeclaredField("mTextLayout").apply { isAccessible = true },
                    getLeft = text.getMethod("getLeft", float, float),
                    getTop = text.getMethod("getTop", float, float),
                    getWidth = text.getMethod("getWidth"),
                    getHeight = text.getMethod("getHeight"),
                    rendererController = text.getMethod("getRendererController"),
                    getColor = text.getMethod("getColor").takeIf { it.returnType == Int::class.javaPrimitiveType } ?: return null,
                    getAlpha = text.getMethod("getAlpha").takeIf { it.returnType == Int::class.javaPrimitiveType } ?: return null,
                )
            }.getOrNull()
        }
    }

    /**
     * 卡片上歌词显不显示、为什么，写进运行状态日志。来源对不上时带上两边的包名和歌名，
     * 这是「收到了歌词但卡片不显示」最常见的原因。
     */
    private fun reportCard(card: Card, state: LyricCardState, line: LyricLineUpdate?, takenOver: Boolean, nativeMode: Boolean) {
        val key = if (card.stock) "lyric.stock_card" else "lyric.theme_card"
        val feed = card.fedLrc?.let { "fed source=${card.fedSource?.stateName ?: "unknown"} lines=${card.fedLines}" }
            ?: if (card.hostRawChecked && card.hostHasLyric) "host_lyric" else "none"
        report(if (card.stock) "lyric.native_feed" else "lyric.theme_native_feed", feed)
        if (takenOver) {
            report(key, "taken_over_by_music_card")
            return
        }
        if (nativeMode) {
            report(key, "native_lyric_page")
            return
        }
        val verdict = RearLyricPolicy.verdict(line, state)
        val value = if (verdict == LyricVerdict.OTHER_SOURCE && line != null) {
            "${verdict.stateName} lyric_publisher=${line.session.publisher ?: "none"} card_package=${state.cardPackage ?: "none"} " +
                "lyric_title=${RearLyricPolicy.titleForState(line.title, line)} " +
                "card_title=${RearLyricPolicy.titleForState(state.cardTitle, line)}"
        } else if (verdict == LyricVerdict.SHOWING) {
            "${verdict.stateName} source=${line?.source?.stateName ?: "unknown"}"
        } else {
            verdict.stateName
        }
        report(key, value)
    }

    private fun report(key: String, value: String) {
        RuntimeStateReporter.report(synchronized(lock) { module }, key, value)
    }

    /** 在 [delay] 毫秒后按时间轴刷新一次；已经排了更早的就不动。主线程调用。 */
    private fun scheduleTick(delay: Long) {
        val at = SystemClock.uptimeMillis() + delay
        if (tickAt != 0L && tickAt <= at) return
        main.removeCallbacks(timelineTick)
        tickAt = at
        main.postAtTime(timelineTick, at)
    }

    private fun isTracked(element: Any): Boolean = synchronized(lock) { cards.containsKey(element) }

    private fun reflection(): Reflection? = synchronized(lock) {
        if (reflection != null || reflectionFailed) return reflection
        val cards = cards.keys.firstOrNull() ?: return null
        reflection = runCatching { Reflection.of(cards.javaClass) }.getOrNull()
        if (reflection == null) {
            reflectionFailed = true
            log(Log.WARN, "Rear lyric disabled: MusicControlScreenElement members missing")
            report("lyric.host", "disabled: MusicControlScreenElement members missing")
        }
        reflection
    }

    private fun runOnMain(block: () -> Unit) {
        val safe = { runCatching(block).onFailure { log(Log.DEBUG, "Rear lyric task failed: $it") } }
        if (Looper.myLooper() == Looper.getMainLooper()) safe() else main.post { safe() }
    }

    private fun log(level: Int, message: String) {
        val current = synchronized(lock) { module }
        if (current != null) runCatching { current.log(level, TAG, message) } else Log.println(level, TAG, message)
    }

    private data class Quad(val card: Card, val candidates: List<LyricLineUpdate>, val resumed: Boolean, val aod: Boolean)

    /** 当前播放进度（毫秒）和播放速度。 */
    private class Progress(val position: Long, val speed: Float)

    /** MusicControlScreenElement 上要用到的成员，全部是 MAML 稳定名；缺任何一个整个功能不工作。 */
    private class Reflection(
        private val titleVar: Field,
        private val artistVar: Field,
        private val lyricCurrentVar: Field,
        private val musicController: Field,
        private val playingField: Field,
        private val nativeLyric: Field?,
        private val resumedField: Field?,
        private val isVisible: Method,
        private val requestUpdate: Method,
        private val rendererController: Method?,
        private val controllerRequestUpdate: Method?,
        private val setValue: Method,
        private val getString: Method,
        private val metadataField: Field?,
        private val handleLyric: Method?,
        private val parseLyric: Method?,
        private val getVariables: Method?,
    ) {
        /** 卡片当前的元数据（宿主在 handleLyric 之前写入）。 */
        fun metadata(element: Any): MediaMetadata? =
            runCatching { metadataField?.get(element) as? MediaMetadata }.getOrNull()

        /** 让宿主按 [metadata] 重新读一次歌词，返回宿主的结果（歌词有没有变）；方法不存在返回 false。 */
        fun handleLyric(element: Any, metadata: MediaMetadata): Boolean =
            handleLyric?.invoke(element, metadata) == true

        /** 用宿主的解析器解析 [raw]，返回句数；解析器不可用返回 null。 */
        fun parseLyricSize(raw: String): Int? {
            val method = parseLyric ?: return null
            val lyric = runCatching { method.invoke(null, raw) }.getOrElse { return null } ?: return 0
            return runCatching { lyric.javaClass.getMethod("size").invoke(lyric) as? Int }.getOrNull()
        }

        /** 根变量 [name]（[NativeLyricTemplate.FLAG_VAR] 等）写成 [on]；值没变或写不了返回 false。 */
        fun setRootFlag(element: Any, name: String, on: Boolean): Boolean {
            val variables = variables(element) ?: return false
            val value = if (on) 1.0 else 0.0
            if (readDouble(variables, name) == value) return false
            variables.javaClass.getMethod("put", String::class.java, Double::class.javaPrimitiveType)
                .invoke(variables, name, value)
            return true
        }

        /**
         * 模板的沉浸式歌词页会接手这个 App 的歌词：宿主「沉浸式歌词」开关开着，并且 App 在名单里
         * （[flag] 是我们刚写的名单开关，模板要到下一帧才重新判断，先按它算）。
         */
        fun templateLyricPage(element: Any, flag: Boolean): Boolean {
            val variables = variables(element) ?: return false
            if (readDouble(variables, NativeLyricTemplate.IMMERSIVE_ENABLED_VAR) != 1.0) return false
            return flag || readDouble(variables, NativeLyricTemplate.APP_SUPPORTED_VAR) == 1.0
        }

        /** 调试日志：模板歌词页相关变量和宿主当前歌词的句数。 */
        fun describeNative(element: Any): String {
            val variables = variables(element)
            fun read(name: String) = variables?.let { readDouble(it, name) }?.toInt()
            val hostLines = runCatching {
                nativeLyric?.get(element)?.let { it.javaClass.getMethod("size").invoke(it) as? Int } ?: 0
            }.getOrNull()
            return "[flag=${read(NativeLyricTemplate.FLAG_VAR)} aodAnim=${read(NativeLyricTemplate.AOD_ANIM_VAR)} supported=${read(NativeLyricTemplate.APP_SUPPORTED_VAR)} " +
                "immersive=${read(NativeLyricTemplate.IMMERSIVE_ENABLED_VAR)} page=${read("isLyricPage")} hostLines=$hostLines " +
                "hostCurrent='${runCatching { lyricCurrentVar.get(element)?.let { getString.invoke(it) } }.getOrNull()}']"
        }

        /** 卡片模板里叫 [name] 的元素；找不到返回 null。 */
        fun findInRoot(element: Any, name: String): Any? = runCatching {
            val root = element.javaClass.getMethod("getRoot").invoke(element) ?: return@runCatching null
            root.javaClass.getMethod("findElement", String::class.java).invoke(root, name)
        }.getOrNull()

        /** 调试日志：模板里 `music_control.music_position`（宿主自己的播放进度）。 */
        fun hostPosition(element: Any): Double? = variables(element)?.let { readDouble(it, "music_control.music_position") }

        /** 宿主换句用的进度提前量（模板 `lyricOffset`）；取不到按 0。 */
        fun hostLyricOffset(element: Any): Long = runCatching {
            element.javaClass.getMethod("getLyricOffset").invoke(element) as? Long
        }.getOrNull() ?: 0L

        private fun variables(element: Any): Any? = runCatching { getVariables?.invoke(element) }.getOrNull()

        /** 数值变量的当前值；模板里没有这个变量返回 null。 */
        private fun readDouble(variables: Any, name: String): Double? = runCatching {
            val type = variables.javaClass
            if (type.getMethod("existsDouble", String::class.java).invoke(variables, name) != true) return@runCatching null
            val index = type.getMethod("registerDoubleVariable", String::class.java).invoke(variables, name) as Int
            type.getMethod("getDouble", Int::class.javaPrimitiveType).invoke(variables, index) as? Double
        }.getOrNull()

        fun artist(element: Any): String? = artistVar.get(element)?.let { getString.invoke(it) as? String }

        /** 卡片歌名行变量（music_control.title）当前的值；和 [title]（元数据里的歌名）不同。 */
        fun titleText(element: Any): String? = titleVar.get(element)?.let { getString.invoke(it) as? String }

        fun setTitleText(element: Any, value: String) {
            titleVar.get(element)?.let { setValue.invoke(it, value) }
        }

        fun setArtist(element: Any, value: String) {
            artistVar.get(element)?.let { setValue.invoke(it, value) }
        }

        /** 写 lyric_current；值没变或变量不存在返回 false。 */
        fun setLyricCurrent(element: Any, value: String): Boolean {
            val variable = lyricCurrentVar.get(element) ?: return false
            if (getString.invoke(variable) as? String == value) return false
            setValue.invoke(variable, value)
            return true
        }

        fun hasNativeLyric(element: Any): Boolean = nativeLyric?.get(element) != null

        fun playing(element: Any): Boolean = playingField.getBoolean(element)

        fun visible(element: Any): Boolean {
            if (isVisible.invoke(element) != true) return false
            // 根暂停（卡片不在前台）时不写；字段缺失时只看可见性。
            return resumedField?.getBoolean(element) ?: true
        }

        fun title(element: Any): String? = runCatching {
            (metadataField?.get(element) as? android.media.MediaMetadata)
                ?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)
        }.getOrNull()

        /**
         * 卡片绑定的 MediaController 的进度快照（PlaybackState 里的位置和最后更新时刻），由调用方外推。
         * 拿不到或位置未知返回 null。
         */
        fun progress(element: Any): ProgressAnchor? = runCatching {
            val controller = musicController.get(element) ?: return@runCatching null
            val media = controller.javaClass.getMethod("getMediaController").invoke(controller)
                as? android.media.session.MediaController ?: return@runCatching null
            val playback = media.playbackState ?: return@runCatching null
            if (playback.position < 0) return@runCatching null
            ProgressAnchor(
                position = playback.position,
                speed = playback.playbackSpeed,
                elapsedAt = playback.lastPositionUpdateTime,
                playing = playback.state == android.media.session.PlaybackState.STATE_PLAYING,
            )
        }.getOrNull()

        /** 元数据里的媒体时长；拿不到返回 -1。 */
        fun duration(element: Any): Long = runCatching {
            (metadataField?.get(element) as? android.media.MediaMetadata)
                ?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION)
        }.getOrNull() ?: -1L

        fun clientPackage(element: Any): String? {
            val controller = musicController.get(element) ?: return null
            return runCatching {
                controller.javaClass.getMethod("getClientPackageName").invoke(controller) as? String
            }.getOrNull()
        }

        /**
         * 要求重绘一帧。`ScreenElement.requestUpdate()` 只唤醒渲染循环、不置「需要重绘」，AOD 下帧率几乎为 0，
         * 唤醒后发现不需要画又睡了，要等下一次定时刷新（歌词晚到、刚画出来就被下一句盖掉）。
         * `RendererController.requestUpdate()` 会置 mShouldUpdate，下一帧一定重绘；拿不到时退回元素的。
         */
        fun requestUpdate(element: Any) {
            val controller = rendererController?.let { runCatching { it.invoke(element) }.getOrNull() }
            if (controller != null && controllerRequestUpdate != null) {
                controllerRequestUpdate.invoke(controller)
            } else {
                requestUpdate.invoke(element)
            }
        }

        companion object {
            fun of(elementClass: Class<*>): Reflection? {
                var owner: Class<*>? = elementClass
                while (owner != null && owner.name != MUSIC_CONTROL_CLASS) owner = owner.superclass
                val music = owner ?: return null
                fun field(cls: Class<*>, name: String): Field? {
                    var c: Class<*>? = cls
                    while (c != null) {
                        runCatching { c.getDeclaredField(name) }.getOrNull()?.let {
                            it.isAccessible = true
                            return it
                        }
                        c = c.superclass
                    }
                    return null
                }
                val artistVar = field(music, "mArtistVar") ?: return null
                val titleVar = field(music, "mTitleVar") ?: return null
                val lyricVar = field(music, "mLyricCurrentVar") ?: return null
                val controller = field(music, "mMusicController") ?: return null
                val playing = field(music, "mPlaying")?.takeIf { it.type == Boolean::class.javaPrimitiveType }
                    ?: return null
                val variableClass = artistVar.type
                val setValue = runCatching { variableClass.getMethod("set", Any::class.java) }.getOrNull()
                    ?: return null
                val getString = runCatching { variableClass.getMethod("getString") }.getOrNull() ?: return null
                val isVisible = runCatching { music.getMethod("isVisible") }.getOrNull() ?: return null
                val requestUpdate = runCatching { music.getMethod("requestUpdate") }.getOrNull() ?: return null
                val rendererController = runCatching { music.getMethod("getRendererController") }.getOrNull()
                val controllerRequestUpdate = rendererController?.let { getter ->
                    runCatching { getter.returnType.getMethod("requestUpdate") }.getOrNull()
                }
                return Reflection(
                    titleVar = titleVar,
                    artistVar = artistVar,
                    lyricCurrentVar = lyricVar,
                    musicController = controller,
                    playingField = playing,
                    nativeLyric = field(music, "mLyric"),
                    resumedField = field(music, "mResumed")?.takeIf { it.type == Boolean::class.javaPrimitiveType },
                    isVisible = isVisible,
                    requestUpdate = requestUpdate,
                    rendererController = rendererController,
                    controllerRequestUpdate = controllerRequestUpdate,
                    setValue = setValue,
                    getString = getString,
                    metadataField = field(music, "mMetadata"),
                    // 下面三项只有新版宿主（沉浸式歌词页）才用得到，缺了只是不给宿主送歌词。
                    handleLyric = runCatching {
                        music.getDeclaredMethod("handleLyric", MediaMetadata::class.java).apply { isAccessible = true }
                    }.getOrNull(),
                    parseLyric = runCatching {
                        Class.forName(LYRIC_PARSER_CLASS, false, music.classLoader)
                            .getMethod("parseLyric", String::class.java)
                            .takeIf { java.lang.reflect.Modifier.isStatic(it.modifiers) }
                    }.getOrNull(),
                    getVariables = runCatching { music.getMethod("getVariables") }.getOrNull(),
                )
            }
        }
    }
}
