package hook.HyperBackscreen.panel

import android.app.Activity
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.TextView

internal const val PANEL_HEADER_TEXT_SP = 15f
internal const val PANEL_TITLE_TEXT_SP = 14f
internal const val PANEL_VALUE_TEXT_SP = 12f

private const val PRESSED_SCALE = 0.96f
private const val STATUS_VISIBLE_MS = 3000L

/** 面板与卡片共用的动画曲线。 */
internal val panelInterpolator = PathInterpolator(0.2f, 0f, 0f, 1f)

/**
 * 一次打开的面板。异步结果回来时面板可能已经关掉又重开，用 [isActive] 判断还是不是当初那一块。
 */
internal class PanelSession(
    val activity: Activity,
    private val isCurrent: () -> Boolean,
    private val onDismiss: () -> Unit,
) {
    val isActive: Boolean get() = isCurrent() && !activity.isDestroyed

    fun dismiss() {
        if (isCurrent()) onDismiss()
    }
}

internal fun Context.dp(value: Int): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics)

internal fun Context.dpPx(value: Int): Int = dp(value).toInt()

internal fun panelBackground(context: Context, palette: PanelPalette): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(palette.background)
        cornerRadius = context.dp(PanelPalette.PANEL_CORNER_DP)
    }

/** 按下时略微缩小、松手复原。只做反馈，不消费事件。 */
internal fun View.addPressFeedback() {
    setOnTouchListener { view, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> view.animate().scaleX(PRESSED_SCALE).scaleY(PRESSED_SCALE)
                .setDuration(90L).setInterpolator(DecelerateInterpolator()).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f)
                .setDuration(160L).setInterpolator(panelInterpolator).start()
        }
        false
    }
}

/** 在标签行的提示文字里显示 [message] 几秒。 */
internal fun showPanelStatus(status: TextView, message: String) {
    status.text = message
    status.visibility = View.VISIBLE
    status.removeCallbacks(status.tag as? Runnable)
    // INVISIBLE 保留占位：提示行在标签行中间占满剩余宽度，模块标识才能一直贴在最右边。
    val hide = Runnable { status.visibility = View.INVISIBLE }
    status.tag = hide
    status.postDelayed(hide, STATUS_VISIBLE_MS)
}

/** 读屏按按钮处理。 */
internal fun buttonDelegate() = object : View.AccessibilityDelegate() {
    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(host, info)
        info.className = "android.widget.Button"
    }
}

/** 读屏按标签按钮处理，并报告是否选中。 */
internal fun tabDelegate() = object : View.AccessibilityDelegate() {
    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(host, info)
        info.className = "android.widget.Button"
        info.isSelected = host.isSelected
    }
}

/** 读屏按开关处理，并报告开 / 关。 */
internal fun checkableDelegate(isChecked: () -> Boolean) = object : View.AccessibilityDelegate() {
    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(host, info)
        info.className = "android.widget.Switch"
        info.isCheckable = true
        info.isChecked = isChecked()
    }
}
