package hook.HyperBackscreen.rearmusic

import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import hook.HyperBackscreen.bridge.PrefsBridge
import hook.HyperBackscreen.common.BackgroundTasks
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.common.RuntimeStateReporter
import hook.HyperBackscreen.lyric.LyricAppSetting
import hook.HyperBackscreen.lyric.LyricAppSettings
import hook.HyperBackscreen.lyric.LyricLineUpdate
import hook.HyperBackscreen.lyric.LyricStyle
import hook.HyperBackscreen.lyric.LyricVerdict
import hook.HyperBackscreen.lyric.ProgressAnchor
import hook.HyperBackscreen.lyric.RearLyricPolicy
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap

/**
 * Farside 音乐卡片：接管背屏自带音乐卡片的画面。
 *
 * 宿主仍然负责卡片的创建与移除（音乐白名单、自动移除）、MediaSession 接入和息屏命令；MAML 的
 * `MusicControlScreenElement` 继续收播放状态。这里只做三件事：
 *
 * 1. `MamlView.initMamlview` 之后，如果根节点里有背屏自带音乐卡片的 MusicControl，就把
 *    [RearMusicCardView] 加进这个 MamlView、盖住 MAML 的绘制层，并暂停该根节点的渲染循环；
 * 2. 把 MusicControl 的播放信息、SuperLyric 歌词、息屏与前后台状态推给视图；
 * 3. 按钮动作交还 MusicControl（`onButtonDown/Up`），和原卡片按钮走同一条路。
 *
 * 开关关掉时摘下视图、恢复 MAML 绘制。任何反射失败都只让原卡片保持原样，不抛给宿主。
 * 除特别说明外都在背屏中心主线程调用。
 */
internal object RearMusicCardHost {
    private const val TAG = Constants.LOG_TAG
    private const val MUSIC_CONTROL_CLASS = "com.miui.maml.elements.MusicControlScreenElement"

    private class Candidate(
        val view: WeakReference<ViewGroup>,
        val root: WeakReference<Any>,
        val element: WeakReference<Any>,
    ) {
        var card: RearMusicCardView? = null
        var hiddenInner: WeakReference<View>? = null
        /** 宿主已经销毁这张卡片的 MusicControl。 */
        var finished = false
    }

    private val main by lazy { Handler(Looper.getMainLooper()) }
    /** 每个宿主 MamlView（背屏自带音乐卡片）一条记录，不论开关是否打开，开关打开时据此挂载。 */
    private val candidates = WeakHashMap<ViewGroup, Candidate>()
    /** 已接管的根节点：它们的 selfResume 被拦下，渲染循环保持暂停。 */
    private val heldRoots = java.util.Collections.newSetFromMap(WeakHashMap<Any, Boolean>())

    private var module: XposedModule? = null
    private var reflection: Reflection? = null
    private var reflectionFailed = false
    /** 各歌词来源最近一次的歌词，最近收到的在前；按卡片正在播放的 App 挑一份（[RearLyricPolicy.pickLine]）。 */
    private var lyricCandidates: List<LyricLineUpdate> = emptyList()
    private var lyricEnabled = false
    private var lyricInAod = false
    private var lyricStyle = LyricStyle()
    private var lyricApps: Map<String, LyricAppSetting> = emptyMap()
    private var launcherResumed = false
    private var aod = false

    fun install(module: XposedModule) {
        this.module = module
    }

    // ================= 宿主事件 =================

    /** `MamlView.initMamlview(context, root)` 之后。[element] 是根节点里背屏自带音乐卡片的 MusicControl。 */
    fun onMamlViewInit(view: Any, root: Any, element: Any) {
        runOnMain {
            val group = view as? ViewGroup ?: return@runOnMain
            val candidate = Candidate(WeakReference(group), WeakReference(root), WeakReference(element))
            candidates[group]?.let { detach(it) }
            candidates[group] = candidate
            val enabled = isEnabled()
            report("music_card.enabled", enabled.toString())
            if (enabled) attach(candidate)
            updateAccent(element)
            refreshCardColors()
        }
    }

