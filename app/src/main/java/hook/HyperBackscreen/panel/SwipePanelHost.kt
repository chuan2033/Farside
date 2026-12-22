package hook.HyperBackscreen.panel

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import hook.HyperBackscreen.BuildConfig
import hook.HyperBackscreen.bridge.DiagnosticLogStore
import hook.HyperBackscreen.common.Constants
import java.lang.ref.WeakReference
import kotlin.math.max

/**
 * 注入背屏 Activity 的原生快捷面板：负责打开、关闭、挂载位置和触摸分发。
 * 面板里显示什么见 [PanelTabs]，动画与手势见 [PanelEntrance]、[PanelDismissMotion]、[SwipeDismissCard]。
 *
 * 目标设备副屏为 976x596，左侧 0..296px 是贯穿全高的摄像头挖孔区。面板背景覆盖整块背屏，
 * 文字、开关等内容从安全区之后开始（[PanelLayoutMath.safeLeft]）。全部方法在主线程调用。
 */
object SwipePanelHost {
    private const val TAG = Constants.LOG_TAG
    private const val RESTART_TEXT_SP = 16f
    private const val MINIMUM_CONTENT_WIDTH_DP = 180
    /** 上滑之后这段时间内的卡片点击视为误触。 */
    private const val SWIPE_CLICK_SUPPRESS_MS = 120L

    @Volatile
    private var loadedModule = ModuleUpdateState(null, BuildConfig.VERSION_CODE.toLong())

    /** 记下框架加载的模块 APK。必须在打开面板之前调用，之后据此判断模块是否已被替换。 */
    @JvmStatic
    fun setLoadedModuleApkPath(apkPath: String?) {
        loadedModule = ModuleUpdateState(apkPath, BuildConfig.VERSION_CODE.toLong())
    }

    private var container: FrameLayout? = null
    private var panel: SwipeDismissCard? = null
    /** 面板顶部的提示行，面板不在屏幕上时为 null。 */
    private var panelStatus: TextView? = null
    private var hostActivity = WeakReference<Activity>(null)
    private val visiblePanelBounds = Rect()
    private var dismissing = false
    private var showGeneration = 0L

    private val motion = PanelDismissMotion()
    private val gestureExclusion = BottomGestureExclusion()

    private val dragListener = object : SwipeDismissCard.DragListener {
        override fun onDrag(card: View, distance: Float) = motion.drag(container, card, distance)

        override fun onRelease(card: View, distance: Float, upwardVelocity: Float) {
            val close = DismissMath.shouldClose(distance, upwardVelocity, card.height.toFloat(), card.context.dp(1))
            Log.d(TAG, "dismiss drag released: distance=$distance velocity=$upwardVelocity close=$close")
            if (close) dismiss("up", upwardVelocity) else motion.springBack(container, card)
        }

        override fun onCancel(card: View) = motion.springBack(container, card)
    }

    /** 从背屏卡片入口打开面板：从 [origin] 卡片的位置放大到整块面板。 */
    @JvmStatic
    fun show(activity: Activity, origin: View?) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (isShowing()) return

        removePanel(container)
        val decor = activity.window?.decorView as? ViewGroup ?: return
        val generation = ++showGeneration
        hostActivity = WeakReference(activity)

