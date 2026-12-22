package hook.HyperBackscreen.panel

import android.app.Activity
import android.content.Context
import android.os.Build
import hook.HyperBackscreen.batteryring.BatteryRingGeometry
import hook.HyperBackscreen.batteryring.BatteryRingHost
import hook.HyperBackscreen.batteryring.BatteryRingStyle
import hook.HyperBackscreen.bridge.DiagnosticLogStore
import hook.HyperBackscreen.bridge.PrefsBridge
import hook.HyperBackscreen.bridge.RearCastClient
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.common.RearCastPolicy
import hook.HyperBackscreen.hook.subscreen.AutoWallpaperRotationHost
import hook.HyperBackscreen.lyric.RearLyricHost
import hook.HyperBackscreen.model.AutoWallpaperInterval
import hook.HyperBackscreen.model.RearScreenOffTimeout

/** 设置页里的一张卡片：显示什么、点一下做什么。绘制在 [PanelTileFactory]。 */
internal sealed interface PanelTileSpec {
    val title: String
}

/** 开关：点一下切换开 / 关。 */
internal class ToggleTileSpec(
    override val title: String,
    val onText: String,
    val offText: String,
    val read: () -> Boolean,
    val write: (Context, Boolean) -> Boolean,
    val onSaved: (Activity, Boolean) -> Unit = { _, _ -> },
) : PanelTileSpec

/** 循环项：点一下换到下一档。 */
internal class CycleTileSpec(
    override val title: String,
    /** 取值 to 显示文字，按点击循环的顺序排列。 */
    val options: List<Pair<String, String>>,
    val read: () -> String,
    val write: (Context, String) -> Boolean,
    val onSaved: (Activity, String) -> Unit = { _, _ -> },
) : PanelTileSpec {
    fun labelOf(value: String): String = options.firstOrNull { it.first == value }?.second ?: value

    /** [value] 之后的一档；最后一档之后、以及不在列表里的取值都回到第一档。 */
    fun next(value: String): String = options[(options.indexOfFirst { it.first == value } + 1) % options.size].first
}

/**
 * 动作：点一下执行一次，不保存任何偏好。执行期间整张卡片置灰、不接受重复点击；
 * 失败原因显示在标签行的状态提示里。
 */
internal class ActionTileSpec(
    override val title: String,
    /** 状态未知（离屏预览、查询还没返回）时显示的文字。 */
    val defaultText: String,
    /** 打开面板、执行完动作后各调一次，异步给出要显示的文字（回调在主线程）。 */
    val refresh: (Context, (String) -> Unit) -> Unit,
    /** 执行动作；完成时在主线程回调结果。 */
    val run: (Activity, (ActionOutcome) -> Unit) -> Unit,
) : PanelTileSpec

/** 系统网络开关，[type] 为 `Constants.PANEL_NETWORK_*`。 */
internal class NetworkTileSpec(
    override val title: String,
    val type: String,
) : PanelTileSpec

/** 动作结果：[error] 非空时提示失败原因；[dismissPanel] 为 true 时关闭面板。 */
internal class ActionOutcome(val error: String?, val dismissPanel: Boolean)

/** 面板设置页的全部卡片。新增一张卡片只需要在这里加一项。 */
internal object PanelTileSpecs {
    fun all(strings: PanelStrings): List<PanelTileSpec> = buildList {
        add(ToggleTileSpec(
            title = strings.longPressTitle,
            onText = strings.longPressOn,
            offText = strings.longPressOff,
            read = { PrefsBridge.readDisableLongPressForRemote() },
            write = { context, value -> PrefsBridge.requestDisableLongPressWrite(context, value) },
        ))
        add(ToggleTileSpec(
            title = strings.wallpaperLimitTitle,
            onText = strings.wallpaperLimitOn,
            offText = strings.wallpaperLimitOff,
            read = { PrefsBridge.readRemoveWallpaperLimitForRemote() },
            write = { context, value -> PrefsBridge.requestRemoveWallpaperLimitWrite(context, value) },
        ))
        if (BatteryRingGeometry.isCalibratedDevice(Build.DEVICE)) {
            add(batteryRing(strings))
            add(batteryRingStyle(strings))
        }
        add(CycleTileSpec(
            title = strings.offTimeoutTitle,
            options = RearScreenOffTimeout.entries.map { it.prefValue to strings.label(it.labelRes, it.prefValue) },
            read = { RearScreenOffTimeout.fromPref(PrefsBridge.readRearScreenOffTimeoutForRemote()).prefValue },
            write = { context, value ->
                PrefsBridge.requestPanelStringWrite(context, Constants.KEY_REAR_SCREEN_OFF_TIMEOUT, value)
            },
        ))
        add(autoWallpaper(strings))
        add(ToggleTileSpec(
            title = strings.appCardLimitTitle,
            onText = strings.appCardLimitOn,
            offText = strings.appCardLimitOff,
            read = { PrefsBridge.readRemoveAppCardLimitForRemote() },
            write = { context, value -> PrefsBridge.requestRemoveAppCardLimitWrite(context, value) },
        ))
        // 歌词由本进程的 RearLyricHost 绘制：保存后直接通知它，与模块 App 的同步广播效果相同。
        add(ToggleTileSpec(
            title = strings.rearLyricTitle,
            onText = strings.rearLyricOn,
            offText = strings.rearLyricOff,
            read = { PrefsBridge.readEnableRearLyricForRemote() },
            write = { context, value -> PrefsBridge.requestEnableRearLyricWrite(context, value) },
            onSaved = { _, value -> RearLyricHost.onPanelPreferenceChanged(Constants.KEY_ENABLE_REAR_LYRIC, value) },
        ))
        add(ToggleTileSpec(
            title = strings.lyricInAodTitle,
            onText = strings.lyricInAodOn,
            offText = strings.lyricInAodOff,
            read = { PrefsBridge.readRearLyricInAodForRemote() },
            write = { context, value -> PrefsBridge.requestRearLyricInAodWrite(context, value) },
            onSaved = { _, value -> RearLyricHost.onPanelPreferenceChanged(Constants.KEY_REAR_LYRIC_IN_AOD, value) },
        ))
        add(rearCast(strings))
        add(NetworkTileSpec(strings.wifiTitle, Constants.PANEL_NETWORK_WIFI))
        add(NetworkTileSpec(strings.mobileDataTitle, Constants.PANEL_NETWORK_MOBILE_DATA))
    }

