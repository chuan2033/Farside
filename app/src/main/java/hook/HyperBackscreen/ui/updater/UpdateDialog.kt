package hook.HyperBackscreen.ui.updater

import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import hook.HyperBackscreen.R
import hook.HyperBackscreen.ui.aegis.parseNoticeTime
import hook.HyperBackscreen.ui.components.AppDialog
import hook.HyperBackscreen.ui.components.DialogButtonRow
import hook.HyperBackscreen.ui.components.TagLabel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 检测到新版本时的弹窗。
 *
 * 上面是版本行（标题、更新类型徽标、发布时间、安装包大小），下面是目标版本的更新说明，
 * 跨越多个版本时再多一块可展开的「包含 N 个版本的更新」。按钮是「取消」「下载」：
 * 安装包在应用内下载，下载中「下载」置灰并显示进度，下载好后变成「安装」交给系统安装器，失败时是「重试」。
 * 强制更新（[UpdateInfo.force]）没有「取消」，点弹窗外面也关不掉。
 */
@Composable
fun UpdateDialog(
    update: UpdateInfo?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val force = update?.force == true
    val download by UpdateDownloader.state.collectAsState()
    val current = download?.takeIf { update != null && it.versionCode == update.versionCode }
    var installStart by remember(update?.versionCode) { mutableStateOf<InstallStart?>(null) }

    LaunchedEffect(update) { update?.let { UpdateDownloader.restore(context, it) } }

    fun install(info: UpdateInfo) {
        val ready = UpdateDownloader.state.value as? UpdateDownload.Ready ?: return
        if (ready.versionCode != info.versionCode) return
        installStart = UpdateInstaller.install(context, info, ready.file)
    }

    // 去设置页开了「安装未知应用」回来：接着安装，不用再点一次。
    val latestUpdate by rememberUpdatedState(update)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, update?.versionCode) {
        val observer = LifecycleEventObserver { _, event ->
            if (event != Lifecycle.Event.ON_RESUME || installStart != InstallStart.NEEDS_PERMISSION) return@LifecycleEventObserver
            val info = latestUpdate ?: return@LifecycleEventObserver
            if (UpdateInstaller.canInstall(context)) install(info)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AppDialog(
        show = update != null,
        title = stringResource(R.string.update_available_title),
        onDismissRequest = if (force) null else onDismiss
    ) {
        update?.let { info ->
            Column(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ReleaseHeadline(info)
                    NotesText(info.notes)
                    ChangelogSection(info.changelog)
                }
                if (force) {
                    Text(
                        text = stringResource(R.string.update_force_hint),
                        modifier = Modifier.padding(top = 12.dp),
                        color = MiuixTheme.colorScheme.primary,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
                StatusLine(current, installStart)
                DialogButtonRow(
                    modifier = Modifier.padding(top = 12.dp),
                    secondaryText = if (force) null else stringResource(R.string.update_cancel),
                    // 下载中点「取消」同时停止下载
                    onSecondary = {
                        if (current is UpdateDownload.Running) UpdateDownloader.cancel()
                        onDismiss()
                    },
                    primaryText = stringResource(
                        when (current) {
                            is UpdateDownload.Ready -> R.string.update_install
                            is UpdateDownload.Failed -> R.string.common_retry
                            is UpdateDownload.Running, null -> R.string.update_download
                        }
                    ),
                    primaryEnabled = current !is UpdateDownload.Running,
                    onPrimary = {
                        when (current) {
                            is UpdateDownload.Ready -> install(info)
                            is UpdateDownload.Running -> Unit
                            is UpdateDownload.Failed, null -> {
                                installStart = null
                                UpdateDownloader.start(context, info)
                            }
                        }
                    }
                )
            }
        }
    }
}

/** 版本行：标题与更新类型徽标，下面一行是版本号、发布时间与安装包大小。 */
@Composable
private fun ReleaseHeadline(info: UpdateInfo) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = info.title.ifBlank { stringResource(R.string.update_version_label, info.versionName) },
                modifier = Modifier.weight(1f, fill = false),
                color = MiuixTheme.colorScheme.onSurface,
                style = MiuixTheme.textStyles.title3,
            )
            UpdateTypeBadge(info.type)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (UpdatePolicy.showVersionMeta(info.versionName, info.title)) {
                MetaLabel(stringResource(R.string.update_version_label, info.versionName))
            }
            releaseTimeText(info.publishedAt)?.let { MetaLabel(it) }
            if (info.fileSize > 0L) MetaLabel(Formatter.formatShortFileSize(context, info.fileSize))
        }
    }
}

@Composable
private fun MetaLabel(text: String) {
    Text(
        text = text,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        style = MiuixTheme.textStyles.footnote1,
    )
}

/** 更新类型徽标。可选更新不标：最普通的一档不需要被强调。强制是错误色，推荐是主题色。 */
@Composable
private fun UpdateTypeBadge(type: UpdateType) {
    if (type == UpdateType.OPTIONAL) return
    val force = type == UpdateType.FORCE
    val color = if (force) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary
    TagLabel(
        text = stringResource(if (force) R.string.update_type_force else R.string.update_type_recommended),
        color = color,
    )
}