    /** MusicControl 的元数据、封面、播放状态、可见性变化。 */
    fun onElementChanged(element: Any) {
        runOnMain {
            val mine = candidates.values.filter { it.element.get() === element }
            mine.forEach(::pushTrack)
            if (mine.isNotEmpty()) {
                updateAccent(element)
                refreshCardColors()
            }
        }
    }

    /** MusicControl 销毁（宿主移除了音乐卡片）。 */
    fun onElementFinished(element: Any) {
        runOnMain {
            candidates.values.forEach { if (it.element.get() === element) it.finished = true }
            if (accentElement?.get() === element) {
                main.removeCallbacks(clearAccent)
                clearAccent.run()
            }
            refreshCardColors()
        }
    }

    /**
     * Farside 音乐卡片的背景颜色变了，或者卡片进出了窗口：更新电量环。放到下一个消息里读，
     * 离开窗口的回调里卡片还算在窗口上。
     */
    fun onCardPresenceChanged() {
        main.removeCallbacks(refreshCard)
        main.post(refreshCard)
    }

    private val refreshCard = Runnable {
        runCatching(::refreshCardColors).onFailure { log(Log.DEBUG, "Rear music card colors failed: $it") }
    }

    /** 歌词长按后由卡片接管的这串触摸。只在主线程读写，每次按下时清掉。 */
    private var touchClaimed = false

    /** 卡片要接管当前这串触摸（长按歌词后拖动、浏览歌词时再次拖动）：之后的事件不再经过宿主手势管理器。 */
    fun claimTouch() {
        if (hook.HyperBackscreen.BuildConfig.DEBUG && !touchClaimed) log(Log.INFO, "Rear music card claimed touch")
        touchClaimed = true
    }

    /**
     * `SubScreenLauncher.dispatchTouchEvent` 的入口。返回 null 表示交给宿主照常处理。
     *
     * 宿主先把事件交给自己的手势管理器，智能助理面板里上下滑是切换卡片，一认出竖滑就给卡片发 CANCEL，
     * 卡片收不到拖动。卡片接管后，这串触摸剩下的事件按 Activity.dispatchTouchEvent 的默认流程直接分发给
     * View 树（必须走 Window.superDispatchTouchEvent，decorView 会再回到这个 Hook）。
     */
    @JvmStatic
    fun dispatchLauncherTouch(activity: android.app.Activity, event: android.view.MotionEvent): Boolean? {
        val action = event.actionMasked
        if (action == android.view.MotionEvent.ACTION_DOWN) {
            touchClaimed = false
            return null
        }
        if (!touchClaimed) return null
        val end = action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL
        return try {
            val window = activity.window ?: return null
            window.superDispatchTouchEvent(event) || activity.onTouchEvent(event)
        } catch (error: Throwable) {
            log(Log.DEBUG, "Rear music card touch dispatch failed: $error")
            touchClaimed = false
            null
        } finally {
            if (end) touchClaimed = false
        }
    }

    /** 宿主根节点要恢复渲染：已接管的根节点返回 true（拦下）。任意线程。 */
    fun shouldHoldPaused(root: Any): Boolean = synchronized(heldRoots) { root in heldRoots }

    /**
     * MamlView 收到命令（发出前）。只观察不拦截：enterAod / exitAod 切换息屏画面，
     * pause / resume 跟随卡片在背屏桌面上是否显示。
     */
    fun onMamlCommand(view: Any, command: String) {
        val candidate = candidates[view as? ViewGroup ?: return] ?: return
        val card = candidate.card ?: return
        when (command) {
            "enterAod" -> { aod = true; card.setAod(true, lyricInAod, animate = true) }
            "exitAod" -> { aod = false; card.setAod(false, lyricInAod, animate = true) }
            "pause" -> card.setActive(false)
            "resume" -> card.setActive(launcherResumed)
        }
    }

    fun onLauncherResumed() {
        runOnMain {
            launcherResumed = true
            forEachCard { it.setActive(true) }
        }
    }

