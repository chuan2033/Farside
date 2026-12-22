package hook.HyperBackscreen.panel

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import hook.HyperBackscreen.common.Constants
import java.lang.ref.WeakReference
import kotlin.math.max
import kotlin.math.min

private const val TAG = Constants.LOG_TAG
private const val EXPAND_ANIMATION_MS = 340L
private const val SPRING_BACK_MS = 150L

/**
 * 上滑关闭只从底边这条手势区开始：高度取宿主的 gesture_bottom_height（与宿主自己的「从底部上滑」
 * 范围一致），宿主没有这个资源时用这个值。
 */
private const val BOTTOM_EDGE_FALLBACK_DP = 24

/** 宿主的应用卡列表容器，面板挂在它里面；找不到返回 null。 */
internal fun findLauncherContainer(view: View): ViewGroup? {
    val id = launcherContainerId(view)
    return if (id == 0) null else view.rootView?.findViewById<View>(id) as? ViewGroup
}

private fun launcherContainerId(view: View): Int =
    view.resources.getIdentifier("launcher_container", "id", Constants.TARGET_PACKAGE)

/** 底边手势区的高度（px）。 */
private fun bottomEdgeHeight(view: View): Float {
    val id = view.resources.getIdentifier("gesture_bottom_height", "dimen", Constants.TARGET_PACKAGE)
    val host = if (id == 0) 0 else try {
        view.resources.getDimensionPixelSize(id)
    } catch (_: Throwable) {
        0
    }
    return if (host > 0) host.toFloat() else view.context.dp(BOTTOM_EDGE_FALLBACK_DP)
}

/** [y] 是 [view] 坐标系里的按下位置。 */
internal fun isInBottomEdge(view: View, y: Float): Boolean =
    view.height > 0 && y >= view.height - bottomEdgeHeight(view)

private fun View.heightOrScreen(): Float =
    height.takeIf { it > 0 }?.toFloat() ?: resources.displayMetrics.heightPixels.toFloat()

/** 面板的入场动画。 */
internal object PanelEntrance {
    /** 把整块面板缩到 [origin] 卡片的屏幕矩形再放大回来；取不到位置时从底部滑上来。 */
    fun play(root: FrameLayout, card: View, origin: View?) {
        val metrics = root.resources.displayMetrics
        val width = card.width.takeIf { it > 0 } ?: metrics.widthPixels
        val height = card.height.takeIf { it > 0 } ?: metrics.heightPixels
        if (width <= 0 || height <= 0) return
        val rect = originRect(root, origin)
        if (rect == null) {
            Log.d(TAG, "Panel expand fallback: origin unavailable")
            slideInFromBottom(card)
            return
        }
        Log.d(TAG, "Panel expand from ${rect.toShortString()} into ${width}x$height")
        card.pivotX = 0f
        card.pivotY = 0f
        card.translationX = rect.left.toFloat()
        card.translationY = rect.top.toFloat()
        card.scaleX = (rect.width().toFloat() / width).coerceIn(0.05f, 1f)
        card.scaleY = (rect.height().toFloat() / height).coerceIn(0.05f, 1f)
        card.alpha = 0.86f
        card.animate()
            .translationX(0f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(EXPAND_ANIMATION_MS)
            .setInterpolator(panelInterpolator)
            .start()
        // 胶囊是圆头的，展开起点用卡片高度的一半做圆角。
        val capsule = rect.height() / 2f
        val from = if (card.height > 0) min(capsule, card.height.toFloat()) else capsule
        animateCornerRadius(card, from, card.context.dp(PanelPalette.PANEL_CORNER_DP))
    }

    /** 与面板放大用同一条曲线，圆角和尺寸同时到位。 */
    private fun animateCornerRadius(card: View, from: Float, to: Float) {
        val background = card.background as? GradientDrawable ?: return
        ValueAnimator.ofFloat(from, to).apply {
            duration = EXPAND_ANIMATION_MS
            interpolator = panelInterpolator
            addUpdateListener {
                background.cornerRadius = it.animatedValue as Float
                background.invalidateSelf()
            }
            start()
        }
    }

    /**
     * [origin] 在面板根布局坐标系里的矩形，取不到返回 null。
     *
     * 调用时面板刚 addView 还没布局，所以越界判断只能用屏幕尺寸，不能用 root.height。
     */
    private fun originRect(root: View, origin: View?): Rect? {
        if (origin == null || origin.width <= 0 || origin.height <= 0) return null
        val rootLocation = IntArray(2)
        root.getLocationOnScreen(rootLocation)
        val originLocation = IntArray(2)
        origin.getLocationOnScreen(originLocation)
        val left = originLocation[0] - rootLocation[0]
        val top = originLocation[1] - rootLocation[1]
        // 卡片可能被回收过，位置明显越界时不用它做起点。
        if (top + origin.height < 0 || top > root.resources.displayMetrics.heightPixels) return null
        return Rect(left, top, left + origin.width, top + origin.height)
    }

    private fun slideInFromBottom(card: View) {
        card.translationY = card.heightOrScreen()
        card.animate()
            .translationY(0f)
            .setDuration(EXPAND_ANIMATION_MS)
            .setInterpolator(panelInterpolator)
            .start()
    }
}

/**
 * 关闭面板的缩放与淡出，与宿主「从底部上滑」的整层动画一致：动画对象优先用宿主的 launcher_container。
 * 改过宿主容器之后由这里负责复位。
 */
internal class PanelDismissMotion {
    /** 宿主容器当前是否带着面板设置的缩放 / 透明度。 */
    private var hostDirty = false

