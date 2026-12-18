package hook.HyperBackscreen.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 列表行左侧图标占的方框，首页和关于页所有行共用。 */
private val RowIconSlot = 24.dp

/**
 * 铺满画布的图片（GitHub 标志、miuix 标志）在方框里画的尺寸。
 * miuix 符号图标的字形在 24dp 方框里只占 18～20dp，图片按 20dp 画才和它们看起来一样大。
 */
private val RowImageGlyph = 20.dp

/** 行首的 miuix 符号图标，颜色跟随正文。 */
@Composable
internal fun RowSymbolIcon(symbol: VariableSymbol) {
    Icon(
        painter = rememberSymbolPainter(symbol),
        contentDescription = null,
        modifier = Modifier.size(RowIconSlot),
        tint = MiuixTheme.colorScheme.onBackground
    )
}

/** 行首的图片图标；[tinted] 为 true 时按正文颜色着色（单色标志），false 保留原色（品牌彩色标志）。 */
@Composable
internal fun RowImageIcon(painter: Painter, tinted: Boolean) {
    Box(modifier = Modifier.size(RowIconSlot), contentAlignment = Alignment.Center) {
        Image(
            painter = painter,
            contentDescription = null,
            modifier = Modifier.size(RowImageGlyph),
            contentScale = ContentScale.Fit,
            colorFilter = if (tinted) ColorFilter.tint(MiuixTheme.colorScheme.onBackground) else null
        )
    }
}
