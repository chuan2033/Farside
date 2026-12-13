package hook.HyperBackscreen.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import top.yukonga.miuix.kmp.squircle.addSquircleRect
import top.yukonga.miuix.kmp.squircle.isSquircleEnabled

/**
 * 与 miuix `squircleBackground` / `squircleClip` 同一轮廓的 [Shape]，给只接受 Shape 的接口用（例如背景模糊）。
 *
 * 设备不支持平滑圆角时 miuix 的修饰符退回普通圆角，这里跟着 [isSquircleEnabled] 一起退回，两者轮廓始终一致。
 */
@Composable
internal fun rememberSquircleShape(cornerRadius: Dp): Shape {
    val enabled = isSquircleEnabled()
    return remember(cornerRadius, enabled) { SquircleShape(cornerRadius, enabled) }
}

private class SquircleShape(
    private val cornerRadius: Dp,
    private val squircleEnabled: Boolean,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path().apply {
            addSquircleRect(
                width = size.width,
                height = size.height,
                cornerRadius = with(density) { cornerRadius.toPx() },
                squircleEnabled = squircleEnabled,
            )
        }
        return Outline.Generic(path)
    }
}
