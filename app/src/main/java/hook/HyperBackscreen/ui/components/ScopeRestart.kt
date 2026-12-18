package hook.HyperBackscreen.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import hook.HyperBackscreen.R
import hook.HyperBackscreen.common.Constants
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.glass.GlassDialogButtonDefaults
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 可以手动重启的作用域。顺序与功能页分组一致：系统框架、背屏、主题壁纸；智能助理没有对应分组，列在最后。 */
internal enum class RestartScope(@get:StringRes val labelRes: Int, val packageName: String) {
    SYSTEM(R.string.restart_system, Constants.SYSTEM_PACKAGE),
    BACKSCREEN(R.string.restart_backscreen, Constants.TARGET_PACKAGE),
    THEME_MANAGER(R.string.restart_theme_manager, Constants.THEME_STORE_PACKAGE),
    PERSONAL_ASSISTANT(R.string.restart_personal_assistant, Constants.PERSONAL_ASSISTANT_PACKAGE),
}

/** 手动重启作用域的入口，参数是包名列表；含系统框架的包名时重启手机。由主界面提供。 */
internal val LocalScopeRestarter = staticCompositionLocalOf<((List<String>) -> Unit)?> { null }

/**
 * 二级页右上角的重启菜单：顶栏按钮展开 miuix 玻璃下拉，列出本页设置所在的作用域，点一项就重启它。
 * 系统框架不能单独重启，点它先弹确认，确认后重启手机。
 * 按钮放进顶栏 actions，[ScopeRestartOverlay] 放进页面 overlay 层，两者共用同一个状态。
 */
internal class ScopeRestartMenuState(
    val scopes: List<RestartScope>,
    val anchor: GlassPopupAnchor,
    val restart: (List<String>) -> Unit,
) {
    var menuShown by mutableStateOf(false)
    var rebootConfirmShown by mutableStateOf(false)
}

/** 没有作用域或主界面没提供重启入口时返回 null，页面不显示按钮。 */
@Composable
internal fun rememberScopeRestartMenuState(scopes: List<RestartScope>): ScopeRestartMenuState? {
    val restarter = LocalScopeRestarter.current
    val anchor = rememberGlassPopupAnchor()
    return remember(scopes, restarter, anchor) {
        if (scopes.isEmpty() || restarter == null) null else ScopeRestartMenuState(scopes, anchor, restarter)
    }
}

@Composable
internal fun ScopeRestartButton(state: ScopeRestartMenuState) {
    TopBarIconButton(
        onClick = { state.menuShown = true },
        // 菜单从按钮本身变形展开，收起时缩回按钮；按钮的玻璃底由弹窗接管，只复制中间的图标。
        modifier = Modifier.glassPopupAnchor(
            state.anchor,
            cornerRadius = GlassTopAppBarDefaults.ButtonSize / 2,
            floating = true,
        ),
    ) {
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.Refresh, defaultSize = 28.dp),
            contentDescription = stringResource(R.string.restart_scope),
            modifier = Modifier.glassPopupAnchorContent(state.anchor),
            tint = MiuixTheme.colorScheme.onBackground
        )
    }
}

@Composable
internal fun BoxScope.ScopeRestartOverlay(state: ScopeRestartMenuState) {
    GlassTransformPopup(
        show = state.menuShown,
        onDismissRequest = { state.menuShown = false },
        anchor = state.anchor,
        backdrop = LocalPageBackdrop.current,
        simplified = true,
        anchorContent = {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Refresh, defaultSize = 28.dp),
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onBackground
            )
        },
    ) {
        state.scopes.forEach { scope ->
            GlassPopupItem(
                text = stringResource(scope.labelRes),
                summary = if (scope == RestartScope.SYSTEM) stringResource(R.string.restart_device_confirm) else null,
                onClick = {
                    state.menuShown = false
                    if (scope == RestartScope.SYSTEM) {
                        state.rebootConfirmShown = true
                    } else {
                        state.restart(listOf(scope.packageName))
                    }
                },
            )
        }
    }
    AppDialog(
        show = state.rebootConfirmShown,
        title = stringResource(R.string.restart_device_confirm),
        summary = stringResource(R.string.restart_device_summary),
        onDismissRequest = { state.rebootConfirmShown = false }
    ) {
        DialogButtonRow(
            secondaryText = stringResource(R.string.common_cancel),
            onSecondary = { state.rebootConfirmShown = false },
            primaryText = stringResource(R.string.restart_device_confirm),
            primaryColors = GlassDialogButtonDefaults.buttonColors(GlassDialogButtonRole.Destructive),
            onPrimary = {
                state.rebootConfirmShown = false
                state.restart(listOf(RestartScope.SYSTEM.packageName))
            }
        )
    }
}
