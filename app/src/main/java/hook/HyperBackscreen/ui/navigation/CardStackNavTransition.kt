package hook.HyperBackscreen.ui.navigation

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
import hook.HyperBackscreen.ui.theme.HomeUiTokens
import kotlin.math.pow
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.nav.runtime.NavProgrammaticEasing
import top.yukonga.miuix.kmp.nav.transition.NavMotion
import top.yukonga.miuix.kmp.nav.transition.NavSettleSpec
import top.yukonga.miuix.kmp.nav.transition.NavTransition
import top.yukonga.miuix.kmp.nav.transition.NavTransitionScope

/**
 * 二级页转场：新页从右侧滑入，**一级页整体缩小成一张带圆角的卡片**再被盖住。
 *
 * 官方 NavTransitions.MiuixDefault 只做「平移 1/4 宽 + 轻微透明」，底层页始终是铺满屏幕的矩形，
 * 所以点进二级页时没有纵深，像两张纸左右错开。这里沿用它的进入曲线（`NavProgrammaticEasing`，
 * 起手快、尾巴长），只把 covered 那一半换成缩放：`scale 1 → 0.91`、透明度 `1 → 0.85`、
 * 圆角 `0 → 28dp`（都在 `d` 上线性取值，随进度实时变化）。
 *
 * 圆角用 `graphicsLayer { shape = … ; clip = true }` 画：graphicsLayer 的 shape 每帧读取，
 * 可以随动画渐进，`Modifier.clip(shape)` 的 shape 是静态的。
 * 进入层本身不在这里裁角：那一层由 `NavDisplayEffects.cornerClipRadius`（设备真实屏幕圆角 44dp）负责。
 *
 * 侧滑返回（predictive back）另有两处调整，都在手势期间生效：
 * - 位移按 `s^1.15` 压缩，手指划同样距离时页面走得少一点，露出的旧页更少；
 *   只在 `scope.gesture != null` 时用（库里在松手后的 settle 阶段仍保留 gesture 上下文，
 *   所以整段不会在「松手」那一刻跳一下），程序化 push/pop 仍走官方线性几何。
 * - 松手后的入位/回弹换成更柔和的弹簧（默认 stiffness 146 ≈ 500ms，这里 90/115），
 *   让收尾那一下不那么「嗖」。
 */
internal object CardStackNavTransition : NavTransition {

    override val motion: NavMotion = NavMotion(
        commit = NavSettleSpec.Spring(stiffness = GestureCommitStiffness),
        cancel = NavSettleSpec.Spring(stiffness = GestureCancelStiffness),
        programmatic = NavSettleSpec.Tween(
            durationMillis = ProgrammaticDurationMillis,
            easing = NavProgrammaticEasing
        )
    )

    override fun Modifier.transformEntry(scope: NavTransitionScope): Modifier = graphicsLayer {
        val width = scope.layoutSize.width.toFloat()
        val d = scope.relativeDepth
        val rtl = scope.layoutDirection == LayoutDirection.Rtl
        if (d <= 0f) {
            // 进入层：整页从尾侧滑入。取整到物理像素，避免带圆角的边在分数偏移下出现一条抖动亮线。
            var s = (-d).coerceIn(0f, 1f)
            if (scope.gesture != null) s = s.pow(GestureTranslationPower)
            translationX = ((if (rtl) -1f else 1f) * s * width).roundToInt().toFloat()
        } else {
            // 被覆盖层：缩小、微微向左让位、变淡，并长出圆角，像一张卡片沉到下面。
            val p = d.coerceIn(0f, 1f)
            val scale = 1f - (1f - CoveredScale) * p
            scaleX = scale
            scaleY = scale
            translationX = (if (rtl) 1f else -1f) * width * CoveredShift * p
            alpha = 1f - (1f - CoveredAlpha) * p
            clip = p > 0.002f
            shape = RoundedCornerShape(CoveredCornerRadius * p)
        }
    }
}

/** 点击进出二级页的时长，沿用官方 500ms；侧滑返回松手后的弹簧（下面两个刚度）不受这里影响。 */
private const val ProgrammaticDurationMillis = 500

/** 侧滑返回时页面位移的压缩指数：>1 表示同样手指距离下页面走得更少（露出更少）。 */
private const val GestureTranslationPower = 1.15f

/** 松手「回位」（真返回）用的弹簧刚度：默认 146 ≈ 500ms，90 ≈ 630ms。 */
private const val GestureCommitStiffness = 90f

/** 松手「取消返回」用的弹簧刚度。 */
private const val GestureCancelStiffness = 115f

/** 一级页被盖住时的最终缩放。 */
private const val CoveredScale = 0.91f

/** 缩小时向左让出的宽度比例（相对屏宽），给滑入的新页腾出一点透视余量。 */
private const val CoveredShift = 0.02f

/** 一级页被盖住时的最终不透明度。 */
private const val CoveredAlpha = 0.85f

/** 一级页缩成卡片时的圆角，随进度从 0 长到这个值。 */
private val CoveredCornerRadius = HomeUiTokens.CornerPage