        decor.post {
            if (generation != showGeneration || hostActivity.get() !== activity) return@post
            if (activity.isFinishing || activity.isDestroyed) {
                clearReferences()
                return@post
            }
            attachPanel(activity, decor)
            val root = container ?: return@post
            val card = panel ?: return@post
            PanelEntrance.play(root, card, origin)
            Log.d(TAG, "Panel opened from card entry")
            DiagnosticLogStore.recordRemoteAsync(activity, "quick_panel opened source=app_card")
        }
    }

    @JvmStatic
    fun isShowing(): Boolean {
        val root = container ?: return false
        return !dismissing && root.isShown && root.isAttachedToWindow &&
            root.getGlobalVisibleRect(visiblePanelBounds)
    }

    @JvmStatic
    fun release(activity: Activity) {
        if (hostActivity.get() === activity) removePanel(container, "host_lifecycle")
    }

    /** 面板正在显示时把 [message] 提示在顶部，返回是否已显示。 */
    @JvmStatic
    fun showStatusIfShowing(message: String): Boolean {
        val status = panelStatus ?: return false
        if (!isShowing()) return false
        showPanelStatus(status, message)
        return true
    }

    /** 播放关闭动画并移除面板。[releaseVelocity] 是松手时手指向上的速度（px/s），收尾动画接着它走完。 */
    private fun dismiss(direction: String, releaseVelocity: Float = 0f) {
        val root = container ?: return
        if (dismissing) return
        dismissing = true
        DiagnosticLogStore.recordRemoteAsync(root.context, "quick_panel dismiss_requested direction=$direction")

        val card = panel
        if (card == null || card.height <= 0) {
            removePanel(root)
            return
        }
        card.animate().cancel()
        motion.close(root, card, releaseVelocity) { removePanel(root) }
    }

    private fun attachPanel(activity: Activity, decor: ViewGroup) {
        val root = PanelRoot(activity)
        val card = SwipeDismissCard(activity, dragListener).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP
            isClickable = true
        }
        fillPanel(activity, card)
        root.addView(card, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.BOTTOM))
        container = root
        panel = card
        dismissing = false

        val hostLayer = findLauncherContainer(decor)?.takeIf { it.visibility == View.VISIBLE }
        (hostLayer ?: decor).addView(root)
        Log.d(TAG, if (hostLayer != null) "Panel attached inside host launcher container" else "Panel attached to decor")
        root.requestFocus()
        gestureExclusion.apply(decor)
    }

    private fun fillPanel(activity: Activity, card: LinearLayout) {
        val restartRequired = needsScopeRestart(activity)
        val palette = PanelPalette.of(isDark(activity))
        val strings = PanelStrings(activity, allowModuleResources = !restartRequired)
        val safeLeft = resolveSafeLeft(activity)
        card.background = panelBackground(activity, palette)
        if (restartRequired) {
            card.addView(restartNotice(activity, palette, strings, safeLeft))
            Log.i(TAG, "Panel requires rear screen scope restart after module replacement")
            return
        }
        val generation = showGeneration
        val session = PanelSession(activity, isCurrent = { generation == showGeneration }, onDismiss = { dismiss("back") })
        val tabs = PanelTabs(session, palette, strings, safeLeft)
        card.addView(tabs.view)
        panelStatus = tabs.status
    }

    /** 模块已被替换、宿主进程还没重启时，面板只显示这一行提示。 */
    private fun restartNotice(context: Context, palette: PanelPalette, strings: PanelStrings, safeLeft: Int) =
        TextView(context).apply {
            text = strings.restartRequired
            textSize = RESTART_TEXT_SP
            gravity = Gravity.CENTER
            setTextColor(palette.title)
            setPadding(safeLeft + context.dpPx(12), context.dpPx(16), context.dpPx(18), context.dpPx(16))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

    /** 面板的根布局：处理返回键，并在宿主收起应用卡列表时释放面板。 */
    private class PanelRoot(context: Context) : FrameLayout(context) {
        init {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            fitsSystemWindows = false
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = true
            setOnKeyListener { _, keyCode, event ->
                val back = keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP
                if (back) dismiss("back")
                back
            }
        }

        override fun onVisibilityChanged(changedView: View, visibility: Int) {
            super.onVisibilityChanged(changedView, visibility)
            if (visibility == View.VISIBLE || container !== this) return
            // 宿主收起应用卡列表时只隐藏父容器；在可见性分发结束后释放面板。
            post {
                if (container === this) {
                    Log.d(TAG, "Panel released after host became hidden")
                    removePanel(this, "host_hidden")
                }
            }
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            if (container === this) {
                gestureExclusion.clear()
                clearReferences()
            }
        }
    }

    private fun removePanel(expectedRoot: FrameLayout?, reason: String = "removed") {
        if (expectedRoot == null) {
            clearReferences()
            return
        }
        expectedRoot.animate().cancel()
        val card = panel
        card?.animate()?.cancel()
        // 关闭手势由 Activity 级 dispatchTouchEvent hook 整体消费，父 ViewGroup 收不到 UP，
        // 无法自行复位 FLAG_DISALLOW_INTERCEPT（SwipeDismissCard 上滑时置位）。该标记残留会让
        // 宿主手势层持续收不到触摸，表现为关闭面板后要再滑一次长按才恢复。移除前显式清掉。
        card?.parent?.requestDisallowInterceptTouchEvent(false)
        if (container === expectedRoot) {
            DiagnosticLogStore.recordRemoteAsync(expectedRoot.context, "quick_panel released reason=$reason")
            motion.restoreHost(expectedRoot, card)
        }
        gestureExclusion.clear()
        (expectedRoot.parent as? ViewGroup)?.removeView(expectedRoot)
        if (container === expectedRoot) clearReferences()
    }

    private fun clearReferences() {
        showGeneration++
        container = null
        panel = null
        panelStatus = null
        hostActivity.clear()
        dismissing = false
        endLauncherGesture()
        launcherTouchDownX = 0f
        launcherTouchDownY = 0f
        launcherSwipeClickSuppressUntil = 0L
        launcherVelocity.recycle()
    }

    // ---- 宿主触摸 ----

    private var launcherTouchDownX = 0f
    private var launcherTouchDownY = 0f
    private var launcherSwipeClickSuppressUntil = 0L

    /** 观察宿主应用卡列表上的触摸：刚上滑过时，紧接着的卡片点击视为误触。 */
    @JvmStatic
    fun trackLauncherTouch(event: MotionEvent?, context: Context?) {
        if (event == null) return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                launcherTouchDownX = event.rawX
                launcherTouchDownY = event.rawY
                launcherSwipeClickSuppressUntil = 0L
            }

            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val slop = ViewConfiguration.get(
                    context ?: panel?.context ?: hostActivity.get() ?: return,
                ).scaledTouchSlop
                val dx = event.rawX - launcherTouchDownX
                val dy = event.rawY - launcherTouchDownY
                if (DismissMath.isUpwardSwipe(dx, dy, slop)) {
                    launcherSwipeClickSuppressUntil = SystemClock.uptimeMillis() + SWIPE_CLICK_SUPPRESS_MS
                }
            }
        }
    }

    @JvmStatic
    fun shouldSuppressModuleCardClick(): Boolean =
        SystemClock.uptimeMillis() < launcherSwipeClickSuppressUntil

    /** 本次触摸从按下起由面板接管：整串事件直接交给面板的 View 树，宿主手势管理器收不到。 */
    private var panelOwnsTouch = false

    /** 面板显示期间宿主的应用卡列表手势一律不启动（宿主下滑会收起列表，面板随之被释放）。 */
    @JvmStatic
    fun blocksHostGesture(): Boolean = panelOwnsTouch || isShowing()

    /**
     * SubScreenLauncher.dispatchTouchEvent 的入口。返回 null 表示交给宿主照常处理；
     * 否则事件已由面板处理，返回值作为 dispatchTouchEvent 的结果。
     *
     * 宿主在 dispatchTouchEvent 里先把事件交给自己的手势管理器：应用卡列表展开时下滑会收起列表，
     * 底部上滑会缩小关闭列表，两者都会连带释放面板。面板显示时按下的这串触摸绕过宿主手势管理器，
     * 按 Activity.dispatchTouchEvent 的默认流程分发给 View 树；底边上滑关闭由 [handleLauncherGesture] 处理。
     */
    @JvmStatic
    fun dispatchLauncherTouch(activity: Activity, event: MotionEvent): Boolean? {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            panelOwnsTouch = isShowing() && hostActivity.get() === activity
        }
        if (!panelOwnsTouch) return null
        val end = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
        try {
            if (handleLauncherGesture(event)) return true
            if (event.actionMasked == MotionEvent.ACTION_DOWN) activity.onUserInteraction()
            val window = activity.window ?: return null
            return window.superDispatchTouchEvent(event) || activity.onTouchEvent(event)
        } catch (t: Throwable) {
            Log.w(TAG, "Panel touch dispatch failed", t)
            return true
        } finally {
            if (end) panelOwnsTouch = false
        }
    }

    private var launcherGestureFromBottom = false
    private var launcherGestureDraggingUp = false
    private var launcherGestureDownX = 0f
    private var launcherGestureDownY = 0f
    private var launcherGestureDismissDistance = 0f
    private val launcherVelocity = RawVelocity()

    /** 正在往 View 树补发 CANCEL：这期间 [handleLauncherGesture] 一律放行。 */
    private var dispatchingSyntheticCancel = false

    private fun handleLauncherGesture(event: MotionEvent): Boolean {
        // 自己补发的 CANCEL 不参与判定，否则会把刚开始的上滑清掉。
        if (dispatchingSyntheticCancel) return false
        val card = panel ?: return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            // 按下时面板必须在屏幕上；拖动中面板会缩小、淡出，后续事件不再检查可见性。
            if (isShowing()) beginLauncherGesture(card, event)
            return false
        }
        if (!launcherGestureFromBottom) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                launcherVelocity.add(event)
                val dx = event.rawX - launcherGestureDownX
                val dy = event.rawY - launcherGestureDownY
                val slop = ViewConfiguration.get(card.context).scaledTouchSlop
                if (!launcherGestureDraggingUp && DismissMath.isUpwardSwipe(dx, dy, slop)) {
                    launcherGestureDraggingUp = true
                    card.animate().cancel()
                    // 接下来的 MOVE / UP 都由这里消费，View 树收不到；先补发一个 CANCEL，
                    // 让按下的卡片退出 pressed / 缩放状态，也不会在松手时误触发点击。
                    cancelViewTreeTouch(event)
                    Log.d(TAG, "launcher gesture upward drag captured")
                }
                if (launcherGestureDraggingUp) {
                    launcherGestureDismissDistance = max(0f, -dy)
                    dragListener.onDrag(card, launcherGestureDismissDistance)
                }
                return launcherGestureDraggingUp
            }

            MotionEvent.ACTION_UP -> {
                val wasDragging = launcherGestureDraggingUp
                launcherVelocity.add(event)
                if (wasDragging) {
                    dragListener.onRelease(card, launcherGestureDismissDistance, launcherVelocity.upwardVelocity())
                } else {
                    motion.springBack(container, card)
                }
                endLauncherGesture()
                return wasDragging
            }

            MotionEvent.ACTION_CANCEL -> {
                if (launcherGestureDraggingUp) dragListener.onCancel(card)
                endLauncherGesture()
                // CANCEL 必须继续往下分发，子 View 才能复位。
                return false
            }
        }
        // 多指等其它事件：拖动中才吞，否则交给宿主照常处理。
        return launcherGestureDraggingUp
    }

    private fun beginLauncherGesture(card: View, event: MotionEvent) {
        endLauncherGesture()
        launcherGestureDownX = event.rawX
        launcherGestureDownY = event.rawY
        launcherVelocity.clear()
        launcherVelocity.add(event)
        val location = IntArray(2)
        card.getLocationOnScreen(location)
        launcherGestureFromBottom = isInBottomEdge(card, event.rawY - location[1])
        if (launcherGestureFromBottom) Log.d(TAG, "launcher gesture armed for panel dismissal")
    }

    private fun endLauncherGesture() {
        launcherGestureFromBottom = false
        launcherGestureDraggingUp = false
        launcherGestureDismissDistance = 0f
    }

    /**
     * 给 View 树补发一个 CANCEL。
     *
     * 必须走 Window.superDispatchTouchEvent：decorView.dispatchTouchEvent 会先回调
     * Activity.dispatchTouchEvent，正好又进了我们挂在那里的 Hook，[handleLauncherGesture]
     * 收到这个 CANCEL 就把刚开始的上滑状态清掉了（表现为面板从底部上滑关不掉）。
     */
    private fun cancelViewTreeTouch(source: MotionEvent) {
        val cancel = MotionEvent.obtain(source)
        cancel.action = MotionEvent.ACTION_CANCEL
        dispatchingSyntheticCancel = true
        try {
            val window = hostActivity.get()?.window
            if (window != null) {
                window.superDispatchTouchEvent(cancel)
            } else {
                container?.dispatchTouchEvent(cancel)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "cancel dispatch failed", t)
        } finally {
            dispatchingSyntheticCancel = false
            cancel.recycle()
        }
    }

    // ---- 环境 ----

    private fun resolveSafeLeft(activity: Activity): Int {
        val metrics = activity.resources.displayMetrics
        return PanelLayoutMath.safeLeft(
            cutoutLeft = activity.window?.decorView?.rootWindowInsets?.displayCutout?.safeInsetLeft ?: 0,
            width = metrics.widthPixels,
            height = metrics.heightPixels,
            minimumPanelWidth = activity.dpPx(MINIMUM_CONTENT_WIDTH_DP),
        )
    }

    private fun isDark(activity: Activity): Boolean =
        (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    private fun needsScopeRestart(activity: Activity): Boolean = try {
        val installed = activity.packageManager.getPackageInfo(
            Constants.MODULE_PACKAGE,
            PackageManager.PackageInfoFlags.of(0),
        )
        loadedModule.requiresRestart(installed.applicationInfo?.sourceDir, installed.longVersionCode)
    } catch (e: Exception) {
        Log.w(TAG, "Unable to check whether the panel module was replaced", e)
        false
    }
}
