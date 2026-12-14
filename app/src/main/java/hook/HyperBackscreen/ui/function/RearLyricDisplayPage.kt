package hook.HyperBackscreen.ui.function

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import hook.HyperBackscreen.R
import hook.HyperBackscreen.bridge.PrefsBridge
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.lyric.LyricAlign
import hook.HyperBackscreen.lyric.LyricAppSetting
import hook.HyperBackscreen.lyric.LyricAppSettings
import hook.HyperBackscreen.lyric.LyricEmptyMode
import hook.HyperBackscreen.lyric.LyricSourceMode
import hook.HyperBackscreen.lyric.LyricStyle
import hook.HyperBackscreen.lyric.LyricSubtitleMode
import hook.HyperBackscreen.ui.components.AppDropdownPreference
import hook.HyperBackscreen.ui.components.CardBlock
import hook.HyperBackscreen.ui.components.DetailPageScaffold
import hook.HyperBackscreen.ui.components.LocalUiFeedback
import hook.HyperBackscreen.ui.components.SectionTitle
import hook.HyperBackscreen.ui.search.SearchTarget
import hook.HyperBackscreen.ui.search.searchAnchor
import hook.HyperBackscreen.ui.sendRearLyricStringSync
import hook.HyperBackscreen.ui.theme.HomeUiTokens
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