/** 一个版本的更新说明。什么都没写时显示一行占位，不留一块空白。 */
@Composable
private fun NotesText(notes: ReleaseNotes) {
    val empty = notes.markdown.isBlank() && notes.html.isBlank() && notes.summary.isBlank()
    if (empty) {
        Text(
            text = stringResource(R.string.update_notes_empty),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.body2,
        )
        return
    }
    ReleaseNotesContent(
        notes = notes,
        textStyle = MiuixTheme.textStyles.body1,
        color = MiuixTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * 跨版本更新时中间每个版本的说明，默认收起：目标版本的说明已经摊在上面，其余的是顺带的改动。
 * 只有一个版本时不显示这一块。
 */
@Composable
private fun ChangelogSection(entries: List<ReleaseNotes>) {
    if (entries.size <= 1) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(modifier = Modifier.animateContentSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = pluralStringResource(R.plurals.update_changelog_count, entries.size, entries.size),
                modifier = Modifier.weight(1f),
                color = MiuixTheme.colorScheme.onSurface,
                style = MiuixTheme.textStyles.headline2,
            )
            Text(
                text = stringResource(
                    if (expanded) R.string.about_version_history_collapse else R.string.about_version_history_expand
                ),
                color = MiuixTheme.colorScheme.primary,
                style = MiuixTheme.textStyles.body2,
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                entries.drop(1).forEach { entry ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = entry.title.ifBlank {
                                    stringResource(R.string.update_version_label, entry.versionName)
                                },
                                modifier = Modifier.weight(1f),
                                color = MiuixTheme.colorScheme.onSurface,
                                style = MiuixTheme.textStyles.headline2,
                            )
                            UpdateTypeBadge(UpdateType.of(entry.updateType))
                        }
                        NotesText(entry)
                    }
                }
            }
        }
    }
}

/** 按钮上方的状态：下载进度、下载完成、失败原因、安装提示。 */
@Composable
private fun StatusLine(download: UpdateDownload?, installStart: InstallStart?) {
    val context = LocalContext.current
    when {
        download is UpdateDownload.Running -> Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val fraction = UpdatePolicy.fraction(download.downloaded, download.total)
            LinearProgressIndicator(progress = fraction, modifier = Modifier.fillMaxWidth())
            Row(modifier = Modifier.fillMaxWidth()) {
                MetaLabel(
                    if (fraction != null) {
                        stringResource(R.string.update_downloading_percent, (fraction * 100).toInt())
                    } else {
                        stringResource(R.string.update_downloading)
                    }
                )
                Spacer(Modifier.weight(1f))
                if (download.total > 0L) {
                    MetaLabel(
                        stringResource(
                            R.string.update_download_progress_size,
                            Formatter.formatShortFileSize(context, download.downloaded),
                            Formatter.formatShortFileSize(context, download.total),
                        )
                    )
                }
            }
        }
        installStart == InstallStart.FAILED -> StatusText(stringResource(R.string.update_install_failed), error = true)
        installStart == InstallStart.NEEDS_PERMISSION ->
            StatusText(stringResource(R.string.update_install_permission), error = false)
        download is UpdateDownload.Failed -> StatusText(
            text = when (download.reason) {
                DownloadFailure.NETWORK -> stringResource(R.string.update_download_failed_network)
                DownloadFailure.HTTP -> stringResource(R.string.update_download_failed_http, download.httpCode)
                DownloadFailure.CHECKSUM -> stringResource(R.string.update_download_failed_checksum)
                DownloadFailure.NO_URL -> stringResource(R.string.update_download_failed_no_url)
            },
            error = true,
        )
        download is UpdateDownload.Ready -> StatusText(stringResource(R.string.update_ready), error = false)
    }
}

@Composable
private fun StatusText(text: String, error: Boolean) {
    Text(
        text = text,
        modifier = Modifier.padding(top = 12.dp),
        color = if (error) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
        style = MiuixTheme.textStyles.body2,
    )
}

/** 发布时间：一周内说相对时间，更早的给日期；解析不了时取前十个字符（RFC 3339 的日期部分）。 */
@Composable
private fun releaseTimeText(raw: String): String? {
    if (raw.isBlank()) return null
    val millis = parseNoticeTime(raw) ?: return raw.take(10)
    return when (val age = UpdatePolicy.releaseAge(millis, System.currentTimeMillis())) {
        ReleaseAge.JustNow -> stringResource(R.string.update_time_just_now)
        is ReleaseAge.Minutes -> pluralStringResource(R.plurals.update_time_minutes, age.count.toInt(), age.count)
        is ReleaseAge.Hours -> pluralStringResource(R.plurals.update_time_hours, age.count.toInt(), age.count)
        is ReleaseAge.Days -> pluralStringResource(R.plurals.update_time_days, age.count.toInt(), age.count)
        is ReleaseAge.OnDate -> SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(age.epochMillis))
    }
}

