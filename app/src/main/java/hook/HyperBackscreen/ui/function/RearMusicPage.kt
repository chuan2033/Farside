package hook.HyperBackscreen.ui.function

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import hook.HyperBackscreen.ui.search.SearchTarget
import hook.HyperBackscreen.ui.search.searchAnchor
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import hook.HyperBackscreen.R
import hook.HyperBackscreen.common.PackageListCodec
import hook.HyperBackscreen.lyric.LyricSourceKind
import hook.HyperBackscreen.lyric.LyricSourceMode
import hook.HyperBackscreen.lyric.LyriconAvailability
import hook.HyperBackscreen.lyric.SuperLyricAvailability
import hook.HyperBackscreen.rearmusic.RearMusicCardColor
import hook.HyperBackscreen.ui.components.AnimatedPreferenceVisibility
import hook.HyperBackscreen.ui.components.AppDropdownPreference
import hook.HyperBackscreen.ui.components.CardBlock
import hook.HyperBackscreen.ui.components.SectionTitle
import androidx.compose.foundation.lazy.LazyListScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.utils.PressFeedbackType

internal fun LazyListScope.rearMusicSettings(
    musicWidgetWhitelistPackages: String,
    rearMedia: RearMediaSwitches,
    onRearMediaChange: (RearMediaSwitch, Boolean) -> Unit,
    onRearLyricSourceChange: (LyricSourceMode) -> Unit,
    onMusicCardColorChange: (RearMusicCardColor) -> Unit,
    onWhitelistClick: () -> Unit,
    onLyricDisplayClick: () -> Unit,
) {
    item(key = "card") {
        SectionTitle(text = stringResource(R.string.rear_music_section_card))
        CardBlock(pressFeedbackType = PressFeedbackType.None) {
            SwitchPreference(
                modifier = Modifier.searchAnchor(SearchTarget.MUSIC_CARD),
                checked = rearMedia.rearMusicCard,
                onCheckedChange = { onRearMediaChange(RearMediaSwitch.REAR_MUSIC_CARD, it) },
                title = stringResource(R.string.rear_music_card_title),
                summary = stringResource(R.string.rear_music_card_summary)
            )
            AnimatedPreferenceVisibility(visible = rearMedia.rearMusicCard) {
                Column {
                    AppDropdownPreference(
                        modifier = Modifier.searchAnchor(SearchTarget.MUSIC_CARD_COLOR),
                        items = listOf(
                            stringResource(R.string.rear_music_card_color_cover),
                            stringResource(R.string.rear_music_card_color_mipalette),
                        ),
                        selectedIndex = rearMedia.musicCardColor.ordinal,
                        title = stringResource(R.string.rear_music_card_color_title),
                        summary = stringResource(
                            when (rearMedia.musicCardColor) {
                                RearMusicCardColor.COVER -> R.string.rear_music_card_color_cover_summary
                                RearMusicCardColor.MIPALETTE -> R.string.rear_music_card_color_mipalette_summary
                            }
                        ),
                        onSelectedIndexChange = { index ->
                            val color = RearMusicCardColor.entries[index]
                            if (color != rearMedia.musicCardColor) onMusicCardColorChange(color)
                        }
                    )
                    SwitchPreference(
                        modifier = Modifier.searchAnchor(SearchTarget.MUSIC_CARD_PROGRESS),
                        checked = rearMedia.musicCardProgress,
                        onCheckedChange = { onRearMediaChange(RearMediaSwitch.MUSIC_CARD_PROGRESS, it) },
                        title = stringResource(R.string.rear_music_card_progress_title),
                        summary = stringResource(R.string.rear_music_card_progress_summary)
                    )
                }
            }
            ArrowPreference(
                modifier = Modifier.searchAnchor(SearchTarget.MUSIC_WHITELIST),
                title = stringResource(R.string.music_widget_whitelist_title),
                summary = musicWhitelistSummary(musicWidgetWhitelistPackages),
                onClick = onWhitelistClick
            )
        }
    }
    item(key = "lyric") {
        SectionTitle(text = stringResource(R.string.rear_music_section_lyric))
        CardBlock(pressFeedbackType = PressFeedbackType.None) {
            SwitchPreference(
                modifier = Modifier.searchAnchor(SearchTarget.REAR_LYRIC),
                checked = rearMedia.rearLyric,
                onCheckedChange = { onRearMediaChange(RearMediaSwitch.REAR_LYRIC, it) },
                title = stringResource(R.string.rear_lyric_title),
                summary = stringResource(R.string.rear_lyric_summary)
            )
            AnimatedPreferenceVisibility(visible = rearMedia.rearLyric) {
                Column {
                    AppDropdownPreference(
                        modifier = Modifier.searchAnchor(SearchTarget.LYRIC_SOURCE),
                        items = listOf(
                            stringResource(R.string.rear_lyric_source_auto),
                            stringResource(R.string.rear_lyric_status_label),
                            stringResource(R.string.rear_lyric_lyricon_label),
                        ),
                        selectedIndex = rearMedia.rearLyricSource.ordinal,
                        title = stringResource(R.string.rear_lyric_source_title),
                        summary = stringResource(
                            when (rearMedia.rearLyricSource) {
                                LyricSourceMode.AUTO -> R.string.rear_lyric_source_auto_summary
                                LyricSourceMode.SUPER_LYRIC, LyricSourceMode.LYRICON ->
                                    R.string.rear_lyric_source_single_summary
                            }
                        ),
                        onSelectedIndexChange = { index ->
                            val mode = LyricSourceMode.entries[index]
                            if (mode != rearMedia.rearLyricSource) onRearLyricSourceChange(mode)
                        }
                    )
                    LyricSourceStatusRows(active = rearMedia.rearLyric, mode = rearMedia.rearLyricSource)
                    ArrowPreference(
                        title = stringResource(R.string.rear_lyric_display_title),
                        summary = stringResource(R.string.rear_lyric_display_summary),
                        onClick = onLyricDisplayClick
                    )
                    SwitchPreference(
                        modifier = Modifier.searchAnchor(SearchTarget.LYRIC_IN_AOD),
                        checked = rearMedia.rearLyricInAod,
                        onCheckedChange = { onRearMediaChange(RearMediaSwitch.REAR_LYRIC_IN_AOD, it) },
                        title = stringResource(R.string.rear_lyric_in_aod_title),
                        summary = stringResource(R.string.rear_lyric_in_aod_summary)
                    )
                }
            }
        }
    }
}