    /** 跟手缩放：上滑了 [distance] 像素。 */
    fun drag(root: FrameLayout?, card: View, distance: Float) {
        val target = targetOf(root, card)
        if (target !== card) hostDirty = true
        val scale = DismissMath.scaleAt(distance, target.heightOrScreen())
        target.pivotX = target.width / 2f
        target.pivotY = target.height / 2f
        target.translationX = 0f
        target.translationY = 0f
        target.scaleX = scale
        target.scaleY = scale
        target.alpha = 1f
    }

    /** 没有达到关闭条件，回到原位。 */
    fun springBack(root: FrameLayout?, card: View) {
        val target = targetOf(root, card)
        target.animate()
            .translationX(0f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(SPRING_BACK_MS)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { if (target !== card) hostDirty = false }
            .start()
    }

    /** 播放关闭动画，接着松手速度 [releaseVelocity]（px/s）走完，结束时调用 [onEnd]。 */
    fun close(root: FrameLayout, card: View, releaseVelocity: Float, onEnd: () -> Unit) {
        val target = targetOf(root, card)
        if (target !== card) hostDirty = true
        target.animate().cancel()
        target.pivotX = target.width / 2f
        target.pivotY = target.height / 2f
        val remaining = DismissMath.remainingDistance(target.scaleX, target.heightOrScreen())
        val flingDuration = DismissMath.flingDuration(remaining, releaseVelocity)
        target.animate()
            .translationX(0f)
            .translationY(0f)
            .scaleX(DismissMath.MIN_SCALE)
            .scaleY(DismissMath.MIN_SCALE)
            .alpha(0f)
            .setDuration(flingDuration ?: DismissMath.ANIMATION_MS)
            .setInterpolator(if (flingDuration != null) DecelerateInterpolator() else panelInterpolator)
            .withEndAction {
                onEnd()
                target.post { reset(target) }
            }
            .start()
    }

    /**
     * 面板移除前复位宿主容器。拖到一半被移除（宿主收起列表、Activity 暂停）时，宿主容器还停在拖动中的
     * 状态，必须在脱离之前复位。只在确实改过时才动它：否则可能正赶上宿主自己在给同一个容器做动画，
     * 取消掉会让宿主状态卡在半路。
     */
    fun restoreHost(root: FrameLayout, card: View?) {
        if (!hostDirty) return
        if (card != null) {
            val target = targetOf(root, card)
            if (target !== card) reset(target)
        }
        hostDirty = false
    }

    private fun reset(target: View) {
        hostDirty = false
        target.animate().cancel()
        target.translationX = 0f
        target.translationY = 0f
        target.scaleX = 1f
        target.scaleY = 1f
        target.alpha = 1f
    }

    private fun targetOf(root: FrameLayout?, card: View): View {
        if (root == null) return card
        val hostId = launcherContainerId(root)
        var current = root.parent
        while (current is View) {
            if (hostId != 0 && current.id == hostId) return current
            current = current.parent
        }
        return card
    }
}

/**
 * 面板在屏幕上时把底边手势区从系统手势里排除。背屏底部是系统导航手势区，
 * 不排除的话上滑会被系统抢走，面板收不到。
 */
internal class BottomGestureExclusion {
    private var view = WeakReference<View>(null)
    private var original: List<Rect>? = null

