package hook.HyperBackscreen.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow

/**
 * 卡片里的分段选择：miuix [TabRowWithContour]，默认配色就是给卡片底色设计的（官方示例同样放在 Card 里）。
 * 各段平分卡片内的宽度。
 */
@Composable
internal fun CardTabRow(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    TabRowWithContour(
        tabs = tabs,
        selectedTabIndex = selectedIndex,
        onTabSelected = onSelect,
        modifier = modifier.fillMaxWidth(),
        maxWidth = Dp.Infinity,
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