/** 歌词显示：Farside 音乐卡片的歌词样式，以及按播放器指定的歌词来源和时间偏移。 */
@Composable
internal fun RearLyricDisplayPage(
    /** 按应用设置的 JSON（由上层持有，选择应用页也要读写它）。 */
    lyricApps: String,
    onLyricAppsChange: (String) -> Unit,
    onChooseApps: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feedback = LocalUiFeedback.current
    val savedPending = stringResource(R.string.settings_saved_pending)
    var style by remember { mutableStateOf<LyricStyle?>(null) }
    var globalSource by remember { mutableStateOf(LyricSourceMode.AUTO) }
    LaunchedEffect(Unit) {
        val (savedStyle, savedSource) = withContext(Dispatchers.IO) {
            LyricStyle.decode(PrefsBridge.readRearLyricStyleForUi(context)) to
                LyricSourceMode.fromPref(PrefsBridge.readRearLyricSourceForUi(context))
        }
        style = savedStyle
        globalSource = savedSource
    }
    // 拖动滑杆时只改界面上的值，松手再保存。
    var draftSize by remember { mutableStateOf<Int?>(null) }
    var draftOffsets by remember { mutableStateOf(emptyMap<String, Int>()) }

    fun saveStyle(next: LyricStyle) {
        style = next
        val encoded = LyricStyle.encode(next)
        scope.launch {
            val saved = withContext(Dispatchers.IO) { PrefsBridge.writeRearLyricStyleFromUi(context, encoded) }
            if (saved) sendRearLyricStringSync(context, Constants.KEY_REAR_LYRIC_STYLE, encoded)
            else feedback?.show(savedPending)
        }
    }

    val apps = remember(lyricApps) { LyricAppSettings.decode(lyricApps) }
    fun saveApp(packageName: String, setting: LyricAppSetting) {
        onLyricAppsChange(LyricAppSettings.encode(LyricAppSettings.with(apps, packageName, setting)))
    }

    DetailPageScaffold(title = stringResource(R.string.rear_lyric_display_title), onBack = onBack) {
        val current = style
        if (current != null) item(key = "style") {
            SectionTitle(text = stringResource(R.string.rear_lyric_style_section))
            CardBlock(pressFeedbackType = PressFeedbackType.None) {
                AppDropdownPreference(
                    modifier = Modifier.searchAnchor(SearchTarget.LYRIC_SUBTITLE),
                    items = listOf(
                        stringResource(R.string.rear_lyric_source_auto),
                        stringResource(R.string.rear_lyric_subtitle_translation),
                        stringResource(R.string.rear_lyric_subtitle_phonetic),
                        stringResource(R.string.rear_lyric_subtitle_none),
                    ),
                    selectedIndex = current.subtitle.ordinal,
                    title = stringResource(R.string.rear_lyric_subtitle_title),
                    summary = if (current.subtitle == LyricSubtitleMode.AUTO) {
                        stringResource(R.string.rear_lyric_subtitle_auto_summary)
                    } else null,
                    onSelectedIndexChange = { index ->
                        val mode = LyricSubtitleMode.entries[index]
                        if (mode != current.subtitle) saveStyle(current.copy(subtitle = mode))
                    }
                )
                val size = draftSize ?: current.sizePercent
                SliderPreference(
                    modifier = Modifier.searchAnchor(SearchTarget.LYRIC_SIZE),
                    value = size.toFloat(),
                    onValueChange = { draftSize = LyricStyle.normalizeSize(it.roundToInt()) },
                    title = stringResource(R.string.rear_lyric_size_title),
                    valueText = "$size%",
                    valueRange = LyricStyle.MIN_SIZE.toFloat()..LyricStyle.MAX_SIZE.toFloat(),
                    steps = (LyricStyle.MAX_SIZE - LyricStyle.MIN_SIZE) / LyricStyle.SIZE_STEP - 1,
                    onValueChangeFinished = {
                        val value = draftSize
                        draftSize = null
                        if (value != null && value != current.sizePercent) saveStyle(current.copy(sizePercent = value))
                    }
                )
                AppDropdownPreference(
                    modifier = Modifier.searchAnchor(SearchTarget.LYRIC_ALIGN),
                    items = listOf(
                        stringResource(R.string.rear_lyric_align_start),
                        stringResource(R.string.rear_lyric_align_center),
                    ),
                    selectedIndex = current.align.ordinal,
                    title = stringResource(R.string.rear_lyric_align_title),
                    onSelectedIndexChange = { index ->
                        val align = LyricAlign.entries[index]
                        if (align != current.align) saveStyle(current.copy(align = align))
                    }
                )
                AppDropdownPreference(
                    modifier = Modifier.searchAnchor(SearchTarget.LYRIC_EMPTY),
                    items = listOf(
                        stringResource(R.string.rear_lyric_empty_cover),
                        stringResource(R.string.rear_lyric_empty_hint),
                    ),
                    selectedIndex = current.empty.ordinal,
                    title = stringResource(R.string.rear_lyric_empty_title),
                    summary = stringResource(
                        when (current.empty) {
                            LyricEmptyMode.COVER -> R.string.rear_lyric_empty_cover_summary
                            LyricEmptyMode.HINT -> R.string.rear_lyric_empty_hint_summary
                        }
                    ),
                    onSelectedIndexChange = { index ->
                        val mode = LyricEmptyMode.entries[index]
                        if (mode != current.empty) saveStyle(current.copy(empty = mode))
                    }
                )
            }
        }
        item(key = "apps_header") {
            SectionTitle(text = stringResource(R.string.rear_lyric_apps_section))
            CardBlock(pressFeedbackType = PressFeedbackType.None) {
                ArrowPreference(
                    modifier = Modifier.searchAnchor(SearchTarget.LYRIC_APPS),
                    title = stringResource(R.string.rear_lyric_apps_choose),
                    summary = if (apps.isEmpty()) {
                        stringResource(R.string.rear_lyric_apps_summary_none)
                    } else {
                        pluralStringResource(R.plurals.rear_lyric_apps_summary_count, apps.size, apps.size)
                    },
                    onClick = onChooseApps
                )
            }
        }
        items(apps.entries.toList(), key = { "app_" + it.key }) { (packageName, setting) ->
            CardBlock(modifier = Modifier.animateItem(), pressFeedbackType = PressFeedbackType.None) {
                BasicComponent(
                    title = rememberAppLabel(context, packageName),
                    summary = packageName,
                    startAction = { PackageIcon(packageName) }
                )
                AppDropdownPreference(
                    items = listOf(
                        stringResource(R.string.rear_lyric_source_auto),
                        stringResource(R.string.rear_lyric_status_label),
                        stringResource(R.string.rear_lyric_lyricon_label),
                    ),
                    selectedIndex = setting.source.ordinal,
                    title = stringResource(R.string.rear_lyric_source_title),
                    summary = stringResource(
                        if (globalSource == LyricSourceMode.AUTO) R.string.rear_lyric_app_source_summary
                        else R.string.rear_lyric_app_source_inactive_summary
                    ),
                    enabled = globalSource == LyricSourceMode.AUTO,
                    onSelectedIndexChange = { index ->
                        val source = LyricSourceMode.entries[index]
                        if (source != setting.source) saveApp(packageName, setting.copy(source = source))
                    }
                )
                val offset = draftOffsets[packageName] ?: setting.offsetMs
                SliderPreference(
                    value = offset.toFloat(),
                    onValueChange = {
                        draftOffsets = draftOffsets + (packageName to LyricAppSetting.normalizeOffset(it.roundToInt()))
                    },
                    title = stringResource(R.string.rear_lyric_offset_title),
                    summary = stringResource(R.string.rear_lyric_offset_summary),
                    valueText = formatOffset(offset),
                    valueRange = -LyricAppSetting.MAX_OFFSET_MS.toFloat()..LyricAppSetting.MAX_OFFSET_MS.toFloat(),
                    onValueChangeFinished = {
                        val value = draftOffsets[packageName]
                        draftOffsets = draftOffsets - packageName
                        if (value != null && value != setting.offsetMs) saveApp(packageName, setting.copy(offsetMs = value))
                    }
                )
            }
        }
    }
}

