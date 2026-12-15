package hook.HyperBackscreen.ui.function

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import hook.HyperBackscreen.R
import hook.HyperBackscreen.bridge.PrefsBridge
import hook.HyperBackscreen.ui.search.SearchTarget
import hook.HyperBackscreen.ui.search.searchAnchor
import hook.HyperBackscreen.ui.components.CardBlock
import hook.HyperBackscreen.ui.components.LocalUiFeedback
import hook.HyperBackscreen.ui.components.SectionTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.utils.PressFeedbackType

internal fun LazyListScope.rearCastSettings() {
    item(key = "cast_usage") {
        val context = LocalContext.current
        val resources = LocalResources.current
        val feedback = LocalUiFeedback.current
        val scope = rememberCoroutineScope()
        var sleepMain by remember { mutableStateOf(PrefsBridge.readRearCastSleepMainForUi(context)) }

        SectionTitle(
            text = stringResource(R.string.rear_cast_title),
            modifier = Modifier.searchAnchor(SearchTarget.REAR_CAST),
        )
        CardBlock(pressFeedbackType = PressFeedbackType.None) {
            BasicComponent(
                title = stringResource(R.string.rear_cast_tile_usage_title),
                summary = stringResource(R.string.rear_cast_tile_usage_summary)
            )
            BasicComponent(
                title = stringResource(R.string.rear_cast_panel_usage_title),
                summary = stringResource(R.string.rear_cast_panel_usage_summary)
            )
            SwitchPreference(
                modifier = Modifier.searchAnchor(SearchTarget.CAST_SLEEP_MAIN),
                checked = sleepMain,
                onCheckedChange = { enabled ->
                    sleepMain = enabled
                    scope.launch {
                        val synced = withContext(Dispatchers.IO) {
                            PrefsBridge.writeRearCastSleepMainFromUi(context, enabled)
                        }
                        if (!synced) feedback?.show(resources.getString(R.string.rear_desktop_density_pending))
                    }
                },
                title = stringResource(R.string.rear_cast_sleep_main_title),
                summary = stringResource(R.string.rear_cast_sleep_main_summary)
            )
        }
    }
}