@Composable
private fun musicWhitelistSummary(packages: String): String {
    val count = PackageListCodec.parse(packages).size
    return if (count == 0) {
        stringResource(R.string.music_widget_whitelist_summary_none)
    } else {
        pluralStringResource(R.plurals.music_widget_whitelist_summary_count, count, count)
    }
}

/**
 * 歌词开关下选中的歌词来源的状态。模块 App 能连上的，背屏中心也一定能连上（SuperLyric 的 Binder 在每个进程里，
 * 词幕中心服务不限制订阅方）。选中的来源都不可用时在下面补一行怎么配置，有一个能用时不占地方。
 */
@Composable
private fun ColumnScope.LyricSourceStatusRows(active: Boolean, mode: LyricSourceMode) {
    val context = LocalContext.current
    var superLyric by remember { mutableStateOf<SuperLyricAvailability?>(null) }
    var lyricon by remember { mutableStateOf<LyriconAvailability?>(null) }
    // 每次打开开关重新检测一次（用户可能刚去 LSPosed 勾完作用域回来）；检测有 Binder 调用、词幕要等连接，放 IO 线程。
    LaunchedEffect(active) {
        if (active) {
            superLyric = null
            superLyric = withContext(Dispatchers.IO) {
                runCatching { SuperLyricAvailability.detect(context.applicationContext) }.getOrNull()
                    ?: SuperLyricAvailability.SERVICE_UNAVAILABLE
            }
        }
    }
    LaunchedEffect(active) {
        if (active) {
            lyricon = null
            lyricon = withContext(Dispatchers.IO) {
                runCatching { LyriconAvailability.detect(context.applicationContext) }.getOrNull()
                    ?: LyriconAvailability.SERVICE_UNAVAILABLE
            }
        }
    }
    val useSuperLyric = mode.allows(LyricSourceKind.SUPER_LYRIC)
    val useLyricon = mode.allows(LyricSourceKind.LYRICON)
    AnimatedPreferenceVisibility(visible = useSuperLyric) {
        LyricSourceStatusRow(
            title = stringResource(R.string.rear_lyric_status_label),
            status = when (superLyric) {
                null -> R.string.rear_lyric_status_checking
                SuperLyricAvailability.V4 -> R.string.rear_lyric_status_v4
                SuperLyricAvailability.LEGACY -> R.string.rear_lyric_status_legacy
                SuperLyricAvailability.SERVICE_UNAVAILABLE -> R.string.rear_lyric_status_unavailable
                SuperLyricAvailability.NOT_INSTALLED -> R.string.rear_lyric_status_not_installed
            },
        )
    }
    AnimatedPreferenceVisibility(visible = useLyricon) {
        LyricSourceStatusRow(
            title = stringResource(R.string.rear_lyric_lyricon_label),
            status = when (lyricon) {
                null -> R.string.rear_lyric_status_checking
                LyriconAvailability.CONNECTED -> R.string.rear_lyric_status_connected
                LyriconAvailability.SERVICE_UNAVAILABLE -> R.string.rear_lyric_status_unavailable
                LyriconAvailability.NOT_INSTALLED -> R.string.rear_lyric_status_not_installed
            },
        )
    }
    val superLyricMissing = superLyric == SuperLyricAvailability.SERVICE_UNAVAILABLE ||
        superLyric == SuperLyricAvailability.NOT_INSTALLED
    val lyriconMissing = lyricon == LyriconAvailability.SERVICE_UNAVAILABLE ||
        lyricon == LyriconAvailability.NOT_INSTALLED
    val allMissing = (!useSuperLyric || superLyricMissing) && (!useLyricon || lyriconMissing)
    AnimatedPreferenceVisibility(visible = allMissing) {
        BasicComponent(
            summary = stringResource(
                when (mode) {
                    LyricSourceMode.AUTO -> R.string.rear_lyric_setup_hint
                    LyricSourceMode.SUPER_LYRIC -> R.string.rear_lyric_setup_hint_superlyric
                    LyricSourceMode.LYRICON -> R.string.rear_lyric_setup_hint_lyricon
                }
            )
        )
    }
}

@Composable
private fun LyricSourceStatusRow(title: String, status: Int) {
    BasicComponent(
        title = title,
        endActions = {
            // 与 miuix 偏好行尾部数值同一种样式（SliderPreference 的 valueText）。
            Text(
                text = stringResource(status),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions
            )
        }
    )
}
