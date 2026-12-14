package hook.HyperBackscreen.ui.function

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import hook.HyperBackscreen.R
import hook.HyperBackscreen.batteryring.BatteryRingGeometry
import hook.HyperBackscreen.bridge.PrefsBridge
import hook.HyperBackscreen.bridge.RearWallpaperList
import hook.HyperBackscreen.common.RearScreenSchedule
import hook.HyperBackscreen.common.SceneActions
import hook.HyperBackscreen.common.SceneConditions
import hook.HyperBackscreen.common.SceneRule
import hook.HyperBackscreen.common.SceneRules
import hook.HyperBackscreen.common.SceneTimeWindow
import hook.HyperBackscreen.model.RearScreenOffTimeout
import hook.HyperBackscreen.ui.components.AnimatedPreferenceVisibility
import hook.HyperBackscreen.ui.components.AppDialog
import hook.HyperBackscreen.ui.components.AppDropdownPreference
import hook.HyperBackscreen.ui.components.CardBlock
import hook.HyperBackscreen.ui.components.DetailPageScaffold
import hook.HyperBackscreen.ui.components.DialogButtonRow
import hook.HyperBackscreen.ui.components.LocalUiFeedback
import hook.HyperBackscreen.ui.components.SectionTitle
import hook.HyperBackscreen.ui.sendSceneRulesSync
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialogButtonDefaults
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

/** 场景规则：列表页与编辑页共用，由上层持有，进入场景页时从偏好读一次。 */
internal class SceneRulesState(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onSaveFailed: () -> Unit,
) {
    var rules by mutableStateOf<List<SceneRule>?>(null)
        private set
    private val writeLock = Mutex()

    suspend fun load() {
        rules = withContext(Dispatchers.IO) { SceneRules.decode(PrefsBridge.readSceneRulesForUi(context)) }
    }

    fun rule(id: String?): SceneRule? = rules?.firstOrNull { it.id == id }

    /** 新建一个空场景放在列表最后，返回它的 id；到上限时返回 null。 */
    fun add(): String? {
        val current = rules ?: return null
        if (current.size >= SceneRules.MAX_RULES) return null
        val rule = SceneRule(id = UUID.randomUUID().toString())
        save(current + rule)
        return rule.id
    }

    fun replace(rule: SceneRule) {
        val current = rules ?: return
        save(current.map { if (it.id == rule.id) rule else it })
    }

    fun remove(id: String) {
        val current = rules ?: return
        save(current.filterNot { it.id == id })
    }

    /** 上移（[delta] = -1）或下移（+1）一位；列表顺序就是优先级。 */
    fun move(id: String, delta: Int) {
        val current = rules ?: return
        val index = current.indexOfFirst { it.id == id }
        val target = index + delta
        if (index < 0 || target !in current.indices) return
        save(current.toMutableList().apply { add(target, removeAt(index)) })
    }

    private fun save(next: List<SceneRule>) {
        rules = next
        scope.launch {
            // 连续修改时按顺序写，每次写的是当时最新的列表。
            writeLock.withLock {
                val latest = SceneRules.encode(rules ?: return@withLock)
                val saved = withContext(Dispatchers.IO) { PrefsBridge.writeSceneRulesFromUi(context, latest) }
                if (saved) sendSceneRulesSync(context, latest) else onSaveFailed()
            }
        }
    }
}

@Composable
internal fun rememberSceneRulesState(): SceneRulesState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feedback = LocalUiFeedback.current
    val savedPending = stringResource(R.string.settings_saved_pending)
    return remember(context, scope) { SceneRulesState(context, scope) { feedback?.show(savedPending) } }
}

