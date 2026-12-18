package hook.HyperBackscreen.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 卡片里的玻璃分段选择：miuix [GlassSegmentedTabRow]，采样一层卡片底色，
 * 外观与顶栏固定区的分段条是同一种。各段平分卡片内的宽度。
 */
@Composable
internal fun CardGlassTabRow(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    FallbackSegmentedTabRow(
        tabs = tabs,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        backgroundColor = MiuixTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth(),
    )
}

/**
 * 顶栏固定区标签栏在关闭顶栏模糊时的回退：[GlassSegmentedTabRow] 必须有采样源，
 * 这里给它单独记录一层页面底色，外观与开着模糊时保持同一种分段条。
 */
@Composable
internal fun FallbackSegmentedTabRow(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    backgroundColor: Color,
    modifier: Modifier = Modifier,
) {
    val backdrop = rememberLayerBackdrop()
    Box(modifier = modifier) {
        Box(Modifier.matchParentSize().layerBackdrop(backdrop).background(backgroundColor))
        GlassSegmentedTabRow(
            tabs = tabs,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            backdrop = backdrop,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
