package hook.HyperBackscreen.ui.state

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Resources
import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import hook.HyperBackscreen.R
import hook.HyperBackscreen.app.ModuleApp
import hook.HyperBackscreen.batteryring.BatteryPercentPosition
import hook.HyperBackscreen.batteryring.BatteryRingLayout
import hook.HyperBackscreen.bridge.HostSync
import hook.HyperBackscreen.bridge.ModulePreferencesSnapshot
import hook.HyperBackscreen.bridge.PrefsBridge
import hook.HyperBackscreen.bridge.RearScreenTimeoutSync
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.common.PackageListCodec
import hook.HyperBackscreen.lyric.LyricSourceMode
import hook.HyperBackscreen.model.AutoWallpaperOrder
import hook.HyperBackscreen.model.RearScreenOffTimeout
import hook.HyperBackscreen.model.RearScreenSchedulePrefs
import hook.HyperBackscreen.rearmusic.RearMusicCardColor
import hook.HyperBackscreen.ui.battery.BatteryColorSlot
import hook.HyperBackscreen.ui.battery.BatteryColorTarget
import hook.HyperBackscreen.ui.battery.with
import hook.HyperBackscreen.ui.components.UiFeedback
import hook.HyperBackscreen.ui.config.PreferencesBackup
import hook.HyperBackscreen.ui.function.RearMediaSwitch
import hook.HyperBackscreen.ui.function.RearMediaSwitches
import hook.HyperBackscreen.ui.function.RearWidgetSelection
import hook.HyperBackscreen.ui.home.ActivationState
import hook.HyperBackscreen.ui.theme.BottomBarStyle
import hook.HyperBackscreen.ui.util.AppLanguage
import hook.HyperBackscreen.ui.util.LauncherIconController
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 主界面的状态与操作：每个设置项对应一个方法，方法里更新界面状态、写偏好，
 * 再让宿主生效（发广播或重启作用域）。全部方法在主线程调用。
 */
