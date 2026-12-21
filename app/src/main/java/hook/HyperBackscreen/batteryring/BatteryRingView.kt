package hook.HyperBackscreen.batteryring

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Typeface
import android.os.BatteryManager
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import hook.HyperBackscreen.rearmusic.HostMiPalette
import hook.HyperBackscreen.rearmusic.RearMusicAccent

@SuppressLint("ViewConstructor", "DiscouragedApi")
internal class BatteryRingView(
    context: Context,
    private val geometry: BatteryRingGeometry.Profile,
    private val overrides: BatteryColorOverrides,
    /** 百分比数字的覆盖色；某状态没设时跟随电量环当前颜色。 */
    private val percentOverrides: BatteryColorOverrides,
    private val percentPosition: BatteryPercentPosition,
    private val layout: BatteryRingLayout,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    // 绘制轨道按样式定：连体轮廓一条，上下双环两条。各段长度只量一次。
    private val ringPaths = geometry.ringPaths(layout.ringStyle, layout.ringScalePercent)
    private val ringMeasures = ringPaths.map { PathMeasure(it, true) }
    private val ringLengths = ringMeasures.map { it.length }
    private val progress = Path()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
        // 字重按偏好取（100~900）。旧版本固定 BOLD，默认值仍是 700，升级后观感不变。
        typeface = Typeface.create(Typeface.DEFAULT, layout.percentTextWeight, false)
        textSize = layout.percentTextSize.toFloat()
        if (layout.percentShadowEnabled) applyPercentShadow(this)
    }
    private val systemUiResources = runCatching {
        context.packageManager.getResourcesForApplication("com.android.systemui")
    }.getOrNull()
    private val colors = mutableMapOf<String, Int>()
    private var state: BatteryRingState? = null
    private var displayedPercent = 0f
    private var animator: ValueAnimator? = null
    private var registered = false
    /** 充电流光：只在充电且背屏可见时跑，停充 / 熄屏 / 卸载即停。 */
    private var sweepAnimator: ValueAnimator? = null
    private var sweepPhase = 0f
    private val sweepPath = Path()
    private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    var preview: BatteryRingState? = null
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { update(intent) }
    }

    /** 正在播放的歌曲封面颜色（[RearMusicAccent]），按「取色方式」选好；没有在听歌时为 null。 */
    private var musicAccent: Int? = null
    private val accentListener = RearMusicAccent.Listener { colors ->
        musicAccent = accentOf(colors)
        invalidate()
    }

    /**
     * 小米取色要等宿主卡片取完色再算（约 2.5 秒）：换歌时先保持上一首的颜色，算好再换，不在中间闪一下鲜艳色。
     * 宿主没有小米取色库时用鲜艳色。
     */
    private fun accentOf(colors: RearMusicAccent.Colors?): Int? = when {
        colors == null -> null
        layout.musicColor == BatteryMusicColor.MIPALETTE ->
            colors.miPalette ?: musicAccent.takeIf { HostMiPalette.available } ?: colors.vivid
        else -> colors.vivid
    }

    /** 线条颜色变化（换歌、开始 / 停止听歌、充电状态变化）时从旧颜色渐变到新颜色。 */
    private var colorFrom = 0
    private var colorTo = 0
    private var colorFraction = 1f
    private var colorReady = false
    private var colorAnimator: ValueAnimator? = null
    private val argbEvaluator = ArgbEvaluator()

    /** 背屏是否处在息屏显示（AOD）。由 [BatteryRingHost] 按宿主的 AOD 切换回调设置。 */
    private var inAod = false
    /**
     * 亮屏画法到 AOD 画法的过渡进度：0 亮屏，1 息屏。线条粗细、压暗、颜色和数字投影都按它在两种画法之间插值，
     * 和背屏音乐卡片的进出息屏动画同步；看不见时直接跳到终点。
     */
    private var aodAmount = 0f
    private var aodAnimator: ValueAnimator? = null
    /** AOD 下当前的平移步数，见 [BatteryRingAod.shift]；退出 AOD 回到 0。 */
    private var aodShiftStep = 0
    private val aodShiftTick = object : Runnable {
        override fun run() {
            aodShiftStep = (aodShiftStep + 1) % BatteryRingAod.stepCount
            invalidate()
            postDelayed(this, BatteryRingAod.SHIFT_INTERVAL_MS)
        }
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (layout.musicColor != BatteryMusicColor.OFF) {
            musicAccent = accentOf(RearMusicAccent.colors)
            RearMusicAccent.addListener(accentListener, wantsMiPalette = layout.musicColor == BatteryMusicColor.MIPALETTE)
        }
        runCatching {
            val battery = context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                Context.RECEIVER_EXPORTED)
            registered = true
            battery?.let(::update)
        }
        updateAodShift()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        colorAnimator?.cancel()
        colorAnimator = null
        finishAodTransition()
        RearMusicAccent.removeListener(accentListener)
        removeCallbacks(aodShiftTick)
        stopSweep()
        if (registered) runCatching { context.unregisterReceiver(receiver) }
        registered = false
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) {
            animator?.cancel()
            displayedPercent = state?.percent?.toFloat() ?: 0f
            finishAodTransition()
        } else if (!inAod && aodAmount > 0f && aodAnimator == null) {
            animateAod(false)
        }
        updateSweep()
        updateAodShift()
    }

    /**
     * 进出息屏显示。进入时停掉数值动画、从原位开始定时平移，线条用 [BatteryRingAod] 的曲线过渡到息屏画法，
     * 充电流光随过渡淡出；退出时回到原位，过渡回亮屏画法。
     * 设置里关掉「AOD 显示电量环」时，进入 AOD 的过渡里整个淡出，AOD 期间不画。
     */
    fun setAod(aod: Boolean, animate: Boolean = true) {
        if (!animate) {
            aodAnimator?.cancel()
            aodAnimator = null
            aodAmount = if (aod) 1f else 0f
        }
        if (inAod == aod) return
        inAod = aod
        // 进入时从原位开始平移；退出时保留当前步数，偏移随过渡收回原位。
        if (aod) aodShiftStep = 0
        if (aod) {
            animator?.cancel()
            colorAnimator?.cancel()
            colorFraction = 1f
            displayedPercent = state?.percent?.toFloat() ?: displayedPercent
        }
        animateAod(aod)
        updateSweep()
        updateAodShift()
        invalidate()
    }

    private fun animateAod(entering: Boolean) {
        aodAnimator?.cancel()
        aodAnimator = null
        val target = if (entering) 1f else 0f
        if (!isAttachedToWindow || aodAmount == target) {
            aodAmount = target
            return
        }
        if (windowVisibility != VISIBLE) {
            // 退出时窗口可能还没显示出来（背屏刚唤醒）：停在息屏画法，显示出来时再过渡；进入时看不见就直接到位。
            if (entering) aodAmount = target
            return
        }
        val from = aodAmount
        val total = BatteryRingAod.transitionMs(entering)
        var frames = 0
        aodAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = total
            interpolator = LinearInterpolator()
            addUpdateListener {
                frames++
                val elapsed = (it.animatedFraction * total).toLong()
                aodAmount = from + (target - from) * BatteryRingAod.transitionFraction(elapsed, entering)
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (aodAnimator === animation) aodAnimator = null
                    // 被新的过渡取消时由新过渡接着走，不跳到终点。
                    if (cancelled) return
                    aodAmount = target
                    updateSweep()
                    invalidate()
                    if (hook.HyperBackscreen.BuildConfig.DEBUG) {
                        android.util.Log.i(
                            hook.HyperBackscreen.common.Constants.LOG_TAG,
                            "Battery ring ${if (entering) "enter" else "exit"} AOD transition: $frames frames in $total ms",
                        )
                    }
                }
            })
            start()
        }
    }

    /** 看不见或被摘下时，过渡直接跳到终点。 */
    private fun finishAodTransition() {
        val running = aodAnimator ?: return
        aodAnimator = null
        running.cancel()
        aodAmount = if (inAod) 1f else 0f
        updateSweep()
    }

    private fun updateAodShift() {
        removeCallbacks(aodShiftTick)
        if (inAod && layout.aodVisible && isAttachedToWindow && windowVisibility == VISIBLE) {
            postDelayed(aodShiftTick, BatteryRingAod.SHIFT_INTERVAL_MS)
        }
    }

    fun refresh() {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        battery?.let(::update)
    }

    private fun update(intent: Intent) {
        val next = preview ?: BatteryRingState.from(
            intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
            intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1),
            intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1),
            intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
            layout.lowThresholdPercent,
        )
        if (next == state) return
        val previous = state
        state = next
        updateSweep()
        animator?.cancel()
        if (next == null) {
            invalidate()
            return
        }
        if (previous == null || previous.percent == next.percent
            || windowVisibility != VISIBLE || preview != null || inAod) {
            displayedPercent = next.percent.toFloat()
        } else if (previous.percent != next.percent) {
            animator = ValueAnimator.ofFloat(displayedPercent, next.percent.toFloat()).apply {
                duration = 450
                interpolator = DecelerateInterpolator()
                addUpdateListener { displayedPercent = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        invalidate()
    }

    private fun updateSweep() {
        // 进 AOD 的过渡期间流光继续跑、随过渡淡出，过渡走完才停。
        val shouldRun = layout.chargeSweepEnabled && state?.charging == true && (!inAod || aodAmount < 1f) &&
            isAttachedToWindow && windowVisibility == VISIBLE
        if (shouldRun && sweepAnimator == null) {
            sweepAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = CHARGE_SWEEP_DURATION_MS
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { sweepPhase = it.animatedValue as Float; invalidate() }
                start()
            }
        } else if (!shouldRun) {
            stopSweep()
        }
    }

    /** 本帧的线条颜色：[target] 变了就从当前显示的颜色渐变过去；看不见时直接换。 */
    private fun animatedColor(target: Int): Int {
        if (!colorReady) {
            colorReady = true
            colorFrom = target
            colorTo = target
            colorFraction = 1f
        } else if (target != colorTo) {
            colorFrom = blendedColor()
            colorTo = target
            colorAnimator?.cancel()
            if (isAttachedToWindow && windowVisibility == VISIBLE) {
                colorFraction = 0f
                colorAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = COLOR_FADE_MS
                    interpolator = DecelerateInterpolator()
                    addUpdateListener { colorFraction = it.animatedValue as Float; invalidate() }
                    start()
                }
            } else {
                colorFraction = 1f
            }
        }
        return blendedColor()
    }

    private fun blendedColor(): Int =
        if (colorFraction >= 1f) colorTo else argbEvaluator.evaluate(colorFraction, colorFrom, colorTo) as Int

    private fun stopSweep() {
        sweepAnimator?.cancel()
        sweepAnimator = null
        invalidate()
    }

    private fun drawSweep(canvas: Canvas, color: Int, strokeWidth: Float, aod: Float) {
        if (aod >= 1f) return
        val stops = if (displayedPercent >= 100f) ringLengths else ringProgressStops(displayedPercent, ringLengths)
        val pieces = chargeSweepSegments(sweepPhase, stops)
        if (pieces.isEmpty()) return
        sweepPath.reset()
        pieces.forEach { (index, from, to) -> ringMeasures[index].getSegment(from, to, sweepPath, true) }
        sweepPaint.color = BatteryRingAod.fade(chargeSweepColor(color), 1f - aod)
        sweepPaint.strokeWidth = strokeWidth
        canvas.drawPath(sweepPath, sweepPaint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val current = state ?: return
        // A rotated or inset window must not place a calibrated ring over unrelated content.
        if (!geometry.matchesSize(width, height)) return
        if (aodAmount >= 1f && !layout.aodVisible) return
        if (aodAmount > 0f) {
            val (dx, dy) = BatteryRingAod.shift(aodShiftStep)
            canvas.save()
            canvas.translate(dx * aodAmount, dy * aodAmount)
            drawRing(canvas, current)
            canvas.restore()
        } else {
            drawRing(canvas, current)
        }
    }

    private fun drawRing(canvas: Canvas, current: BatteryRingState) {
        // 用户覆盖色优先；未覆盖时沿用 SystemUI 电池资源色，取不到再回落默认三色。
        val stateColor = overrides.overrideFor(current) ?: colors.getOrPut(current.colorRole) {
            runCatching {
                val resources = systemUiResources ?: return@getOrPut current.fallbackColor
                val id = resources.getIdentifier(current.colorRole, "color", "com.android.systemui")
                if (id == 0) current.fallbackColor else resources.getColor(id, null)
            }.getOrDefault(current.fallbackColor)
        }
        // 听歌时普通状态改用封面颜色；充电（默认）、低电量表达的是电池状态，保持原来的颜色。
        // AOD 下固定用状态色并压暗：封面取色会随换歌整圈重画，息屏时没有必要。进出 AOD 时两种颜色按过渡进度混合。
        val aod = aodAmount
        val awakeColor = if (aod < 1f) {
            // 「充电时也跟随」打开时充电也用封面颜色，充电流光随线条颜色一起变。
            val accent = musicAccent.takeIf {
                layout.musicColor != BatteryMusicColor.OFF && !current.isLow &&
                    (!current.charging || layout.musicColorWhileCharging)
            }
            animatedColor(accent ?: stateColor)
        } else {
            stateColor
        }
        // 「AOD 显示电量环」关着时，进 AOD 的过渡里整个淡出。
        val visibility = if (layout.aodVisible) 1f else 1f - aod
        val color = BatteryRingAod.fade(
            BatteryRingAod.blend(awakeColor, BatteryRingAod.dimmed(stateColor), aod), visibility,
        )
        val strokeWidth = BatteryRingAod.strokeAt(layout.ringStrokeWidth, layout.aodStrokeWidth, aod)
        // 底轨先铺满整圈，已充部分随后盖在上面。放在电量判断之外：0% 时更要画，
        // 否则电量见底反而整圈消失，看起来像功能坏了。AOD 下按用户设置照画，
        // 颜色从已压暗的线条色派生、随画布一起平移。
        if (layout.ringTrackVisible) {
            paint.color = trackColorOf(color)
            paint.strokeWidth = strokeWidth
            ringPaths.forEach { canvas.drawPath(it, paint) }
        }
        if (displayedPercent > 0f) {
            paint.color = color
            paint.strokeWidth = strokeWidth
            if (displayedPercent >= 100f) {
                // 满电直接画整条轨道：省掉分段拼接，闭合处也不会留一道接缝。
                ringPaths.forEach { canvas.drawPath(it, paint) }
            } else {
                progress.reset()
                // 双环时进度按各段长度分配：下环绕满才从上环起笔。
                val stops = ringProgressStops(displayedPercent, ringLengths)
                ringMeasures.forEachIndexed { index, measure ->
                    val stop = stops[index]
                    if (stop > 0f) measure.getSegment(0f, stop, progress, true)
                }
                canvas.drawPath(progress, paint)
            }
            if (current.charging && sweepAnimator != null) drawSweep(canvas, color, strokeWidth, aod)
        }
        geometry.percentTextAnchor(
            percentPosition,
            layout.percentOffsetXPercent,
            layout.percentOffsetYPercent,
        )?.let { anchor ->
            val awakeText = if (aod < 1f) percentOverrides.resolve(current, awakeColor) else 0
            val aodText = BatteryRingAod.dimmed(percentOverrides.resolve(current, stateColor))
            textPaint.color = BatteryRingAod.fade(BatteryRingAod.blend(awakeText, aodText, aod), visibility)
            // 投影只在亮屏画，进出 AOD 时随过渡淡出淡入。
            if (layout.percentShadowEnabled && aod < 1f) {
                applyPercentShadow(textPaint, (1f - aod) * visibility)
            } else {
                textPaint.clearShadowLayer()
            }
            val metrics = textPaint.fontMetrics
            val baseline = anchor.y - (metrics.ascent + metrics.descent) / 2f
            canvas.drawText("${current.percent}%", anchor.x, baseline, textPaint)
        }
    }
}

/** 线条换颜色的渐变时长。 */
private const val COLOR_FADE_MS = 600L