/**
 * 按应用设置的界面状态：歌词显示页和选择应用页共用。进入歌词显示页时从偏好读一次，
 * 改动立即显示，同步提交成功后把新值发给背屏中心。
 */
internal class LyricAppsState(
    private val context: Context,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val onSaveFailed: () -> Unit,
) {
    var value by mutableStateOf<String?>(null)
        private set

    suspend fun load() {
        value = withContext(Dispatchers.IO) { PrefsBridge.readRearLyricAppsForUi(context) }
    }

    fun update(next: String) {
        value = next
        scope.launch {
            val saved = withContext(Dispatchers.IO) { PrefsBridge.writeRearLyricAppsFromUi(context, next) }
            if (saved) sendRearLyricStringSync(context, Constants.KEY_REAR_LYRIC_APPS, next)
            else onSaveFailed()
        }
    }

    /** 选择应用页的勾选结果（包名列表编码）写回按应用设置。 */
    fun updatePackages(encodedPackages: String) {
        val current = LyricAppSettings.decode(value)
        val packages = hook.HyperBackscreen.common.PackageListCodec.parse(encodedPackages)
        update(LyricAppSettings.encode(LyricAppSettings.withPackages(current, packages)))
    }

    /** 当前已添加的包名，按选择应用页的格式编码。 */
    fun encodedPackages(): String =
        hook.HyperBackscreen.common.PackageListCodec.encode(LinkedHashSet(LyricAppSettings.decode(value).keys))
}

@Composable
internal fun rememberLyricAppsState(): LyricAppsState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feedback = LocalUiFeedback.current
    val savedPending = stringResource(R.string.settings_saved_pending)
    return remember(context, scope) { LyricAppsState(context, scope) { feedback?.show(savedPending) } }
}

/** 偏移显示成带符号的秒数：+0.35 s、-1.2 s。 */
private fun formatOffset(ms: Int): String {
    if (ms == 0) return "0 s"
    val sign = if (ms > 0) "+" else "-"
    val seconds = String.format(Locale.ROOT, "%.2f", abs(ms) / 1000f).trimEnd('0').trimEnd('.')
    return "$sign$seconds s"
}

@Composable
private fun rememberAppLabel(context: Context, packageName: String): String {
    val label by produceState(packageName, packageName) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val pm = context.packageManager
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
                    .loadLabel(pm).toString().ifBlank { packageName }
            }.getOrDefault(packageName)
        }
    }
    return label
}

@Composable
private fun PackageIcon(packageName: String) {
    val context = LocalContext.current
    val icon by produceState<Drawable?>(null, packageName) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
        }
    }
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(HomeUiTokens.CornerSmall)),
        contentAlignment = Alignment.Center
    ) {
        val drawable = icon
        if (drawable != null) {
            AndroidView(
                factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
                update = { it.setImageDrawable(drawable) },
                modifier = Modifier.size(40.dp)
            )
        } else {
            Text(
                text = packageName.substringAfterLast('.').take(1).uppercase(),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
    }
}
