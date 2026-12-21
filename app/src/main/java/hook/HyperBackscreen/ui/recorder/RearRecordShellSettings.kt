package hook.HyperBackscreen.ui.recorder

import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import hook.HyperBackscreen.R
import hook.HyperBackscreen.bridge.PrefsBridge
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.ui.components.AppDropdownPreference
import hook.HyperBackscreen.ui.components.CardBlock
import hook.HyperBackscreen.ui.search.SearchTarget
import hook.HyperBackscreen.ui.search.searchAnchor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.utils.PressFeedbackType

private enum class ShellResourceState { Ready, Loading, Failed }

/** 背屏录屏的带壳设置：开关、外壳样式、背壳颜色。选中的外壳包立即在后台准备好，录完直接合成。 */
@Composable
internal fun RearRecordShellSettings() {
    val context = LocalContext.current
    val device = RearShellStore.device
    val colors = remember { RearShellCatalog.colors(device) }
    val deviceColor = remember { RearShellStore.deviceColor() }
    var enabled by remember { mutableStateOf(PrefsBridge.readRearRecordShell(context)) }
    var style by remember { mutableStateOf(RearShellStyle.fromPref(PrefsBridge.readRearRecordShellStyle(context))) }
    var color by remember {
        mutableStateOf(RearShellCatalog.resolveColor(device, PrefsBridge.readRearRecordShellColor(context), deviceColor))
    }
    var resource by remember { mutableStateOf<ShellResourceState?>(null) }
    var attempt by remember { mutableStateOf(0) }

    val resourceId = color?.let { RearShellCatalog.resourceId(device, it) }
    LaunchedEffect(enabled, resourceId, attempt) {
        if (!enabled || resourceId == null) return@LaunchedEffect
        if (RearShellStore.isReady(context, resourceId)) {
            resource = ShellResourceState.Ready
            return@LaunchedEffect
        }
        resource = ShellResourceState.Loading
        resource = withContext(Dispatchers.IO) {
            try {
                RearShellStore.prepare(context, resourceId)
                ShellResourceState.Ready
            } catch (error: Exception) {
                Log.w(Constants.LOG_TAG, "Cannot prepare shell resource $resourceId", error)
                ShellResourceState.Failed
            }
        }
    }

    CardBlock(pressFeedbackType = PressFeedbackType.None) {
        SwitchPreference(
            modifier = Modifier.searchAnchor(SearchTarget.REAR_RECORD_SHELL),
            checked = enabled && colors.isNotEmpty(),
            enabled = colors.isNotEmpty(),
            onCheckedChange = { checked ->
                enabled = checked
                PrefsBridge.writeRearRecordShell(context, checked)
            },
            title = stringResource(R.string.rear_record_shell_title),
            summary = stringResource(
                if (colors.isEmpty()) R.string.rear_record_shell_unsupported else R.string.rear_record_shell_summary
            ),
        )
        if (enabled && colors.isNotEmpty()) {
            val styles = RearShellStyle.entries
            AppDropdownPreference(
                items = styles.map { stringResource(styleLabel(it)) },
                selectedIndex = styles.indexOf(style),
                title = stringResource(R.string.rear_record_shell_style_title),
                onSelectedIndexChange = { index ->
                    val value = styles.getOrNull(index) ?: return@AppDropdownPreference
                    style = value
                    PrefsBridge.writeRearRecordShellStyle(context, value.prefValue)
                },
            )
            val labels = colors.map { code ->
                val name = stringResource(colorLabel(code))
                if (code == deviceColor) stringResource(R.string.rear_record_shell_color_this_phone, name) else name
            }
            AppDropdownPreference(
                modifier = Modifier.padding(bottom = 4.dp),
                items = labels,
                selectedIndex = colors.indexOf(color).coerceAtLeast(0),
                title = stringResource(R.string.rear_record_shell_color_title),
                summary = when (resource) {
                    ShellResourceState.Ready -> stringResource(R.string.rear_record_shell_ready)
                    ShellResourceState.Loading -> stringResource(R.string.rear_record_shell_loading)
                    ShellResourceState.Failed -> stringResource(R.string.rear_record_shell_failed)
                    null -> null
                },
                onSelectedIndexChange = { index ->
                    val value = colors.getOrNull(index) ?: return@AppDropdownPreference
                    color = value
                    // 选同一种颜色也重新准备一次，作为获取失败后的重试入口。
                    attempt++
                    PrefsBridge.writeRearRecordShellColor(context, value)
                },
            )
        }
    }
}

@StringRes
private fun styleLabel(style: RearShellStyle) = when (style) {
    RearShellStyle.FULL -> R.string.rear_record_shell_style_full
    RearShellStyle.HALF -> R.string.rear_record_shell_style_half
}

@StringRes
private fun colorLabel(code: String) = when (code) {
    "BK" -> R.string.rear_record_shell_color_bk
    "WH" -> R.string.rear_record_shell_color_wh
    "PU" -> R.string.rear_record_shell_color_pu
    "LG" -> R.string.rear_record_shell_color_lg
    else -> error("unknown shell color $code")
}