    fun apply(decor: View) {
        try {
            if (decor.width <= 0 || decor.height <= 0) return
            if (view.get() !== decor) {
                clear()
                view = WeakReference(decor)
                original = decor.systemGestureExclusionRects.map { Rect(it) }
            }
            val top = (decor.height - bottomEdgeHeight(decor)).toInt().coerceAtLeast(0)
            decor.systemGestureExclusionRects = original.orEmpty() + Rect(0, top, decor.width, decor.height)
        } catch (ignored: Throwable) {
            // 部分 ROM 不支持，忽略
        }
    }

    fun clear() {
        try {
            view.get()?.systemGestureExclusionRects = original.orEmpty()
        } catch (ignored: Throwable) {
            // 部分 ROM 不支持，忽略
        } finally {
            view.clear()
            original = null
        }
    }
}

/** 按屏幕坐标（rawX / rawY）算速度：面板在拖动时会缩放，局部坐标会跟着变形。 */
internal class RawVelocity {
    /** 用到时才取，[recycle] 后归还给系统池；下次再用会重新取一个。 */
    private var tracker: VelocityTracker? = null

    fun clear() {
        tracker?.clear()
    }

    fun add(event: MotionEvent) {
        val copy = MotionEvent.obtain(event)
        copy.setLocation(event.rawX, event.rawY)
        (tracker ?: VelocityTracker.obtain().also { tracker = it }).addMovement(copy)
        copy.recycle()
    }

    /** 向上的速度（px/s），向下或静止时为 0。 */
    fun upwardVelocity(): Float {
        val t = tracker ?: return 0f
        t.computeCurrentVelocity(1000)
        return max(0f, -t.yVelocity)
    }

    fun recycle() {
        tracker?.recycle()
        tracker = null
    }
}

/** 面板的整块卡片，自己识别从底边开始的上滑。 */
internal class SwipeDismissCard(context: Context, private val listener: DragListener) : LinearLayout(context) {
    interface DragListener {
        fun onDrag(card: View, distance: Float)
        fun onRelease(card: View, distance: Float, upwardVelocity: Float)
        fun onCancel(card: View)
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var fromBottom = false
    private var draggingUp = false
    private var dismissDistance = 0f
    private val velocity = RawVelocity()

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        velocity.recycle()
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> begin(event)
            MotionEvent.ACTION_MOVE -> {
                velocity.add(event)
                if (startsDrag(event)) {
                    draggingUp = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    Log.d(TAG, "dismiss card intercept upward drag")
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> draggingUp = false
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                begin(event)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocity.add(event)
                if (startsDrag(event)) draggingUp = true
                if (draggingUp) {
                    dismissDistance = max(0f, downY - event.rawY)
                    listener.onDrag(this, dismissDistance)
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!draggingUp) return performClick()
                velocity.add(event)
                listener.onRelease(this, dismissDistance, velocity.upwardVelocity())
                endDrag()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (draggingUp) listener.onCancel(this)
                endDrag()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    private fun begin(event: MotionEvent) {
        downX = event.rawX
        downY = event.rawY
        endDrag()
        fromBottom = isInBottomEdge(this, event.y)
        velocity.clear()
        velocity.add(event)
    }

    private fun startsDrag(event: MotionEvent): Boolean = !draggingUp && fromBottom &&
        DismissMath.isUpwardSwipe(event.rawX - downX, event.rawY - downY, touchSlop)

    private fun endDrag() {
        draggingUp = false
        dismissDistance = 0f
    }
}