/** 按场景自动切换：场景列表，列表顺序就是优先级。 */
@Composable
internal fun RearScenePage(
    state: SceneRulesState,
    onEdit: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val feedback = LocalUiFeedback.current
    val limitText = stringResource(R.string.scene_limit, SceneRules.MAX_RULES)
    val wallpapers = remember { RearWallpaperList.read(context) }
    DetailPageScaffold(title = stringResource(R.string.scene_title), onBack = onBack) {
        val rules = state.rules ?: return@DetailPageScaffold
        item(key = "intro") {
            Text(
                text = stringResource(R.string.scene_intro),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
            )
        }
        if (rules.isNotEmpty()) item(key = "rules") {
            SectionTitle(text = stringResource(R.string.scene_list_section))
            CardBlock(pressFeedbackType = PressFeedbackType.None) {
                rules.forEach { rule ->
                    ArrowPreference(
                        title = sceneTitle(rule),
                        summary = sceneSummary(rule, wallpapers.ids),
                        onClick = { onEdit(rule.id) },
                    )
                }
            }
        }
        item(key = "add") {
            CardBlock(pressFeedbackType = PressFeedbackType.None) {
                ArrowPreference(
                    title = stringResource(R.string.scene_add),
                    onClick = {
                        val id = state.add()
                        if (id == null) feedback?.show(limitText) else onEdit(id)
                    },
                )
            }
        }
    }
}

