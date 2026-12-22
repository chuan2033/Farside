package hook.HyperBackscreen.ui

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import hook.HyperBackscreen.app.ModuleApp
import hook.HyperBackscreen.ui.components.LocalRootBackdrop
import hook.HyperBackscreen.ui.components.LocalUiFeedback
import hook.HyperBackscreen.ui.components.UiFeedback
import hook.HyperBackscreen.ui.components.rememberUiFeedback
import hook.HyperBackscreen.ui.config.RestorePreferencesDialog
import hook.HyperBackscreen.ui.config.RestoreRequest
import hook.HyperBackscreen.ui.config.rememberBackupPicker
import hook.HyperBackscreen.ui.state.HomeController
import hook.HyperBackscreen.ui.theme.LocalAppColors
import hook.HyperBackscreen.ui.theme.LocalThemeState
import hook.HyperBackscreen.ui.theme.ThemeState
import hook.HyperBackscreen.ui.theme.appColors
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 应用根界面：主题、窗口、全局弹窗。设置项的状态与操作在 [HomeController]。 */
@Composable
internal fun RearScreenApp() {
    val feedback = rememberUiFeedback()
    val controller = rememberHomeController(feedback)
    val restoreRequest = remember { RestoreRequest() }
    val pickBackup = rememberBackupPicker(restoreRequest, feedback)
    AppTheme(feedback) {
        // 根 Scaffold：所有覆盖层弹窗 / 玻璃下拉都挂到这里的全屏宿主上（在下面的采样层之外，不会采样成环）。
        // 透明底、不吃 inset，对页面布局没有影响。根 backdrop 记录整个导航内容，玻璃弹窗和下拉从这里取模糊。
        val rootBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
        Scaffold(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { _ ->
            CompositionLocalProvider(LocalRootBackdrop provides rootBackdrop) {
                Box(Modifier.fillMaxSize().layerBackdrop(rootBackdrop)) {
                    HomeScreen(controller = controller, onRestorePreferences = pickBackup)
                }
                StartupDialogs(checkUpdates = controller.app.checkUpdates)
                RestorePreferencesDialog(restoreRequest, onConfirm = controller::restorePreferences)
            }
        }
    }
}

/** 创建 [HomeController]，并在偏好变化、回到前台、模块服务连接变化时刷新它。 */
@Composable
private fun rememberHomeController(feedback: UiFeedback): HomeController {
    val context = LocalContext.current
    // 取字符串用配置感知的 LocalResources：切语言 / 深色模式后不会拿到旧配置下的文案。
    val resources by rememberUpdatedState(LocalResources.current)
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val controller = remember(context, scope, feedback) {
        HomeController(context, scope, feedback) { resources }
    }
    LaunchedEffect(controller) { controller.loadLauncherIconState() }
    LaunchedEffect(controller) { controller.awaitActivation() }
    DisposableEffect(controller, lifecycleOwner) {
        var disposed = false
        // 监听可能在任意线程回调：切到主线程再读当前偏好。
        val listener = Runnable {
            scope.launch { if (!disposed) controller.refresh() }
        }
        val subscription = controller.observe(listener)
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) listener.run()
        }
        ModuleApp.addServiceListener(listener)
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        listener.run()
        onDispose {
            disposed = true
            subscription.close()
            ModuleApp.removeServiceListener(listener)
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            controller.flushPendingColors()
        }
    }
    return controller
}

@Composable
private fun AppTheme(feedback: UiFeedback, content: @Composable () -> Unit) {
    val context = LocalContext.current
    // 主题相关设置（颜色模式、Monet 强调色、页面缩放等）集中在 ThemeState，主题页直接读写它。
    val themeState = remember { ThemeState(context) }
    val isDark = themeState.themeMode.resolve(isSystemInDarkTheme())
    SystemBars(isDark)
    MiuixTheme(controller = themeState.rememberController(isDark)) {
        // miuix 的 Colors 实例在主题内保持不变、各色值是快照状态：用 derivedStateOf 跟踪读到的色值，
        // 换主题、切明暗时项目颜色跟着重算。
        val scheme = MiuixTheme.colorScheme
        val dynamicColor = MiuixTheme.isDynamicColor
        val projectColors by remember(scheme, dynamicColor) {
            derivedStateOf { appColors(scheme, dynamicColor) }
        }
        // 页面缩放：和 KernelSU 一样直接缩放 Compose 的 density，字体缩放保持系统设置。
        val systemDensity = LocalDensity.current
        val scaledDensity = remember(systemDensity, themeState.pageScale) {
            Density(systemDensity.density * themeState.pageScale, systemDensity.fontScale)
        }
        CompositionLocalProvider(
            LocalUiFeedback provides feedback,
            LocalAppColors provides projectColors,
            LocalThemeState provides themeState,
            LocalDensity provides scaledDensity,
            content = content,
        )
    }
}

/** 状态栏与导航栏全透明，图标深浅跟随应用内的明暗。 */
@Composable
private fun SystemBars(isDark: Boolean) {
    val context = LocalContext.current
    DisposableEffect(isDark) {
        val activity = context as? ComponentActivity
        activity?.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { isDark },
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { isDark },
        )
        activity?.window?.isNavigationBarContrastEnforced = false
        onDispose {}
    }
    LaunchedEffect(isDark) {
        val activity = context as? ComponentActivity ?: return@LaunchedEffect
        WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }
    }
}