@Stable
internal class HomeController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val feedback: UiFeedback,
    private val resources: () -> Resources,
) {
    private val preferences: SharedPreferences =
        context.getSharedPreferences(Constants.PREF_GROUP, Context.MODE_PRIVATE)
    private val scopes = ScopeRefresher(scope, feedback, resources)

    // 首帧初始值一次性从 App 本地缓存读出（无 Binder）。远程偏好与本地缓存的同步由 ModuleApp
    // 绑定服务时的 PrefsBridge.syncOnServiceAvailable 完成，写回本地后经 observe 刷新界面。
    var settings by mutableStateOf(HomeSettings.of(ModulePreferencesSnapshot.read(preferences)))
        private set

    var app by mutableStateOf(readAppSettings())
        private set

    /** 服务绑定前是「检测中」；绑定成功即激活，等待超时仍未绑定才判定未激活。 */
    var moduleActivated by mutableStateOf(
        if (ModuleApp.getService() != null) ActivationState.ACTIVE else ActivationState.CHECKING
    )
        private set
    private var activationTimedOut = false

    /** 提交要等 Binder 返回的设置，提交期间忽略同组的重复点击。 */
    private enum class SaveGroup { EIGHTEEN_PRO, BATTERY_RING, LONG_PRESS, APP_CARD, REAR_LYRIC }

    private val saving = mutableSetOf<SaveGroup>()
    private val pendingColorWrites = mutableMapOf<String, Pair<String, Job>>()

    /** 音乐白名单在选择页里改过：离开选择页时重启一次背屏中心（宿主只在加载卡片时读名单）。 */
    private var musicWidgetWhitelistDirty = false

    fun observe(invalidate: Runnable) = ModulePreferencesSnapshot.observe(preferences, invalidate)

    /** 处理事件时才读取当前偏好，排队中的多次刷新不会把旧值写回界面。 */
    fun refresh() {
        settings = HomeSettings.of(ModulePreferencesSnapshot.read(preferences))
        moduleActivated = when {
            ModuleApp.getService() != null -> ActivationState.ACTIVE
            // 服务断开（之前已激活）或等待超时后仍没有服务，才算未激活。
            moduleActivated == ActivationState.ACTIVE || activationTimedOut -> ActivationState.INACTIVE
            else -> ActivationState.CHECKING
        }
    }

    suspend fun awaitActivation() {
        delay(ActivationBindTimeoutMillis)
        activationTimedOut = true
        if (ModuleApp.getService() == null) moduleActivated = ActivationState.INACTIVE
    }

    /** 桌面图标状态是 PackageManager Binder 调用，在 IO 线程读。 */
    suspend fun loadLauncherIconState() {
        val hidden = withContext(Dispatchers.IO) { LauncherIconController.isHidden(context) }
        app = app.copy(launcherIconHidden = hidden)
    }

    fun restartScopes(packageNames: List<String>) {
        // 手动重启：不依赖刚改的设置，服务未连接也照常执行。
        scopes.refresh(packageNames, allowSystemReboot = true, afterPreferenceWrite = false)
    }

    fun setEnable18ProFeatures(value: Boolean) = exclusive(SaveGroup.EIGHTEEN_PRO) {
        val saved = withContext(Dispatchers.IO) { PrefsBridge.writeEnable18ProFeaturesFromUi(context, value) }
        if (saved) {
            settings = settings.copy(enable18ProFeatures = value)
            restart(Constants.TARGET_PACKAGE, Constants.THEME_STORE_PACKAGE, Constants.PERSONAL_ASSISTANT_PACKAGE)
        } else {
            feedback.show(text(R.string.settings_save_failed))
        }
    }

    fun setEnableBatteryRing(value: Boolean) = commit(
        SaveGroup.BATTERY_RING,
        update = { copy(enableBatteryRing = value) },
        write = { PrefsBridge.writeEnableBatteryRingFromUi(context, value) },
        notifyHost = { HostSync.batteryRing(context, Constants.KEY_ENABLE_BATTERY_RING, value) },
    )

    fun setDisableLongPress(value: Boolean) = commit(
        SaveGroup.LONG_PRESS,
        update = { copy(disableLongPress = value) },
        write = { PrefsBridge.writeDisableLongPressFromUi(context, value) },
        notifyHost = { HostSync.batteryRing(context, Constants.KEY_DISABLE_LONG_PRESS_EDIT, value) },
    )

    fun setRemoveWallpaperLimit(value: Boolean) {
        settings = settings.copy(removeWallpaperLimit = value)
        PrefsBridge.writeRemoveWallpaperLimitFromUi(context, value)
        restart(Constants.THEME_STORE_PACKAGE)
    }

    fun setRemoveAppCardLimit(value: Boolean) {
        settings = settings.copy(removeAppCardLimit = value)
        PrefsBridge.writeRemoveAppCardLimitFromUi(context, value)
        restart(Constants.TARGET_PACKAGE)
    }

    fun setAutoWallpaperInterval(minutes: Int) {
        settings = settings.copy(autoWallpaperInterval = minutes)
        PrefsBridge.writeAutoWallpaperIntervalFromUi(context, minutes.toString())
        HostSync.autoWallpaper(context, minutes)
    }

    fun setAutoWallpaperOrder(order: AutoWallpaperOrder) {
        settings = settings.copy(autoWallpaperOrder = order)
        // 宿主的调度器每次 tick 都会现读这个键，不依赖广播，改完下一轮就按新顺序来。
        PrefsBridge.writeAutoWallpaperOrderFromUi(context, order.prefValue)
    }

    fun setRearScreenOffTimeout(timeout: RearScreenOffTimeout) {
        settings = settings.copy(rearScreenOffTimeout = timeout)
        PrefsBridge.writeRearScreenOffTimeoutFromUi(context, timeout.prefValue)
        RearScreenTimeoutSync.apply(timeout)
    }

    fun setRearScreenSchedule(schedule: RearScreenSchedulePrefs) {
        settings = settings.copy(rearScreenSchedule = schedule)
        PrefsBridge.writeRearScreenScheduleEnabledFromUi(context, schedule.enabled)
        PrefsBridge.writeRearScreenScheduleStartFromUi(context, schedule.start)
        PrefsBridge.writeRearScreenScheduleEndFromUi(context, schedule.end)
        PrefsBridge.writeRearScreenScheduleModeFromUi(context, schedule.mode)
    }

    fun setFixRearScreenApply(value: Boolean) {
        settings = settings.copy(fixRearScreenApply = value)
        PrefsBridge.writeFixRearScreenApplyFromUi(context, value)
        restart(Constants.TARGET_PACKAGE, Constants.THEME_STORE_PACKAGE)
    }

    fun setFaceEnrollmentCompat(value: Boolean) {
        settings = settings.copy(faceEnrollmentCompat = value)
        PrefsBridge.writeFaceEnrollmentCompatFromUi(context, value)
        restart(Constants.THEME_STORE_PACKAGE)
    }

    /** Hook 在 system_server（android 作用域），无法单独重启作用域，改完需重启手机。 */
    fun setKeepRearScreenOnInGame(value: Boolean) {
        settings = settings.copy(keepRearScreenOnInGame = value)
        PrefsBridge.writeKeepRearScreenOnInGameFromUi(context, value)
    }

    fun setBottomBarStyle(style: BottomBarStyle) {
        app = app.copy(bottomBarStyle = style)
        PrefsBridge.writeBottomBarStyle(context, style.prefValue)
    }

    fun setBottomBarBlur(value: Boolean) {
        app = app.copy(bottomBarBlur = value)
        PrefsBridge.writeBottomBarBlur(context, value)
    }

    fun setShowFunctionCount(value: Boolean) {
        app = app.copy(showFunctionCount = value)
        PrefsBridge.writeShowFunctionCount(context, value)
    }

    fun setAppLanguage(language: AppLanguage) {
        app = app.copy(appLanguage = language)
        AppLanguage.apply(context, language)
    }

    fun setCheckUpdates(value: Boolean) {
        app = app.copy(checkUpdates = value)
        PrefsBridge.writeCheckUpdates(context, value)
    }

    fun setEnableAppCard(value: Boolean) = exclusive(SaveGroup.APP_CARD) {
        if (value) {
            val saved = withContext(Dispatchers.IO) { PrefsBridge.requestInstallAppCardFromUi(context) }
            // 未提交成功时安装请求已作为待同步值留在本机，重连后会自动执行，界面跟着显示为开启。
            settings = settings.copy(enableAppCard = true)
            if (saved) restart(Constants.TARGET_PACKAGE) else feedback.show(text(R.string.settings_saved_pending))
        } else {
            settings = settings.copy(enableAppCard = false)
            withContext(Dispatchers.IO) { PrefsBridge.writeEnableAppCardFromUi(context, false) }
            restart(Constants.TARGET_PACKAGE)
        }
    }

    /**
     * 拖动取色盘时每帧都会回调：界面状态立即更新，偏好写入按槽位防抖，停手后才写，
     * 避免每帧一次跨进程写入、各作用域每帧收到变更通知。
     */
    fun setBatteryColor(target: BatteryColorTarget, slot: BatteryColorSlot, value: String) {
        val key = target.keyFor(slot)
        settings = when (target) {
            BatteryColorTarget.RING -> settings.copy(batteryRingColors = settings.batteryRingColors.with(slot, value))
            BatteryColorTarget.PERCENT ->
                settings.copy(batteryPercentColors = settings.batteryPercentColors.with(slot, value))
        }
        pendingColorWrites.remove(key)?.second?.cancel()
        val job = scope.launch {
            delay(ColorWriteDebounceMillis)
            pendingColorWrites.remove(key)
            PrefsBridge.writeBatteryColorFromUi(context, key, value)
        }
        pendingColorWrites[key] = value to job
    }

    /** 页面销毁时把还在防抖中的颜色立即写掉，不丢最后一次修改。 */
    fun flushPendingColors() {
        pendingColorWrites.forEach { (key, pending) ->
            pending.second.cancel()
            PrefsBridge.writeBatteryColorFromUi(context, key, pending.first)
        }
        pendingColorWrites.clear()
    }

    fun setBatteryPercentPosition(position: BatteryPercentPosition) {
        // 切位置时立刻按新位置重读一次布局：水平偏移左右各存一份，切过去要用该侧自己上次调好的值，
        // 等偏好回读会先闪一下旧值。
        settings = settings.copy(
            batteryPercentPosition = position,
            batteryLayout = HomeSettings.batteryLayoutOf(position, ModulePreferencesSnapshot.read(preferences)),
        )
        PrefsBridge.writeBatteryPercentPositionFromUi(context, position.prefValue)
    }

    fun setBatteryLayout(layout: BatteryRingLayout) {
        settings = settings.copy(batteryLayout = layout)
        // 一项一条偏好；键清单由布局自己给出（水平偏移按当前所在侧取键），加项时不用改这里。
        layout.entries(settings.batteryPercentPosition).forEach { (key, value) ->
            PrefsBridge.writeBatteryLayoutFromUi(context, key, value)
        }
    }

    fun setDisableRearScreenCover(value: Boolean) {
        settings = settings.copy(disableRearScreenCover = value)
        PrefsBridge.writeDisableRearScreenCoverFromUi(context, value)
    }

    fun setDoubleTapWakeDisabledPackages(packages: String) {
        // 名单非空即启用，清空名单自动关闭。
        val enabled = PackageListCodec.parse(packages).isNotEmpty()
        val enabledChanged = settings.disableDoubleTapWake != enabled
        settings = settings.copy(doubleTapWakeDisabledPackages = packages, disableDoubleTapWake = enabled)
        PrefsBridge.writeDoubleTapWakeDisabledPackagesFromUi(context, packages)
        if (enabledChanged) PrefsBridge.writeDisableDoubleTapWakeFromUi(context, enabled)
    }

    /** system_server 下一次焦点切换时现读，不重启作用域。 */
    fun setDoubleTapSleepDisabledPackages(packages: String) {
        settings = settings.copy(doubleTapSleepDisabledPackages = packages)
        PrefsBridge.writeDoubleTapSleepDisabledPackagesFromUi(context, packages)
    }

    fun setMusicWidgetWhitelistPackages(packages: String) {
        settings = settings.copy(musicWidgetWhitelistPackages = packages)
        PrefsBridge.writeMusicWidgetWhitelistPackagesFromUi(context, packages)
        musicWidgetWhitelistDirty = true
    }

    /** 选择期间不逐项重启背屏中心，离开选择页后统一重启一次。 */
    fun onMusicWidgetWhitelistPickerClosed() {
        if (!musicWidgetWhitelistDirty) return
        musicWidgetWhitelistDirty = false
        restart(Constants.TARGET_PACKAGE)
    }

    fun setLauncherIconHidden(hidden: Boolean) {
        if (applyLauncherIconHidden(hidden)) return
        feedback.show(text(R.string.settings_save_failed), text(R.string.common_retry)) {
            if (!applyLauncherIconHidden(hidden)) feedback.show(text(R.string.settings_save_failed))
        }
    }

    private fun applyLauncherIconHidden(hidden: Boolean): Boolean {
        val applied = LauncherIconController.setHidden(context, hidden)
        if (applied) app = app.copy(launcherIconHidden = hidden)
        return applied
    }

    fun setThemeSettingsShortcut(value: Boolean) {
        settings = settings.copy(themeSettingsShortcut = value)
        PrefsBridge.writeThemeSettingsShortcutFromUi(context, value)
        restart(Constants.THEME_STORE_PACKAGE)
    }

    fun setSettingsEntry(position: String) {
        settings = settings.copy(settingsEntry = position)
        PrefsBridge.writeSettingsEntryFromUi(context, position)
        val service = ModuleApp.getService()
        val inScope = runCatching { service?.scope?.contains(Constants.SETTINGS_PACKAGE) }.getOrNull()
        if (position != PrefsBridge.DEFAULT_SETTINGS_ENTRY && service != null && inScope == false) {
            requestSettingsScope(service)
        } else {
            // 设置首页在进入时重建列表，重启一次设置进程让新位置立即生效。
            restart(Constants.SETTINGS_PACKAGE)
        }
    }

    /** 系统设置不在作用域里：让 LSPosed 弹出授权，批准后重启设置让入口出现。 */
    private fun requestSettingsScope(service: XposedService) {
        runCatching {
            service.requestScope(
                listOf(Constants.SETTINGS_PACKAGE),
                object : XposedService.OnScopeEventListener {
                    override fun onScopeRequestApproved(approved: List<String>) {
                        scope.launch { restart(Constants.SETTINGS_PACKAGE) }
                    }

                    override fun onScopeRequestFailed(message: String) {
                        scope.launch { feedback.show(text(R.string.config_module_entry_scope_failed)) }
                    }
                }
            )
            feedback.show(text(R.string.config_module_entry_scope_request))
        }.onFailure { feedback.show(text(R.string.config_module_entry_scope_failed)) }
    }

    fun setRearMedia(switch: RearMediaSwitch, value: Boolean) {
        when (switch) {
            // 视频三项只在宿主进程启动时决定装不装 Hook，改完重启对应作用域。
            RearMediaSwitch.VIDEO_RESUME -> {
                updateRearMedia { copy(videoResume = value) }
                PrefsBridge.writeRearVideoResumeFromUi(context, value)
                restart(Constants.TARGET_PACKAGE)
            }
            RearMediaSwitch.VIDEO_UNLOCK_LIMITS -> {
                updateRearMedia { copy(videoUnlockLimits = value) }
                PrefsBridge.writeRearVideoUnlockLimitsFromUi(context, value)
                restart(Constants.THEME_STORE_PACKAGE)
            }
            RearMediaSwitch.VIDEO_KEEP_AUDIO -> {
                updateRearMedia { copy(videoKeepAudio = value) }
                PrefsBridge.writeRearVideoKeepAudioFromUi(context, value)
                restart(Constants.TARGET_PACKAGE, Constants.THEME_STORE_PACKAGE)
            }
            RearMediaSwitch.REAR_LYRIC -> commitLyricSwitch(
                Constants.KEY_ENABLE_REAR_LYRIC, value, PrefsBridge::writeEnableRearLyricFromUi
            ) { copy(rearLyric = value) }
            RearMediaSwitch.REAR_LYRIC_IN_AOD -> commitLyricSwitch(
                Constants.KEY_REAR_LYRIC_IN_AOD, value, PrefsBridge::writeRearLyricInAodFromUi
            ) { copy(rearLyricInAod = value) }
            RearMediaSwitch.REAR_MUSIC_CARD -> commitLyricSwitch(
                Constants.KEY_REAR_MUSIC_CARD, value, PrefsBridge::writeRearMusicCardFromUi
            ) { copy(rearMusicCard = value) }
            RearMediaSwitch.MUSIC_CARD_PROGRESS -> commitLyricSwitch(
                Constants.KEY_REAR_MUSIC_CARD_PROGRESS, value, PrefsBridge::writeRearMusicCardProgressFromUi
            ) { copy(musicCardProgress = value) }
        }
    }

    fun setRearLyricSource(mode: LyricSourceMode) = commitLyricValue(
        Constants.KEY_REAR_LYRIC_SOURCE, mode.prefValue, PrefsBridge::writeRearLyricSourceFromUi
    ) { copy(rearLyricSource = mode) }

    fun setMusicCardColor(color: RearMusicCardColor) = commitLyricValue(
        Constants.KEY_REAR_MUSIC_CARD_COLOR, color.prefValue, PrefsBridge::writeRearMusicCardColorFromUi
    ) { copy(musicCardColor = color) }

    fun backupPreferences() {
        scope.launch {
            val result = withContext(Dispatchers.IO) { PreferencesBackup.backup(context) }
            feedback.show(
                when {
                    result == null -> text(R.string.config_backup_failed)
                    result.previousExportedAt != null ->
                        text(R.string.config_backup_done_overwrite, result.keyCount, result.previousExportedAt)
                    else -> text(R.string.config_backup_done, result.keyCount, result.path)
                }
            )
        }
    }

    fun restorePreferences(uri: Uri) {
        scope.launch {
            val (result, before, after) = withContext(Dispatchers.IO) {
                val before = ModulePreferencesSnapshot.read(preferences)
                val result = PreferencesBackup.restore(context, uri)
                Triple(result, before, ModulePreferencesSnapshot.read(preferences))
            }
            if (result == null) {
                feedback.show(text(R.string.config_restore_failed))
                return@launch
            }
            // 外观类设置不在偏好快照里，手动回读一次；其余经 observe 自动刷新界面。
            app = readAppSettings().copy(launcherIconHidden = app.launcherIconHidden)
            feedback.show(text(R.string.config_restore_done, result.keyCount, result.exportedAt ?: "-"))
            applyRestoreEffects(RestoreEffects.of(before, after), HomeSettings.of(after))
        }
    }

    private suspend fun applyRestoreEffects(effects: RestoreEffects, restored: HomeSettings) {
        if (effects.syncRearScreenOffTimeout) RearScreenTimeoutSync.apply(restored.rearScreenOffTimeout)
        effects.batteryRingSwitches.forEach { (key, value) -> HostSync.batteryRing(context, key, value) }
        if (effects.syncAutoWallpaper) HostSync.autoWallpaper(context, restored.autoWallpaperInterval)
        if (effects.reloadRearWidgets) RearWidgetSelection.reload(context)
        effects.lyricSwitches.forEach { (key, value) -> HostSync.rearLyric(context, key, value) }
        effects.lyricValues.forEach { (key, value) -> HostSync.rearLyric(context, key, value) }
        if (effects.installAppCard) {
            withContext(Dispatchers.IO) { PrefsBridge.requestInstallAppCardFromUi(context) }
        }
        if (effects.restartScopes.isNotEmpty()) scopes.refresh(effects.restartScopes, announceSuccess = false)
    }

    private fun readAppSettings() = AppSettings(
        bottomBarStyle = BottomBarStyle.fromPrefValue(PrefsBridge.readBottomBarStyle(context)),
        bottomBarBlur = PrefsBridge.readBottomBarBlur(context),
        showFunctionCount = PrefsBridge.readShowFunctionCount(context),
        appLanguage = AppLanguage.current(context),
        checkUpdates = PrefsBridge.readCheckUpdates(context),
    )

    private fun updateRearMedia(update: RearMediaSwitches.() -> RearMediaSwitches) {
        settings = settings.copy(rearMedia = settings.rearMedia.update())
    }

    /** 歌词与音乐卡片：提交成功后发广播，背屏中心即时生效，不重启。 */
    private fun commitLyricSwitch(
        key: String,
        value: Boolean,
        write: (Context, Boolean) -> Boolean,
        update: RearMediaSwitches.() -> RearMediaSwitches,
    ) = commit(
        SaveGroup.REAR_LYRIC,
        update = { copy(rearMedia = rearMedia.update()) },
        write = { write(context, value) },
        notifyHost = { HostSync.rearLyric(context, key, value) },
    )

    private fun commitLyricValue(
        key: String,
        value: String,
        write: (Context, String) -> Boolean,
        update: RearMediaSwitches.() -> RearMediaSwitches,
    ) = commit(
        SaveGroup.REAR_LYRIC,
        update = { copy(rearMedia = rearMedia.update()) },
        write = { write(context, value) },
        notifyHost = { HostSync.rearLyric(context, key, value) },
    )

    /**
     * 先更新界面，再在 IO 线程同步提交，成功后通知宿主。提交失败时新值已作为待同步值留在本机，
     * 重连后会补交生效，所以界面保持新值并提示「已暂存」。
     */
    private fun commit(
        group: SaveGroup,
        update: HomeSettings.() -> HomeSettings,
        write: () -> Boolean,
        notifyHost: () -> Unit,
    ) = exclusive(group) {
        settings = settings.update()
        val saved = withContext(Dispatchers.IO) { write() }
        if (saved) notifyHost() else feedback.show(text(R.string.settings_saved_pending))
    }

    private fun exclusive(group: SaveGroup, block: suspend () -> Unit) {
        if (!saving.add(group)) return
        scope.launch {
            try {
                block()
            } finally {
                saving.remove(group)
            }
        }
    }

    private fun restart(vararg packageNames: String) = scopes.refresh(packageNames.toList())

    private fun text(id: Int, vararg args: Any?): String = resources().getString(id, *args)

    private companion object {
        /** 取色盘写偏好的防抖间隔。 */
        const val ColorWriteDebounceMillis = 300L

        /** 等 Xposed 服务绑定的最长时间；正常情况下几百毫秒内就绑定好了。 */
        const val ActivationBindTimeoutMillis = 2500L
    }
}