/** 编辑一个场景：启用、条件、动作、排序与删除。 */
@Composable
internal fun RearSceneEditPage(
    state: SceneRulesState,
    ruleId: String?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val wallpapers = remember { RearWallpaperList.read(context) }
    var editingTime by remember { mutableStateOf<Boolean?>(null) }
    var showTimeDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val rule = state.rule(ruleId)

    DetailPageScaffold(title = stringResource(R.string.scene_edit_title), onBack = onBack) {
        if (rule == null) return@DetailPageScaffold
        val conditions = rule.conditions
        val actions = rule.actions
        fun updateConditions(next: SceneConditions) = state.replace(rule.copy(conditions = next))
        fun updateActions(next: SceneActions) = state.replace(rule.copy(actions = next))

        item(key = "enabled") {
            CardBlock(pressFeedbackType = PressFeedbackType.None) {
                SwitchPreference(
                    checked = rule.enabled,
                    onCheckedChange = { state.replace(rule.copy(enabled = it)) },
                    title = stringResource(R.string.scene_enabled),
                    summary = if (conditions.isEmpty || actions.isEmpty) {
                        stringResource(R.string.scene_incomplete)
                    } else null,
                )
            }
        }
        item(key = "conditions") {
            SectionTitle(text = stringResource(R.string.scene_conditions))
            CardBlock(pressFeedbackType = PressFeedbackType.None) {
                SwitchPreference(
                    checked = conditions.time != null,
                    onCheckedChange = { on ->
                        updateConditions(conditions.copy(time = if (on) SceneTimeWindow() else null))
                    },
                    title = stringResource(R.string.scene_condition_time),
                    summary = conditions.time?.let(::formatWindow),
                )
                AnimatedPreferenceVisibility(visible = conditions.time != null) {
                    val window = conditions.time ?: SceneTimeWindow()
                    ArrowPreference(
                        title = stringResource(R.string.scene_condition_time_start),
                        summary = RearScreenSchedule.format(window.startMinute),
                        onClick = { editingTime = true; showTimeDialog = true },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.scene_condition_time_end),
                        summary = RearScreenSchedule.format(window.endMinute),
                        onClick = { editingTime = false; showTimeDialog = true },
                    )
                }
                SwitchPreference(
                    checked = conditions.charging,
                    onCheckedChange = { updateConditions(conditions.copy(charging = it)) },
                    title = stringResource(R.string.scene_condition_charging),
                )
                SwitchPreference(
                    checked = conditions.audioDevice,
                    onCheckedChange = { updateConditions(conditions.copy(audioDevice = it)) },
                    title = stringResource(R.string.scene_condition_audio),
                )
                SwitchPreference(
                    checked = conditions.musicPlaying,
                    onCheckedChange = { updateConditions(conditions.copy(musicPlaying = it)) },
                    title = stringResource(R.string.scene_condition_music),
                )
            }
        }
        item(key = "actions") {
            SectionTitle(text = stringResource(R.string.scene_actions))
            CardBlock(pressFeedbackType = PressFeedbackType.None) {
                WallpaperAction(actions, wallpapers) { updateActions(actions.copy(wallpaperId = it)) }
                val timeouts = SceneRules.SCREEN_OFF_TIMEOUT_OPTIONS
                AppDropdownPreference(
                    items = listOf(stringResource(R.string.scene_action_keep)) + timeouts.map { timeoutLabel(it) },
                    selectedIndex = actions.screenOffTimeoutMs?.let { timeouts.indexOf(it) + 1 } ?: 0,
                    title = stringResource(R.string.rear_screen_off_timeout_title),
                    onSelectedIndexChange = { index ->
                        updateActions(actions.copy(screenOffTimeoutMs = timeouts.getOrNull(index - 1)))
                    },
                )
                if (BatteryRingGeometry.isCalibratedDevice(Build.DEVICE) || actions.batteryRing != null) {
                    ToggleAction(stringResource(R.string.scene_action_battery_ring), actions.batteryRing) {
                        updateActions(actions.copy(batteryRing = it))
                    }
                }
                ToggleAction(stringResource(R.string.rear_music_card_title), actions.musicCard) {
                    updateActions(actions.copy(musicCard = it))
                }
            }
        }
        item(key = "manage") {
            val rules = state.rules.orEmpty()
            val index = rules.indexOfFirst { it.id == rule.id }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = { state.move(rule.id, -1) },
                    enabled = index > 0,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.scene_move_up)) }
                Button(
                    onClick = { state.move(rule.id, 1) },
                    enabled = index in 0 until rules.lastIndex,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.scene_move_down)) }
            }
            Button(
                onClick = { showDeleteConfirm = true },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                colors = ButtonDefaults.buttonColors(
                    color = MiuixTheme.colorScheme.error,
                    contentColor = MiuixTheme.colorScheme.onError,
                ),
            ) { Text(stringResource(R.string.scene_delete), color = MiuixTheme.colorScheme.onError) }
        }
    }

    val editingStart = editingTime
    val window = rule?.conditions?.time
    AppDialog(
        show = showTimeDialog && editingStart != null && window != null,
        title = stringResource(
            if (editingStart == false) R.string.scene_condition_time_end else R.string.scene_condition_time_start
        ),
        summary = stringResource(R.string.scene_condition_time_dialog_summary),
        onDismissRequest = { showTimeDialog = false },
        onDismissFinished = { if (!showTimeDialog) editingTime = null },
    ) {
        if (rule != null && window != null && editingStart != null) {
            RearScreenScheduleTimeDialog(
                initialMinutes = if (editingStart) window.startMinute else window.endMinute,
                onApply = { minutes ->
                    val next = if (editingStart) window.copy(startMinute = minutes) else window.copy(endMinute = minutes)
                    state.replace(rule.copy(conditions = rule.conditions.copy(time = next)))
                    showTimeDialog = false
                },
                onCancel = { showTimeDialog = false },
            )
        }
    }
    AppDialog(
        show = showDeleteConfirm,
        title = stringResource(R.string.scene_delete_confirm),
        onDismissRequest = { showDeleteConfirm = false },
    ) {
        DialogButtonRow(
            secondaryText = stringResource(R.string.common_cancel),
            onSecondary = { showDeleteConfirm = false },
            primaryText = stringResource(R.string.scene_delete),
            primaryColors = GlassDialogButtonDefaults.buttonColors(GlassDialogButtonRole.Destructive),
            onPrimary = {
                showDeleteConfirm = false
                if (rule != null) {
                    state.remove(rule.id)
                    onBack()
                }
            },
        )
    }
}