    private fun batteryRing(strings: PanelStrings) = ToggleTileSpec(
        title = strings.batteryRingTitle,
        onText = strings.batteryRingOn,
        offText = strings.batteryRingOff,
        read = { PrefsBridge.readEnableBatteryRingForRemote() },
        write = { context, value -> PrefsBridge.requestEnableBatteryRingWrite(context, value) },
        onSaved = { activity, value -> BatteryRingHost.setEnabled(activity, value) },
    )

    private fun batteryRingStyle(strings: PanelStrings) = CycleTileSpec(
        title = strings.ringStyleTitle,
        options = BatteryRingStyle.entries.map { it.prefValue to strings.label(it.labelRes, it.prefValue) },
        read = {
            BatteryRingStyle.fromPref(PrefsBridge.readBatteryLayoutForRemote(Constants.KEY_BATTERY_RING_STYLE)).prefValue
        },
        write = { context, value ->
            PrefsBridge.requestPanelStringWrite(context, Constants.KEY_BATTERY_RING_STYLE, value)
        },
        onSaved = { activity, _ -> BatteryRingHost.sync(activity) },
    )

    private fun autoWallpaper(strings: PanelStrings): CycleTileSpec {
        val presets = AutoWallpaperInterval.entries.map { it.prefValue to strings.label(it.labelRes, it.prefValue) }
        val saved = PrefsBridge.readAutoWallpaperIntervalForRemote()
        val custom = customInterval(saved)?.let { saved to strings.customIntervalLabel(it) }
        return CycleTileSpec(
            title = strings.autoWallpaperTitle,
            options = presets + listOfNotNull(custom),
            read = { PrefsBridge.readAutoWallpaperIntervalForRemote() },
            write = { context, value ->
                PrefsBridge.requestPanelStringWrite(context, Constants.KEY_AUTO_WALLPAPER_INTERVAL_MINUTES, value)
            },
            // 定时器就在本进程里，直接通知它按新间隔重排（同步广播要求模块签名权限，宿主发不出）。
            onSaved = { _, value -> AutoWallpaperRotationHost.updateIntervalForAll(value.toInt()) },
        )
    }

    /** 用户自定义的换壁纸间隔（分钟）；预设档位和无效值返回 null。 */
    fun customInterval(value: String): Int? = value.toIntOrNull()
        ?.takeIf { minutes -> minutes > 0 && AutoWallpaperInterval.entries.none { it.minutes == minutes } }

    /**
     * 「投放」：背屏上有被投放的应用时显示「拉回主屏」，否则显示「切到背屏」（把主屏当前应用移过来）。
     * 真正的执行者在 system_server（RearCastHost），这里只发请求、读结果。
     */
    private fun rearCast(strings: PanelStrings): ActionTileSpec {
        // 最近一次查到的状态；null = 还没查到，点击时交给 system_server 按「切换」处理。
        var rearHasApp: Boolean? = null
        fun text() = if (rearHasApp == true) strings.castToMain else strings.castToRear
        return ActionTileSpec(
            title = strings.castTitle,
            defaultText = strings.castToRear,
            refresh = { context, update ->
                RearCastClient.send(context, Constants.REAR_CAST_OP_QUERY) { outcome, _ ->
                    rearHasApp = outcome.rearHasApp()
                    update(text())
                }
            },
            run = { activity, done ->
                // 按卡片上显示的文字执行，避免「显示切到背屏、实际却拉回」。
                val op = when (rearHasApp) {
                    true -> Constants.REAR_CAST_OP_TO_MAIN
                    false -> Constants.REAR_CAST_OP_TO_REAR
                    null -> Constants.REAR_CAST_OP_TOGGLE
                }
                RearCastClient.send(activity, op) { outcome, packageName ->
                    DiagnosticLogStore.recordRemoteAsync(
                        activity, "quick_panel rear_cast op=$op outcome=$outcome pkg=$packageName")
                    outcome.rearHasApp()?.let { rearHasApp = it }
                    done(
                        ActionOutcome(
                            error = if (outcome.isSuccess()) null else strings.castMessage(outcome),
                            // 应用已经盖在背屏桌面上，面板留着没有意义。
                            dismissPanel = outcome == RearCastPolicy.Outcome.MOVED_TO_REAR,
                        ),
                    )
                }
            },
        )
    }
}
