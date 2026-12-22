package hook.HyperBackscreen.ui.function

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import hook.HyperBackscreen.ui.search.SearchTarget
import hook.HyperBackscreen.ui.search.searchAnchor
import hook.HyperBackscreen.R
import hook.HyperBackscreen.lyric.LyricSourceMode
import hook.HyperBackscreen.rearmusic.RearMusicCardColor
import hook.HyperBackscreen.ui.components.CardBlock
import hook.HyperBackscreen.ui.components.DetailPageScaffold
import hook.HyperBackscreen.ui.components.RestartScope
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
internal fun RearContentPage(
    removeAppCardLimit: Boolean,
    onRemoveAppCardLimitChange: (Boolean) -> Unit,
    musicWidgetWhitelistPackages: String,
    rearMedia: RearMediaSwitches,
    onRearMediaChange: (RearMediaSwitch, Boolean) -> Unit,
    onRearLyricSourceChange: (LyricSourceMode) -> Unit,
    onMusicCardColorChange: (RearMusicCardColor) -> Unit,
    onWhitelistClick: () -> Unit,
    onLyricDisplayClick: () -> Unit,
    disableRearScreenCover: Boolean,
    onDisableRearScreenCoverChange: (Boolean) -> Unit,
    faceEnrollmentCompat: Boolean,
    native18ProFeatures: Boolean,
    onFaceEnrollmentCompatChange: (Boolean) -> Unit,
    onAddWidget: () -> Unit,
    onBack: () -> Unit,
) {
    DetailPageScaffold(
        title = stringResource(R.string.rear_content_title),
        onBack = onBack,
        // 背屏遮挡在 system_server；应用卡、小部件、音乐卡片在背屏中心；人脸录入兼容在主题壁纸。
        restartScopes = listOf(RestartScope.SYSTEM, RestartScope.BACKSCREEN, RestartScope.THEME_MANAGER),
    ) {
        item(key = "content_options") {
            CardBlock(pressFeedbackType = PressFeedbackType.None) {
                SwitchPreference(
                    modifier = Modifier.searchAnchor(SearchTarget.REMOVE_APP_CARD_LIMIT),
                    checked = removeAppCardLimit,
                    onCheckedChange = onRemoveAppCardLimitChange,
                    title = stringResource(R.string.home_remove_app_card_limit_title)
                )
                SwitchPreference(
                    modifier = Modifier.searchAnchor(SearchTarget.DISABLE_REAR_COVER),
                    checked = disableRearScreenCover,
                    onCheckedChange = onDisableRearScreenCoverChange,
                    title = stringResource(R.string.config_disable_rear_cover_title)
                )
                // 系统已原生支持 18 Pro 背屏功能时，AI 伙伴的人脸检查由系统自己读到录入数，开关置灰。
                SwitchPreference(
                    modifier = Modifier.searchAnchor(SearchTarget.FACE_ENROLLMENT_COMPAT),
                    checked = faceEnrollmentCompat && !native18ProFeatures,
                    onCheckedChange = onFaceEnrollmentCompatChange,
                    title = stringResource(R.string.face_enrollment_compat_title),
                    summary = stringResource(
                        if (native18ProFeatures) R.string.home_enable_18_pro_features_native_summary
                        else R.string.face_enrollment_compat_summary
                    ),
                    enabled = !native18ProFeatures
                )
            }
        }
        rearMusicSettings(
            musicWidgetWhitelistPackages,
            rearMedia,
            onRearMediaChange,
            onRearLyricSourceChange,
            onMusicCardColorChange,
            onWhitelistClick,
            onLyricDisplayClick,
        )
        item(key = "notifications") { RearLiveUpdateSettings() }
        item(key = "widgets") { RearWidgetSettings(onAddWidget) }
    }
}
