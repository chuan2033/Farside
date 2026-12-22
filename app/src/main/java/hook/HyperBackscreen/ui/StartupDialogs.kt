package hook.HyperBackscreen.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import hook.HyperBackscreen.R
import hook.HyperBackscreen.ui.aegis.AegisNotice
import hook.HyperBackscreen.ui.aegis.NoticeCenter
import hook.HyperBackscreen.ui.aegis.NoticeLaunchDialog
import hook.HyperBackscreen.ui.components.AppDialog
import hook.HyperBackscreen.ui.components.DialogButtonRow
import hook.HyperBackscreen.ui.updater.UpdateCheckResult
import hook.HyperBackscreen.ui.updater.UpdateChecker
import hook.HyperBackscreen.ui.updater.UpdateDialog
import hook.HyperBackscreen.ui.updater.UpdateInfo
import hook.HyperBackscreen.ui.util.RearDisplayCompatibility
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 启动时的三个弹窗：背屏被隐藏的提醒、更新、公告。更新与公告一次只出一个。 */
@Composable
internal fun StartupDialogs(checkUpdates: Boolean) {
    val context = LocalContext.current
    // Activity 重建（切语言 / 深色模式）后不再重复弹：「本次会话已提示过」存进 saveable 状态。
    var showRearDisplayWarning by rememberSaveable { mutableStateOf(false) }
    var rearDisplayWarningChecked by rememberSaveable { mutableStateOf(false) }
    var startupUpdateChecked by rememberSaveable { mutableStateOf(false) }
    var pendingUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    // 启动时的更新检查已有结果：公告弹窗要等它。
    var startupUpdateSettled by remember { mutableStateOf(false) }
    var launchNotices by remember { mutableStateOf<List<AegisNotice>>(emptyList()) }
    var mutedNoticeIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

    LaunchedEffect(Unit) {
        if (rearDisplayWarningChecked) return@LaunchedEffect
        val hidden = withContext(Dispatchers.IO) {
            RearDisplayCompatibility.isBuiltinPresentationDisabled()
        }
        if (hidden) showRearDisplayWarning = true
        rearDisplayWarningChecked = true
    }

    // 启动时自动检查更新（开关已关则跳过；检查本身有 10 分钟节流）。每个会话只提示一次，
    // 否则关掉弹窗后一重建 Activity，节流期内返回的缓存结果又会把弹窗弹出来。
    LaunchedEffect(Unit) {
        // 上次从更新弹窗下载的版本现在已装上：补报一次「已安装」，发布中心的更新漏斗才完整。
        UpdateChecker.reportInstalledIfUpdated(context)
        if (checkUpdates && !startupUpdateChecked) {
            val result = UpdateChecker.check(context)
            if (result is UpdateCheckResult.Available) pendingUpdate = result.info
            // 失败不算「已检查」：下次重建时还可以再试一次。
            if (result != UpdateCheckResult.Failed) startupUpdateChecked = true
        }
        startupUpdateSettled = true
    }

    // 启动公告：一个进程只拉一次（NoticeCenter 内部保证），Activity 重建后拿回同一份未处理的公告。
    LaunchedEffect(Unit) {
        val notices = NoticeCenter.launchNotices(context)
        mutedNoticeIds = NoticeCenter.mutedIds(context)
        launchNotices = notices
    }

    UpdateDialog(
        update = pendingUpdate,
        onDismiss = { pendingUpdate = null }
    )

    NoticeLaunchDialog(
        notices = launchNotices,
        allowed = startupUpdateSettled && pendingUpdate == null && !showRearDisplayWarning,
        mutedIds = mutedNoticeIds,
        onSetMuted = { id, muted ->
            NoticeCenter.setMuted(context, id, muted)
            mutedNoticeIds = NoticeCenter.mutedIds(context)
        },
        onDismiss = { markRead ->
            NoticeCenter.consume(context, launchNotices, markRead)
            launchNotices = emptyList()
        }
    )

    AppDialog(
        show = showRearDisplayWarning,
        title = stringResource(R.string.compat_rear_display_hidden_title),
        onDismissRequest = { showRearDisplayWarning = false }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = stringResource(R.string.compat_rear_display_hidden_message),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.body2
            )
            DialogButtonRow(
                primaryText = stringResource(R.string.common_confirm),
                onPrimary = { showRearDisplayWarning = false }
            )
        }
    }
}
