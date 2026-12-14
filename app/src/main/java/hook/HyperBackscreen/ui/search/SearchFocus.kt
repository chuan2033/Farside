package hook.HyperBackscreen.ui.search

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import hook.HyperBackscreen.ui.navigation.HomeRoute
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 搜索结果跳转后要定位的那一项。由主界面持有：点结果时设置 [request]，目标页的锚点找到自己后
 * 滚动过去并高亮，结束时清掉。
 */
internal class SearchFocus {
    /** 每次点结果新建一个，重复点同一项也会重新定位。 */
    class Request(val target: SearchTarget) {
        var found by mutableStateOf(false)
    }

    var request by mutableStateOf<Request?>(null)
        private set

    fun focus(target: SearchTarget) {
        request = Request(target)
    }

    fun clear(done: Request) {
        if (request === done) request = null
    }
}

internal val LocalSearchFocus = staticCompositionLocalOf<SearchFocus?> { null }

/** 当前页面的路由（导航条目里提供）：锚点和滚动只在目标页面上生效，被盖住的下层页面不动。 */
internal val LocalPageRoute = staticCompositionLocalOf<HomeRoute?> { null }

/** 进入页面的转场时长：等页面滑入后再滚动、高亮。 */
private const val PAGE_SETTLE_MS = 380L
private const val HIGHLIGHT_HOLD_MS = 700L
private const val HIGHLIGHT_FADE_MS = 900
/** 一直没等到锚点出现（选项被隐藏或还在加载）就放弃，最多这么久。 */
private const val SEARCH_SCROLL_LIMIT_MS = 2500L
private const val HIGHLIGHT_ALPHA = 0.16f

/** 标出一行设置：搜索跳转到 [target] 时滚动到这一行并闪一下主题色底。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.searchAnchor(target: SearchTarget): Modifier {
    val focus = LocalSearchFocus.current ?: return this
    val route = LocalPageRoute.current
    val requester = remember { BringIntoViewRequester() }
    val highlight = remember { Animatable(0f) }
    val color = MiuixTheme.colorScheme.primary
    val request = focus.request
    LaunchedEffect(request) {
        if (request == null || request.target != target || route != target.page) return@LaunchedEffect
        request.found = true
        delay(PAGE_SETTLE_MS)
        requester.bringIntoView()
        highlight.snapTo(1f)
        delay(HIGHLIGHT_HOLD_MS)
        highlight.animateTo(0f, tween(HIGHLIGHT_FADE_MS))
        focus.clear(request)
    }
    return this
        .bringIntoViewRequester(requester)
        .drawBehind {
            val amount = highlight.value
            if (amount > 0f) drawRect(color.copy(alpha = HIGHLIGHT_ALPHA * amount))
        }
}

/**
 * 页面列表配合搜索定位：目标行还没进入列表（懒加载，在屏幕下方）时往下翻，直到锚点出现；
 * 翻到底仍没有（只在某个开关打开时才显示的选项）改为定位 [SearchTarget.fallback]，整页入口直接结束。
 */
@Composable
internal fun SearchScrollEffect(listState: LazyListState) {
    val focus = LocalSearchFocus.current ?: return
    val route = LocalPageRoute.current
    val request = focus.request
    LaunchedEffect(request) {
        if (request == null || route == null || request.target.page != route) return@LaunchedEffect
        if (!request.target.anchored) {
            focus.clear(request)
            return@LaunchedEffect
        }
        delay(PAGE_SETTLE_MS)
        val deadline = System.currentTimeMillis() + SEARCH_SCROLL_LIMIT_MS
        while (!request.found && System.currentTimeMillis() < deadline) {
            if (listState.canScrollForward) {
                listState.scrollBy(listState.layoutInfo.viewportSize.height * 0.6f)
            }
            delay(48)
        }
        if (request.found) return@LaunchedEffect
        val fallback = request.target.fallback
        if (fallback != null && focus.request === request) {
            listState.scrollToItem(0)
            focus.focus(fallback)
        } else {
            focus.clear(request)
        }
    }
}
