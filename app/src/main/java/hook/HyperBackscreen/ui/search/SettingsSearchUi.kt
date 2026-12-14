package hook.HyperBackscreen.ui.search

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import hook.HyperBackscreen.R
import hook.HyperBackscreen.ui.components.CardBlock
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassSearchOverlay
import top.yukonga.miuix.kmp.glass.GlassSearchOverlayDefaults
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

/** 功能页顶部的搜索入口：点一下进入搜索模式（[SettingsSearchOverlay]）。 */
@Composable
internal fun SettingsSearchEntry(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val hint = stringResource(R.string.settings_search_hint)
    val hintColor = MiuixTheme.colorScheme.onSurfaceContainerHigh
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .height(GlassSearchOverlayDefaults.BarHeight)
            .clip(CircleShape)
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClickLabel = hint, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = SearchIcon,
            contentDescription = null,
            modifier = Modifier.size(28.dp),
            tint = hintColor,
        )
        Text(text = hint, color = hintColor, style = MiuixTheme.textStyles.body1)
    }
}

/**
 * 全屏玻璃搜索层（miuix [GlassSearchOverlay]）：按输入的关键词在 [SearchTarget] 里查找，
 * 结果显示标题和所在页面，点结果交给 [onResult]。
 */
@Composable
internal fun SettingsSearchOverlay(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    showBatteryRing: Boolean,
    onResult: (SearchTarget) -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    // 按当前语言取一次文字；语言变化时重建。
    val documents = remember(configuration, showBatteryRing) {
        searchDocuments(context, showBatteryRing)
    }
    val listState = rememberLazyListState()
    val resultTopPadding = 12.dp
    val barPadding = GlassSearchOverlayDefaults.VerticalPadding
    GlassSearchOverlay(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        scrollMaterialThreshold = barPadding + resultTopPadding,
        label = stringResource(R.string.settings_search_hint),
        searchIcon = SearchIcon,
        scrollOffset = {
            when {
                listState.layoutInfo.totalItemsCount == 0 -> 0f
                listState.firstVisibleItemIndex > 0 -> Float.MAX_VALUE
                else -> listState.firstVisibleItemScrollOffset.toFloat()
            }
        },
    ) { query ->
        val results = remember(documents, query) { SettingsSearchMatcher.search(documents, query) }
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = statusTop + GlassSearchOverlayDefaults.BarHeight + barPadding * 2 + resultTopPadding,
                bottom = bottom + 24.dp,
            ),
        ) {
            if (query.isNotBlank() && results.isEmpty()) {
                item(key = "empty") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.settings_search_empty),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.body2,
                        )
                    }
                }
            }
            items(results, key = { it.key.name }) { document ->
                CardBlock(
                    modifier = Modifier.animateItem(),
                    onClick = { onResult(document.key) },
                    pressFeedbackType = PressFeedbackType.Sink,
                ) {
                    BasicComponent(
                        title = document.title,
                        summary = document.path.joinToString(PATH_SEPARATOR),
                    )
                }
            }
            item(key = "bottom") { Spacer(Modifier.height(1.dp)) }
        }
    }
}

private const val PATH_SEPARATOR = " › "

/** 把索引变成当前语言的文字。路径从「功能」或「设置」开始，一直到这一项所在的页面。 */
private fun searchDocuments(context: Context, showBatteryRing: Boolean): List<SearchDocument<SearchTarget>> =
    SearchTarget.entries
        .filter { showBatteryRing || it != SearchTarget.BATTERY_RING }
        .map { target ->
            val pages = target.path.mapNotNull { SearchTarget.pageTitleRes(it) }.map(context::getString)
            // 整页入口的标题就是最后一页的标题，路径只写到它的上一级。
            val shownPages = if (target.anchored) pages else pages.dropLast(1)
            val root = if (target.path.firstOrNull() == hook.HyperBackscreen.ui.navigation.HomeRoute.Settings) {
                emptyList()
            } else {
                listOf(context.getString(R.string.nav_function))
            }
            SearchDocument(
                key = target,
                title = context.getString(target.titleRes),
                summary = target.summaryRes?.let(context::getString),
                path = root + shownPages,
            )
        }

private val SearchIcon by lazy { MiuixIcons.Symbol.Search.toImageVector(defaultSize = 20.dp) }