    fun onLauncherPaused() {
        runOnMain {
            launcherResumed = false
            forEachCard { it.setActive(false) }
        }
    }

    /** 歌词开关、息屏歌词开关、歌词设置或各来源最近的歌词变化（由 RearLyricHost 转发，最近收到的在前）。 */
    fun onLyricState(
        lines: List<LyricLineUpdate>,
        enabled: Boolean,
        showInAod: Boolean,
        style: LyricStyle,
        apps: Map<String, LyricAppSetting>,
    ) {
        runOnMain {
            lyricCandidates = lines
            lyricEnabled = enabled
            lyricStyle = style
            lyricApps = apps
            val aodChanged = lyricInAod != showInAod
            lyricInAod = showInAod
            candidates.values.forEach { candidate ->
                val card = candidate.card ?: return@forEach
                card.setStyle(style, enabled)
                pushLyrics(candidate, card)
                if (aodChanged) card.setAod(aod, lyricInAod, animate = false)
            }
        }
    }

    /** 开关变化（同步广播）。 */
    fun setEnabled(enabled: Boolean) {
        PrefsBridge.setRemoteBooleanOverride(Constants.KEY_REAR_MUSIC_CARD, enabled)
        report("music_card.enabled", enabled.toString())
        runOnMain {
            // 用户重新打开开关：允许再试一次。
            if (enabled) suspended = false
            candidates.values.toList().forEach { if (enabled) attach(it) else detach(it) }
            refreshCardColors()
        }
    }

    /** 取色方式变化（同步广播）。 */
    fun setColor(value: String) {
        val color = RearMusicCardColor.fromPref(value)
        PrefsBridge.setRemoteStringOverride(Constants.KEY_REAR_MUSIC_CARD_COLOR, color.prefValue)
        report("music_card.color", color.prefValue)
        runOnMain { forEachCard { it.setColor(color) } }
    }

    /** 「进度条」变化（同步广播）。 */
    fun setProgressBar(enabled: Boolean) {
        PrefsBridge.setRemoteBooleanOverride(Constants.KEY_REAR_MUSIC_CARD_PROGRESS, enabled)
        report("music_card.progress", enabled.toString())
        runOnMain { forEachCard { it.setProgressBar(enabled) } }
    }

    /** 这个 MusicControl 元素所在的卡片是否已被接管（RearLyricHost 据此不再改写原卡片的文字）。 */
    fun isTakenOver(element: Any): Boolean =
        candidates.values.any { it.card != null && it.element.get() === element }

    // ================= 挂载 =================

    /**
     * 卡片绘制出错：摘下、恢复原卡片，本进程内不再挂载（直到开关重新打开），避免每次显示都出错一次。
     */
    private fun onCardFailed(card: RearMusicCardView, error: Throwable) {
        log(Log.WARN, "Rear music card failed, falling back to the stock card: $error")
        report("music_card.attach", "suspended after draw failure: ${error.javaClass.simpleName}")
        suspended = true
        candidates.values.filter { it.card === card }.forEach(::detach)
        refreshCardColors()
    }

    /** 本进程里绘制出过错：不再自动挂载。 */
    private var suspended = false

    private fun attach(candidate: Candidate) {
        if (candidate.card != null || suspended) return
        val group = candidate.view.get() ?: return
        val root = candidate.root.get() ?: return
        val element = candidate.element.get() ?: return
        val refl = reflection(element) ?: return
        // 挂载后马上取背景配色，小米取色要先拿到宿主的类加载器。
        HostMiPalette.bind(element.javaClass.classLoader)
        try {
            val inner = refl.innerView(group)
            val card = RearMusicCardView(
                group.context,
                onControl = { name -> press(candidate, name) },
                onSeek = { position -> seek(candidate, position) },
                onFailure = { failedCard, error -> onCardFailed(failedCard, error) },
            )
            group.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            inner?.visibility = View.INVISIBLE
            candidate.hiddenInner = inner?.let { WeakReference(it) }
            candidate.card = card
            synchronized(heldRoots) { heldRoots += root }
            refl.selfPause(root)
            card.setAod(aod, lyricInAod, animate = false)
            card.setStyle(lyricStyle, lyricEnabled)
            applyDisplayOptions(card)
            card.setActive(launcherResumed && group.isShown)
            pushTrack(candidate)
            pushLyrics(candidate, card)
            log(Log.INFO, "Rear music card attached")
            report("music_card.attach", "attached")
        } catch (error: Throwable) {
            log(Log.WARN, "Rear music card attach failed: $error")
            report("music_card.attach", "attach_failed: ${error.javaClass.simpleName}")
            detach(candidate)
        }
    }

