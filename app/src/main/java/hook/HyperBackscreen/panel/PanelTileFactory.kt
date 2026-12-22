package hook.HyperBackscreen.panel

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import hook.HyperBackscreen.bridge.DiagnosticLogStore
import hook.HyperBackscreen.common.BackgroundTasks
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.hook.appindex.PanelAppCard
import java.util.concurrent.RejectedExecutionException

/**
 * 把 [PanelTileSpec] 画成卡片并接上点击。
 * [session] 为 null 时用于离屏预览：卡片只显示当前取值，不响应点击。
 */
internal class PanelTileFactory(
    private val context: Context,
    private val palette: PanelPalette,
    private val strings: PanelStrings,
    private val session: PanelSession?,
    private val status: TextView,
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    fun create(spec: PanelTileSpec): View = when (spec) {
        is ToggleTileSpec -> toggle(spec)
        is CycleTileSpec -> cycle(spec)
        is NetworkTileSpec -> network(spec)
        is ActionTileSpec -> action(spec)
    }

    private fun toggle(spec: ToggleTileSpec): View {
        val tile = TileView(spec.title)
        var checked = spec.read()
        fun render(animate: Boolean = true) =
            tile.show(if (checked) spec.onText else spec.offText, if (checked) Look.ON else Look.OFF, animate)
        render(animate = false)
        tile.view.accessibilityDelegate = checkableDelegate { checked }
        val host = session?.activity ?: return tile.view
        bindClick(tile.view) { done ->
            val next = !checked
            checked = next
            render()
            persist(host, spec.title, { spec.write(host, next) }) { saved ->
                if (saved) {
                    if (host.isUsable()) spec.onSaved(host, next)
                } else {
                    checked = !next
                    render()
                    showPanelStatus(status, strings.saveFailed)
                }
                done()
            }
        }
        return tile.view
    }

    private fun cycle(spec: CycleTileSpec): View {
        val tile = TileView(spec.title)
        var current = spec.read()
        fun render(animate: Boolean = true) = tile.show(spec.labelOf(current), Look.VALUE, animate)
        render(animate = false)
        tile.view.accessibilityDelegate = buttonDelegate()
        val host = session?.activity ?: return tile.view
        bindClick(tile.view) { done ->
            val previous = current
            val next = spec.next(current)
            current = next
            render()
            persist(host, spec.title, { spec.write(host, next) }) { saved ->
                if (saved) {
                    if (host.isUsable()) spec.onSaved(host, next)
                } else {
                    current = previous
                    render()
                    showPanelStatus(status, strings.saveFailed)
                }
                done()
            }
        }
        return tile.view
    }

    private fun network(spec: NetworkTileSpec): View {
        val tile = TileView(spec.title)
        var enabled: Boolean? = null
        var loaded = false
        fun render(animate: Boolean = true) {
            val label = when (enabled) {
                true -> strings.networkOn
                false -> strings.networkOff
                null -> if (loaded) strings.networkUnavailable else strings.networkChecking
            }
            tile.show(label, if (enabled == true) Look.ON else Look.OFF, animate)
        }
        render(animate = false)
        tile.view.accessibilityDelegate = checkableDelegate { enabled == true }
        val host = session?.activity ?: return tile.view

        fun isGone() = !tile.view.isAttachedToWindow || host.isDestroyed
        fun update(state: Boolean?) {
            enabled = state
            loaded = true
            render()
        }
        fun refresh() {
            RearNetworkClient.query(host, spec.type) { state -> if (!isGone()) update(state) }
        }
        tile.view.addOnAttachStateChangeListener(NetworkStateObserver(host, spec.type, ::refresh))
        bindClick(tile.view) { done ->
            RearNetworkClient.toggle(host, spec.type) { state ->
                done()
                if (isGone()) return@toggle
                if (state == null) showPanelStatus(status, strings.networkFailed) else update(state)
                refresh()
            }
        }
        return tile.view
    }

    private fun action(spec: ActionTileSpec): View {
        val tile = TileView(spec.title)
        var text = spec.defaultText
        tile.show(text, Look.VALUE, animate = false)
        tile.view.accessibilityDelegate = buttonDelegate()
        val session = session ?: return tile.view
        val host = session.activity
        val update: (String) -> Unit = { next ->
            if (next != text) {
                text = next
                tile.show(text, Look.VALUE, animate = true)
            }
        }
        spec.refresh(host, update)
        bindClick(tile.view) { done ->
            spec.run(host) { result ->
                done()
                if (result.dismissPanel) {
                    session.dismiss()
                } else {
                    result.error?.let { showPanelStatus(status, it) }
                    if (host.isUsable()) spec.refresh(host, update)
                }
            }
        }
        return tile.view
    }

    private fun Activity.isUsable() = !isDestroyed && !isFinishing

    /** 点击：按压缩放反馈 + 震动；[onTap] 完成前整张卡片置灰、不接受重复点击。 */
    private fun bindClick(tile: View, onTap: (done: () -> Unit) -> Unit) {
        var busy = false
        tile.isClickable = true
        tile.isFocusable = true
        tile.addPressFeedback()
        tile.setOnClickListener {
            if (busy) return@setOnClickListener
            busy = true
            tile.alpha = 0.6f
            tile.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            onTap {
                busy = false
                tile.alpha = 1f
            }
        }
    }

    /** 在后台线程写偏好（会走 Binder 到模块进程），结果回到主线程。 */
    private fun persist(host: Activity, label: String, write: () -> Boolean, complete: (Boolean) -> Unit) {
        try {
            BackgroundTasks.execute {
                val saved = try {
                    write()
                } catch (t: Throwable) {
                    Log.e(Constants.LOG_TAG, "Failed to persist panel tile: $label", t)
                    false
                }
                mainHandler.post { complete(saved) }
                DiagnosticLogStore.recordRemote(host.applicationContext, "panel tile applied=$saved: $label")
                // 应用卡缩略图要跟着真实状态走：保存成功后在后台重画一次。
                if (saved) PanelAppCard.refreshPreviews()
            }
        } catch (t: RejectedExecutionException) {
            complete(false)
        }
    }

    /** 卡片的三种外观：已开启、未开启、显示一个取值。 */
    private enum class Look { ON, OFF, VALUE }

    /**
     * 一张卡片：上面标题、下面状态文字。底色和文字色在 [TRANSITION_MS] 内渐变，
     * 状态文字先淡出、换字、再淡入；首次显示不做动画。
     */
    private inner class TileView(private val titleText: String) {
        private val background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = context.dp(PanelPalette.TILE_CORNER_DP)
        }
        private val title = label(PANEL_TITLE_TEXT_SP).apply { text = titleText }
        private val value = label(PANEL_VALUE_TEXT_SP).apply { setPadding(0, context.dpPx(4), 0, 0) }
        private val evaluator = ArgbEvaluator()
        private var colors = Colors(0, 0, 0)
        private var colorAnimator: ValueAnimator? = null

        val view: View = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dpPx(12), context.dpPx(6), context.dpPx(12), context.dpPx(6))
            background = this@TileView.background
            val fill = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(title, fill)
            addView(value, LinearLayout.LayoutParams(fill))
        }

        fun show(text: String, look: Look, animate: Boolean) {
            view.contentDescription = "$titleText, $text"
            val target = when (look) {
                Look.ON -> Colors(palette.tileOn, palette.onTileOn, palette.summaryOn)
                Look.OFF -> Colors(palette.tile, palette.onTile, palette.summary)
                Look.VALUE -> Colors(palette.tile, palette.onTile, palette.accent)
            }
            colorAnimator?.cancel()
            if (!animate) {
                paint(target)
                value.animate().cancel()
                value.alpha = 1f
                value.text = text
                return
            }
            val from = colors
            colorAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = TRANSITION_MS
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    val t = it.animatedFraction
                    paint(Colors(
                        evaluator.evaluate(t, from.background, target.background) as Int,
                        evaluator.evaluate(t, from.title, target.title) as Int,
                        evaluator.evaluate(t, from.value, target.value) as Int,
                    ))
                }
                start()
            }
            if (value.text.toString() != text) {
                value.animate().cancel()
                value.animate().alpha(0f).setDuration(TRANSITION_MS / 2).withEndAction {
                    value.text = text
                    value.animate().alpha(1f).setDuration(TRANSITION_MS / 2).start()
                }.start()
            }
        }

        private fun paint(next: Colors) {
            colors = next
            background.setColor(next.background)
            title.setTextColor(next.title)
            value.setTextColor(next.value)
        }

        private fun label(sizeSp: Float) = TextView(context).apply {
            textSize = sizeSp
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        }
    }

    private class Colors(val background: Int, val title: Int, val value: Int)

    private companion object {
        const val TRANSITION_MS = 150L
    }
}