/** 背屏壁纸：按背屏中心报告的壁纸列表选第几张。 */
@Composable
private fun WallpaperAction(
    actions: SceneActions,
    wallpapers: RearWallpaperList.Snapshot,
    onChange: (Int?) -> Unit,
) {
    val ids = wallpapers.ids
    val selected = actions.wallpaperId
    val missing = selected != null && selected !in ids
    val items = buildList {
        add(stringResource(R.string.scene_action_keep))
        ids.indices.forEach { add(stringResource(R.string.scene_action_wallpaper_item, it + 1)) }
        if (missing) add(stringResource(R.string.scene_action_wallpaper_missing))
    }
    val currentIndex = wallpapers.current?.let { ids.indexOf(it) }?.takeIf { it >= 0 }
    AppDropdownPreference(
        items = items,
        selectedIndex = when {
            selected == null -> 0
            missing -> items.lastIndex
            else -> ids.indexOf(selected) + 1
        },
        title = stringResource(R.string.scene_action_wallpaper),
        summary = when {
            ids.isEmpty() -> stringResource(R.string.scene_action_wallpaper_unknown)
            currentIndex != null -> stringResource(R.string.scene_action_wallpaper_current, currentIndex + 1)
            else -> stringResource(R.string.scene_action_wallpaper_order)
        },
        enabled = ids.isNotEmpty() || selected != null,
        onSelectedIndexChange = { index ->
            when {
                index == 0 -> onChange(null)
                index - 1 in ids.indices -> onChange(ids[index - 1])
                else -> Unit
            }
        },
    )
}

/** 开关类动作：不改变、打开、关闭。 */
@Composable
private fun ToggleAction(title: String, value: Boolean?, onChange: (Boolean?) -> Unit) {
    AppDropdownPreference(
        items = listOf(
            stringResource(R.string.scene_action_keep),
            stringResource(R.string.scene_action_on),
            stringResource(R.string.scene_action_off),
        ),
        selectedIndex = when (value) {
            null -> 0
            true -> 1
            false -> 2
        },
        title = title,
        onSelectedIndexChange = { index -> onChange(if (index == 0) null else index == 1) },
    )
}

private fun formatWindow(window: SceneTimeWindow): String =
    RearScreenSchedule.format(window.startMinute) + "–" + RearScreenSchedule.format(window.endMinute)

@Composable
private fun timeoutLabel(millis: Long): String =
    stringResource(RearScreenOffTimeout.entries.first { it.timeoutMillis.toLong() == millis }.labelRes)

/** 列表里的标题：条件连在一起，例如「22:00–07:00 · 充电中」。 */
@Composable
private fun sceneTitle(rule: SceneRule): String {
    val c = rule.conditions
    val parts = buildList {
        c.time?.let { add(formatWindow(it)) }
        if (c.charging) add(stringResource(R.string.scene_condition_charging))
        if (c.audioDevice) add(stringResource(R.string.scene_condition_audio))
        if (c.musicPlaying) add(stringResource(R.string.scene_condition_music))
    }
    return parts.joinToString(" · ").ifEmpty { stringResource(R.string.scene_untitled) }
}

/** 列表里的摘要：动作连在一起；停用时注明。 */
@Composable
private fun sceneSummary(rule: SceneRule, wallpaperIds: List<Int>): String {
    val a = rule.actions
    val parts = buildList {
        a.wallpaperId?.let { id ->
            val index = wallpaperIds.indexOf(id)
            add(
                if (index >= 0) stringResource(R.string.scene_summary_wallpaper, index + 1)
                else stringResource(R.string.scene_summary_wallpaper_missing)
            )
        }
        a.screenOffTimeoutMs?.let { add(stringResource(R.string.scene_summary_timeout, timeoutLabel(it))) }
        a.batteryRing?.let {
            add(stringResource(if (it) R.string.scene_summary_ring_on else R.string.scene_summary_ring_off))
        }
        a.musicCard?.let {
            add(stringResource(if (it) R.string.scene_summary_card_on else R.string.scene_summary_card_off))
        }
    }
    val text = parts.joinToString(stringResource(R.string.scene_summary_separator))
        .ifEmpty { stringResource(R.string.scene_no_actions) }
    return if (rule.enabled) text else stringResource(R.string.scene_disabled) + " · " + text
}