    private fun detach(candidate: Candidate) {
        val card = candidate.card
        val root = candidate.root.get()
        candidate.card = null
        if (root != null) synchronized(heldRoots) { heldRoots -= root }
        runCatching {
            (card?.parent as? ViewGroup)?.removeView(card)
            candidate.hiddenInner?.get()?.visibility = View.VISIBLE
            candidate.hiddenInner = null
            // 卡片正在显示时恢复 MAML 渲染；没显示时等宿主下次 resume。
            val group = candidate.view.get()
            if (root != null && group != null && group.isShown) reflection?.selfResume(root)
        }.onFailure { log(Log.DEBUG, "Rear music card detach failed: $it") }
        if (card != null) {
            log(Log.INFO, "Rear music card detached")
            if (!suspended) report("music_card.attach", "detached")
        }
    }

    // ================= 数据 =================

    private fun pushTrack(candidate: Candidate) {
        val card = candidate.card ?: return
        val element = candidate.element.get() ?: return
        val refl = reflection ?: return
        runCatching {
            val metadata = refl.metadata(element)
            val controller = refl.mediaController(element)
            val playback = controller?.playbackState
            card.setTrack(
                RearMusicCardView.Track(
                    title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE),
                    artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                        ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
                    album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM),
                    packageName = refl.clientPackage(element),
                    playing = refl.playing(element),
                    duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
                    anchor = playback?.takeIf { it.position >= 0 }?.let {
                        ProgressAnchor(it.position, it.playbackSpeed, it.lastPositionUpdateTime, it.state == PlaybackState.STATE_PLAYING)
                    },
                    artwork = metadata?.let { artworkOf(it) },
                    seekable = playback != null && (playback.actions and PlaybackState.ACTION_SEEK_TO) != 0L,
                )
            )
            pushLyrics(candidate, card)
        }.onFailure { log(Log.DEBUG, "Rear music card track update failed: $it") }
    }

    private fun artworkOf(metadata: MediaMetadata): Bitmap? =
        metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

    private fun pushLyrics(candidate: Candidate, card: RearMusicCardView) {
        if (!lyricEnabled || lyricCandidates.isEmpty()) {
            report("music_card.lyrics", (if (!lyricEnabled) LyricVerdict.DISABLED else LyricVerdict.NO_LYRIC).stateName)
            card.setLyrics(null)
            return
        }
        val element = candidate.element.get() ?: return
        val refl = reflection ?: return
        val cardPackage = refl.clientPackage(element)
        val title = refl.metadata(element)?.getString(MediaMetadata.METADATA_KEY_TITLE)
        val appSetting = LyricAppSettings.of(lyricApps, cardPackage)
        val line = RearLyricPolicy.pickLine(lyricCandidates, cardPackage, title, appSetting.source) ?: run {
            // 这个 App 指定的来源还没有歌词：其它来源的不用。
            report("music_card.lyrics", LyricVerdict.NO_LYRIC.stateName)
            card.setLyrics(null)
            return
        }
        // 卡片停在封面模式、点封面不切换，就是这里的结果不是 showing。
        val verdict = RearLyricPolicy.musicCardVerdict(lyricEnabled, line, cardPackage, title)
        report(
            "music_card.lyrics",
            if (verdict == LyricVerdict.SHOWING) {
                "${verdict.stateName} source=${line.source?.stateName ?: "unknown"} " +
                    "document_lines=${line.document?.lines?.size ?: 0}"
            } else {
                "${verdict.stateName} lyric_publisher=${line.session.publisher ?: "none"} card_package=${cardPackage ?: "none"} " +
                    "lyric_title=${line.document?.title ?: line.title ?: "none"} " +
                    "card_title=${RearLyricPolicy.titleForState(title, line)}"
            },
        )
        if (!RearLyricPolicy.belongsToCard(line, cardPackage, title)) {
            card.setLyrics(null)
            return
        }
        val document = line.document
        if (hook.HyperBackscreen.BuildConfig.DEBUG && document !== lastLoggedDocument) {
            lastLoggedDocument = document
            log(
                Log.INFO,
                "Rear music card lyrics: pub=${line.session.publisher} lines=${document?.lines?.size} " +
                    "wordTimed=${document?.lines?.count { it.wordTimed }} " +
                    "translated=${document?.lines?.count { !it.translation.isNullOrBlank() }} title=${document?.title}",
            )
        }
        card.setLyrics(
            RearMusicCardView.Lyrics(
                document = document,
                singleLine = RearLyricPolicy.normalize(line.text),
                anchor = line.anchor,
                offsetMs = appSetting.offsetMs,
            )
        )
    }

    /** 调试日志去重：同一份歌词只记一次。 */
    private var lastLoggedDocument: Any? = null

    /**
     * 按取色方式 [source] 取背景配色：放后台线程，结果回到主线程交给视图。小米取色取不出来时
     * （宿主没有取色库、签名变了）用封面主色。
     */
    fun prepareBackdrop(card: RearMusicCardView, artwork: Bitmap?, source: RearMusicCardColor, animate: Boolean) {
        if (artwork == null) {
            card.applyBackdrop(null, source, null, animate)
            return
        }
        val target = WeakReference(card)
        fun apply(colors: BackdropColors?) {
            target.get()?.applyBackdrop(artwork, source, colors, animate)
        }
        fun coverColors() = coverAssets.get(artwork) { assets -> apply(assets?.colors) }
        when (source) {
            RearMusicCardColor.COVER -> coverColors()
            RearMusicCardColor.MIPALETTE ->
                miPaletteColors.get(artwork) { colors -> if (colors != null) apply(colors) else coverColors() }
        }
    }

    /** 「封面主色」和「鲜艳色」：卡片背景和电量环用同一份，不重复计算。 */
    private val coverAssets = ArtworkCache("cover") { RearMusicBackdrop.prepare(it) }
    /** 卡片背景的小米取色。 */
    private val miPaletteColors = ArtworkCache("mipalette") { HostMiPalette.cardColors(it) }

    /** 最近一张封面的取色结果，[compute] 在后台线程执行。只在主线程使用。 */
    private class ArtworkCache<T : Any>(private val name: String, private val compute: (Bitmap) -> T?) {
        private inner class Request(val artwork: Bitmap) {
            val callbacks = mutableListOf<(T?) -> Unit>()
        }

        private var artwork = WeakReference<Bitmap>(null)
        private var result: T? = null
        private val pending = mutableListOf<Request>()

        /** [callback] 在主线程回来；同一张封面正在计算时合并到同一次。 */
        fun get(artwork: Bitmap, callback: (T?) -> Unit) {
            if (sameArtwork(this.artwork.get(), artwork)) {
                callback(result)
                return
            }
            pending.firstOrNull { sameArtwork(it.artwork, artwork) }?.let {
                it.callbacks += callback
                return
            }
            val request = Request(artwork).also { it.callbacks += callback }
            pending += request
            val submitted = runCatching {
                BackgroundTasks.execute {
                    val value = runCatching { compute(artwork) }
                        .onFailure { log(Log.DEBUG, "Rear music $name colors failed: $it") }
                        .getOrNull()
                    main.post { finish(request, value) }
                }
            }.isSuccess
            if (!submitted) finish(request, null)
        }

        private fun finish(request: Request, value: T?) {
            pending -= request
            artwork = WeakReference(request.artwork)
            result = value
            request.callbacks.forEach { callback ->
                runCatching { callback(value) }.onFailure { log(Log.DEBUG, "Rear music palette callback failed: $it") }
            }
        }
    }

    /**
     * 两张封面是否是同一张：有的播放器每次刷新元数据都给一个新的 Bitmap 对象，内容不变，
     * 按像素比较，避免同一张封面反复取色、卡片背景反复淡入淡出。
     */
    private fun sameArtwork(a: Bitmap?, b: Bitmap?): Boolean {
        if (a == null || b == null) return false
        if (a === b) return true
        if (a.isRecycled || b.isRecycled || a.width != b.width || a.height != b.height) return false
        return runCatching { a.sameAs(b) }.getOrDefault(false)
    }

    // ================= 电量环取色 =================

    /** 决定电量环颜色的那张音乐卡片（正在播放的那张）。 */
    private var accentElement: WeakReference<Any>? = null
    private var accentArtwork = WeakReference<Bitmap>(null)
    private val clearAccent = Runnable {
        accentElement = null
        accentArtwork = WeakReference(null)
        miPaletteArtwork = WeakReference(null)
        RearMusicAccent.publish(null)
        refreshCardColors()
        if (hook.HyperBackscreen.BuildConfig.DEBUG) log(Log.INFO, "Rear music accent cleared")
    }

    /**
     * 卡片在播放：取封面颜色发布给电量环；停止播放：稍等一会儿再撤掉颜色（切歌时播放状态会短暂变成暂停，
     * 不让电量环来回闪）。正在播放但封面还没到时保持原来的颜色，封面到了再换。
     */
    private fun updateAccent(element: Any) {
        val refl = reflection(element) ?: return
        HostMiPalette.bind(element.javaClass.classLoader)
        if (RearMusicAccent.miPaletteRequest == null) RearMusicAccent.miPaletteRequest = ::requestMiPalette
        val playing = runCatching { refl.playing(element) }.getOrDefault(false)
        if (!playing) {
            if (accentElement?.get() === element) {
                main.removeCallbacks(clearAccent)
                main.postDelayed(clearAccent, ACCENT_RELEASE_MS)
            }
            return
        }
        main.removeCallbacks(clearAccent)
        accentElement = WeakReference(element)
        val artwork = runCatching { refl.metadata(element)?.let(::artworkOf) }.getOrNull() ?: return
        if (RearMusicAccent.colors != null && sameArtwork(accentArtwork.get(), artwork)) return
        accentArtwork = WeakReference(artwork)
        coverAssets.get(artwork) { assets ->
            // 计算期间又换了封面或停止播放：以后来的为准。
            if (accentArtwork.get() === artwork && accentElement != null) {
                RearMusicAccent.publish(assets?.let { RearMusicAccent.Colors(it.vivid) })
                if (hook.HyperBackscreen.BuildConfig.DEBUG) log(Log.INFO, "Rear music accent: vivid=${hex(assets?.vivid)}")
                requestMiPalette()
            }
        }
    }

    /**
     * 电量环要跟随的 Farside 音乐卡片：正在播放的那张；都没在播放时，是还显示在背屏桌面里的那张
     * （暂停后卡片还在，电量环继续和它同色）。
     */
    private fun cardInUse(): RearMusicCardView? {
        val playing = accentElement?.get()
        val live = candidates.values.filter { it.card != null && !it.finished }
        val candidate = live.firstOrNull { playing != null && it.element.get() === playing }
            ?: live.firstOrNull { it.card?.isAttachedToWindow == true }
        return candidate?.card
    }

    /** 把卡片此刻的颜色交给电量环；没有用 Farside 音乐卡片时撤掉。 */
    private fun refreshCardColors() {
        val palette = cardInUse()?.ringPalette
        if (palette == RearMusicAccent.card) return
        RearMusicAccent.publishCard(palette)
        if (hook.HyperBackscreen.BuildConfig.DEBUG) log(Log.INFO, "Rear music card colors for the ring: ${describe(palette)}")
    }

    private fun describe(palette: RearMusicAccent.Palette?): String = palette?.let {
        "base=${hex(it.base)} main=${hex(it.main)} second=${hex(it.second)} highlight=${hex(it.highlight)}"
    } ?: "none"

    private fun hex(color: Int?): String = color?.let { String.format("#%08X", it) } ?: "none"

    /**
     * 有订阅者要小米取色时，给当前封面算一次（[HostMiPalette]）。原生库不能并发：宿主取色已经放进同一把锁时马上算；
     * 锁的 Hook 没装上时等宿主卡片换歌时的五个取色任务跑完（[MIPALETTE_SETTLE_MS]）再算，免得把宿主卡片的颜色算错。
     */
    private fun requestMiPalette() {
        if (!RearMusicAccent.wantsMiPalette || !HostMiPalette.available) return
        val artwork = accentArtwork.get() ?: return
        val colors = RearMusicAccent.colors ?: return
        if (colors.miPalette != null || miPaletteArtwork.get() === artwork) return
        miPaletteArtwork = WeakReference(artwork)
        main.postDelayed({
            if (accentArtwork.get() !== artwork) return@postDelayed
            runCatching {
                BackgroundTasks.execute {
                    val palette = runCatching { HostMiPalette.ringPalette(artwork) }
                        .onFailure { log(Log.DEBUG, "MiPalette accent failed: $it") }
                        .getOrNull()
                    main.post { finishMiPalette(artwork, palette) }
                }
            }
        }, if (HostMiPalette.hostSerialized) 0L else MIPALETTE_SETTLE_MS)
    }

    private fun finishMiPalette(artwork: Bitmap, palette: RearMusicAccent.Palette?) {
        val colors = RearMusicAccent.colors
        if (accentArtwork.get() !== artwork || colors == null) return
        if (palette == null) {
            // 算不出来：允许下次再试。
            miPaletteArtwork = WeakReference(null)
            return
        }
        RearMusicAccent.publish(colors.copy(miPalette = palette))
        if (hook.HyperBackscreen.BuildConfig.DEBUG) log(Log.INFO, "Rear music accent MiPalette: ${describe(palette)}")
    }

    /** 已经开始算小米取色的那张封面（同一张封面只算一次）。 */
    private var miPaletteArtwork = WeakReference<Bitmap>(null)

    private const val ACCENT_RELEASE_MS = 1_500L
    private const val MIPALETTE_SETTLE_MS = 2_500L

    private fun press(candidate: Candidate, name: String) {
        val element = candidate.element.get() ?: return
        val refl = reflection ?: return
        runCatching { refl.press(element, name) }
            .onFailure { log(Log.DEBUG, "Rear music card button $name failed: $it") }
    }

    /**
     * 跳转进度：经卡片的 MediaController 发给播放器，稍后重读两次播放状态，让卡片拿到播放器回传的新进度。
     */
    private fun seek(candidate: Candidate, position: Long) {
        val element = candidate.element.get() ?: return
        val refl = reflection ?: return
        runCatching {
            val controls = refl.mediaController(element)?.transportControls ?: return
            controls.seekTo(position)
            if (hook.HyperBackscreen.BuildConfig.DEBUG) log(Log.INFO, "Rear music card seek to $position ms")
            SEEK_REFRESH_DELAYS.forEach { delay -> main.postDelayed({ pushTrack(candidate) }, delay) }
        }.onFailure { log(Log.DEBUG, "Rear music card seek failed: $it") }
    }

    private val SEEK_REFRESH_DELAYS = longArrayOf(400L, 1_500L)

    // ================= 工具 =================

    private fun isEnabled(): Boolean {
        val current = module ?: return false
        return runCatching { PrefsBridge.shouldUseRearMusicCard(current) }.getOrDefault(false)
    }

    /** 挂载时按偏好设置取色方式和进度条；读不到时保持卡片自己的默认值。 */
    private fun applyDisplayOptions(card: RearMusicCardView) {
        val current = module ?: return
        runCatching {
            val color = RearMusicCardColor.fromPref(PrefsBridge.readRearMusicCardColor(current))
            val progressBar = PrefsBridge.shouldShowRearMusicCardProgress(current)
            card.setColor(color)
            card.setProgressBar(progressBar)
            report("music_card.color", color.prefValue)
            report("music_card.progress", progressBar.toString())
        }.onFailure { log(Log.DEBUG, "Rear music card options failed: $it") }
    }

    private inline fun forEachCard(action: (RearMusicCardView) -> Unit) {
        candidates.values.forEach { candidate -> candidate.card?.let(action) }
    }

    private fun reflection(element: Any): Reflection? {
        if (reflection != null || reflectionFailed) return reflection
        reflection = runCatching { Reflection.of(element.javaClass) }.getOrNull()
        if (reflection == null) {
            reflectionFailed = true
            log(Log.WARN, "Rear music card disabled: MAML members missing")
            report("music_card.attach", "disabled: MAML members missing")
        }
        return reflection
    }

    private fun runOnMain(block: () -> Unit) {
        val safe = { runCatching(block).onFailure { log(Log.DEBUG, "Rear music card task failed: $it") } }
        if (Looper.myLooper() == Looper.getMainLooper()) safe() else main.post { safe() }
    }

    private fun report(key: String, value: String) {
        RuntimeStateReporter.report(module, key, value)
    }

    private fun log(level: Int, message: String) {
        val current = module
        if (current != null) runCatching { current.log(level, TAG, message) } else Log.println(level, TAG, message)
    }

    /** 用到的 MAML 成员，全部是未混淆的稳定名；缺任何一个就不接管。 */
    private class Reflection(
        private val metadataField: Field,
        private val playingField: Field,
        private val controllerField: Field,
        private val buttonDown: Method,
        private val buttonUp: Method,
        private val innerViewField: Field?,
    ) {
        fun metadata(element: Any): MediaMetadata? = metadataField.get(element) as? MediaMetadata

        fun playing(element: Any): Boolean = playingField.getBoolean(element)

        fun mediaController(element: Any): MediaController? {
            val controller = controllerField.get(element) ?: return null
            return runCatching { controller.javaClass.getMethod("getMediaController").invoke(controller) as? MediaController }
                .getOrNull()
        }

        fun clientPackage(element: Any): String? {
            val controller = controllerField.get(element) ?: return null
            return runCatching { controller.javaClass.getMethod("getClientPackageName").invoke(controller) as? String }
                .getOrNull()
        }

        fun press(element: Any, name: String) {
            buttonDown.invoke(element, name)
            buttonUp.invoke(element, name)
        }

        fun innerView(mamlView: Any): View? = innerViewField?.get(mamlView) as? View

        fun selfPause(root: Any) {
            root.javaClass.getMethod("selfPause").invoke(root)
        }

        fun selfResume(root: Any) {
            root.javaClass.getMethod("selfResume").invoke(root)
        }

        companion object {
            fun of(elementClass: Class<*>): Reflection? {
                var owner: Class<*>? = elementClass
                while (owner != null && owner.name != MUSIC_CONTROL_CLASS) owner = owner.superclass
                val music = owner ?: return null
                fun field(cls: Class<*>, name: String): Field? = runCatching {
                    cls.getDeclaredField(name).apply { isAccessible = true }
                }.getOrNull()
                val mamlView = runCatching {
                    Class.forName("com.miui.maml.component.MamlView", false, elementClass.classLoader)
                }.getOrNull()
                return Reflection(
                    metadataField = field(music, "mMetadata") ?: return null,
                    playingField = field(music, "mPlaying")?.takeIf { it.type == Boolean::class.javaPrimitiveType } ?: return null,
                    controllerField = field(music, "mMusicController") ?: return null,
                    buttonDown = runCatching { music.getMethod("onButtonDown", String::class.java) }.getOrNull() ?: return null,
                    buttonUp = runCatching { music.getMethod("onButtonUp", String::class.java) }.getOrNull() ?: return null,
                    innerViewField = mamlView?.let { field(it, "mView") },
                )
            }
        }
    }
}
