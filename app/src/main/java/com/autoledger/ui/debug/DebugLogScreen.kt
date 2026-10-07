package com.autoledger.ui.debug

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import com.autoledger.data.local.DebugLogMetaEntity
import com.autoledger.data.local.DebugNotificationEntity
import com.autoledger.data.repository.DebugLogRepository
import com.autoledger.notification.SourceName
import com.autoledger.portability.ImageSharing
import com.autoledger.ui.common.EmptyState
import com.autoledger.ui.common.KeyValueRow
import com.autoledger.ui.common.ScreenHeader
import com.autoledger.ui.common.StatusChip
import com.autoledger.notification.NotificationProcessor
import com.autoledger.util.TimeFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException

/**
 * 通知调试日志。
 *
 * ## 页面必须能回答的四个问题
 *
 * 1. **库里到底有多少条** —— 顶部的「共 N 条」来自数据库 `COUNT(*)`，不是列表长度；
 * 2. **我现在看到多少条** —— 「已加载 K 条 / 筛选 M 条」各自报数，超过一页要「加载更多」；
 * 3. **一条通知到底经过了哪些阶段** —— 按一次处理过程分组，展开看阶段；
 * 4. **还有多少是被清理掉的** —— 显示最近一次清理的条数与时间范围；旧版本清理的数量
 *    **没有记录就写「未知」**，不补算。
 *
 * 「记录全部微信通知」的说明文字描述的是真实行为：微信未命中关键词时只留结构，
 * 支付宝/银行卡与阶段诊断始终保存；普通聊天内容不会因为新增了诊断就被默认保存。
 */
@Composable
fun DebugLogScreen(
    onBack: () -> Unit,
    onOpenExport: (() -> Unit)? = null,
    viewModel: DebugLogViewModel = viewModel(factory = DebugLogViewModel.Factory),
) {
    val total by viewModel.total.collectAsStateWithLifecycle()
    val filteredTotal by viewModel.filteredTotal.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val hasMore by viewModel.hasMore.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val logAll by viewModel.logAllWeChatNotifications.collectAsStateWithLifecycle()
    val cleanup by viewModel.cleanup.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val exportBusy by viewModel.exportBusy.collectAsStateWithLifecycle()
    val exportResult by viewModel.exportResult.collectAsStateWithLifecycle()
    val retention = viewModel.retention

    var showClearDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }

    // 导出用的筛选与页面浏览的筛选是两回事：默认导出全部，用户在导出对话框里才改。
    var exportFilter by remember { mutableStateOf(DebugLogRepository.LogFilter()) }
    val context = LocalContext.current
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        viewModel.exportLogs(context, uri, exportFilter)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "通知调试日志",
            onBack = onBack,
            actions = {
                IconButton(onClick = { showClearDialog = true }, enabled = rows.isNotEmpty()) {
                    Icon(Icons.Filled.Delete, contentDescription = "清空日志")
                }
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text("记录全部微信通知", style = MaterialTheme.typography.bodyMedium)
                Text(
                    // 描述真实行为：命中关键词才存微信正文；支付类来源与阶段诊断一直存。
                    text = "关闭时只保存命中支付关键词的通知；未命中的微信消息只记结构与提示，" +
                        "不保存正文。支付宝/银行卡通知与阶段诊断始终保存。日志仅存本机。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = logAll, onCheckedChange = viewModel::setLogAllWeChatNotifications)
        }

        // 四个数字：总数来自数据库；筛选、已加载各自报数，互不冒充。
        Text(
            text = buildString {
                append("共 $total 条")
                filteredTotal?.let { append(" · 筛选 $it 条") }
                append(" · 已加载 ${rows.size} 条")
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Text(
            // 保留策略原样显示——实现改了，这里必须跟着改，不许一边写 300 一边存 10000。
            text = "保留最近 ${retention.ageDays} 天、最多 ${retention.maxRows} 条；" +
                "页面转储最多 ${retention.pageDiagnosticsMax} 条；单字段超过 ${retention.textLimit} 字符会截断。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Text(
            text = cleanupText(cleanup),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        )

        FilterRow(filter = filter, onPick = viewModel::setFilter)

        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                // 摘要只覆盖已加载的行；完整取证走导出，两个入口的分工写在说明里。
                text = "每组是一次处理过程；展开看它的各阶段。完整日志用「导出日志」保存成文件，" +
                    "「复制摘要」只含本页已加载的 ${rows.size} 条。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            val scope = rememberCoroutineScope()
            TextButton(
                onClick = { showExportDialog = true },
                enabled = !exportBusy,
            ) {
                Text("导出日志")
            }
            TextButton(
                onClick = {
                    scope.launch {
                        val text = viewModel.summaryText()
                        copyToClipboard(context, text, rows.size)
                    }
                },
                enabled = rows.isNotEmpty() && !exportBusy,
            ) {
                Text("复制摘要（非完整）")
            }
        }

        if (exportBusy) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LinearProgressIndicator(modifier = Modifier.weight(1f))
                TextButton(onClick = viewModel::cancelExport) { Text("取消") }
            }
        }
        exportResult?.let { result ->
            ExportResultBar(result = result, onDismiss = viewModel::dismissExportResult)
        }

        HorizontalDivider(modifier = Modifier.padding(top = 6.dp))

        if (groups.isEmpty()) {
            EmptyState(
                title = "暂无日志",
                description = "授权通知访问权限后，让微信产生一条通知，通知原文就会出现在这里。",
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(groups, key = { it.groupKey }) { group ->
                    LogGroupCard(group)
                }
                if (hasMore) {
                    item(key = "more") {
                        TextButton(
                            onClick = viewModel::loadMore,
                            enabled = !loading,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (loading) "加载中…" else "加载更多（已加载 ${rows.size} / ${filteredTotal ?: total} 条）")
                        }
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("清空日志？") },
            text = { Text("将删除本机保存的全部通知调试日志，操作不可撤销。清空的数量会被记录下来。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearLogs()
                        showClearDialog = false
                    },
                ) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("取消") }
            },
        )
    }

    if (showExportDialog) {
        ExportDialog(
            onDismiss = { showExportDialog = false },
            onConfirm = { chosen ->
                exportFilter = chosen
                showExportDialog = false
                exportLauncher.launch("误解记账_调试日志_${LocalDate.now()}.txt")
            },
        )
    }
}

private fun cleanupText(cleanup: DebugLogMetaEntity?): String {
    if (cleanup == null || cleanup.lastCleanupAt == 0L) {
        return "清理记录：尚无（旧版本清理过的条数没有记录，显示为未知）"
    }
    if (cleanup.lastCleanupFrom <= 0L) {
        return "最近清理 ${cleanup.lastCleanupCount} 条（时间范围未记录）；旧版本清理的条数：未知"
    }
    val from = TimeFormat.full(cleanup.lastCleanupFrom)
    val to = TimeFormat.full(cleanup.lastCleanupTo)
    return "最近清理 ${cleanup.lastCleanupCount} 条（${from} ~ ${to}）；旧版本清理的条数：未知"
}

/** 筛选：来源 + 处理结果。时间范围交给导出页更完整的选择，这里只留两个高频维度。 */
@Composable
private fun FilterRow(
    filter: DebugLogRepository.LogFilter,
    onPick: (DebugLogRepository.LogFilter) -> Unit,
) {
    Row(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilterPill("全部来源", filter.source == null) { onPick(filter.copy(source = null)) }
        FilterPill("微信", filter.source == "com.tencent.mm") {
            onPick(filter.copy(source = if (filter.source == "com.tencent.mm") null else "com.tencent.mm"))
        }
        FilterPill("支付宝", filter.source == "com.eg.android.AlipayGphone") {
            onPick(
                filter.copy(
                    source = if (filter.source == "com.eg.android.AlipayGphone") null else "com.eg.android.AlipayGphone",
                ),
            )
        }
        FilterPill("入账", filter.stage == NotificationStage.SAVED) {
            onPick(filter.copy(stage = if (filter.stage == NotificationStage.SAVED) null else NotificationStage.SAVED))
        }
        FilterPill("待确认", filter.stage == NotificationStage.PENDING) {
            onPick(filter.copy(stage = if (filter.stage == NotificationStage.PENDING) null else NotificationStage.PENDING))
        }
        FilterPill("已忽略", filter.stage == NotificationStage.IGNORED) {
            onPick(filter.copy(stage = if (filter.stage == NotificationStage.IGNORED) null else NotificationStage.IGNORED))
        }
    }
}

/** 识别结果的稳定取值（与 [com.autoledger.notification.NotificationProcessor] 的阶段常量一致）。 */
/** 识别结果取值与 [NotificationProcessor] 的阶段常量同源——界面不另立一份。 */
private object NotificationStage {
    val SAVED = NotificationProcessor.STAGE_SAVED
    val PENDING = NotificationProcessor.STAGE_PENDING
    val IGNORED = NotificationProcessor.STAGE_IGNORED
}

@Composable
private fun FilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .background(
                if (selected) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
                androidx.compose.foundation.shape.RoundedCornerShape(50),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 一次处理过程。默认只显示**来源、时间、识别结果**；展开才看各阶段——
 * 阶段事件多起来之后，默认展开会把列表刷成一堵墙。
 */
@Composable
private fun LogGroupCard(group: LogGroup) {
    var expanded by remember { mutableStateOf(false) }
    val header = group.header
    val isSystem = header.kind != DebugNotificationEntity.KIND_NOTIFICATION

    Card(
        modifier = Modifier.fillMaxWidth().clickable(enabled = group.hasStages) { expanded = !expanded },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = if (isSystem) header.title.orEmpty()
                        else SourceName.of(header.packageName) + if (header.version > 1) " · v${header.version}" else "",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = TimeFormat.full(header.postTime) +
                            (if (header.dedupCount > 1) " · 重复 ${header.dedupCount} 次（首次 ${TimeFormat.full(header.firstSeenAt)}）" else ""),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    header.stage?.let { StageChip(it) }
                    if (group.hasStages) {
                        StatusChip(text = "${group.stages.size} 个阶段", positive = true)
                    }
                }
            }

            // 通知行的正文；系统行的细节。截断标记如实显示。
            header.text?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (header.truncated) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurface,
                )
            }
            if (header.truncated) {
                Text("字段超出存储上限，已截断", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }

            if (expanded && group.hasStages) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                group.stages.forEach { stage ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stage.title.orEmpty() + if (stage.outcome != null) "（${stage.outcome}）" else "",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        )
                        stage.text?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else if (group.hasStages) {
                Text(
                    text = "展开查看各阶段",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun StageChip(stage: String) {
    StatusChip(
        text = stage,
        positive = stage == NotificationStage.SAVED,
    )
}

private fun copyToClipboard(context: Context, text: String, count: Int) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("误解记账 调试日志", text))
    Toast.makeText(context, "已复制 $count 条日志", Toast.LENGTH_SHORT).show()
}

/**
 * 导出条件。默认全空 = 导出全部已保留日志；时间范围、来源、识别结果三个维度
 * 与 [DebugLogRepository.LogFilter] 一一对应，导出读库用的就是这一份筛选。
 */
@Composable
private fun ExportDialog(
    onDismiss: () -> Unit,
    onConfirm: (DebugLogRepository.LogFilter) -> Unit,
) {
    var sinceText by remember { mutableStateOf("") }
    var untilText by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("") }
    var stage by remember { mutableStateOf("") }

    val since = parseDayStart(sinceText)
    val until = parseDayEndExclusive(untilText)
    val sinceInvalid = sinceText.isNotBlank() && since == null
    val untilInvalid = untilText.isNotBlank() && until == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导出日志") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    // 空条件就是全部——「默认导出全部」这件事要在界面上说得出口。
                    text = "默认导出全部已保留日志；需要缩小范围时再设置条件。" +
                        "保存位置由系统选择，文件只写到你选的地方。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = sinceText,
                    onValueChange = { sinceText = it },
                    label = { Text("开始日期（含）yyyy-MM-dd，留空不限") },
                    isError = sinceInvalid,
                    supportingText = if (sinceInvalid) {
                        { Text("日期格式应为 yyyy-MM-dd") }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = untilText,
                    onValueChange = { untilText = it },
                    label = { Text("结束日期（不含）yyyy-MM-dd，留空不限") },
                    isError = untilInvalid,
                    supportingText = if (untilInvalid) {
                        { Text("日期格式应为 yyyy-MM-dd") }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("来源", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterPill("全部", source.isEmpty()) { source = "" }
                    FilterPill("微信", source == "com.tencent.mm") {
                        source = if (source == "com.tencent.mm") "" else "com.tencent.mm"
                    }
                    FilterPill("支付宝", source == "com.eg.android.AlipayGphone") {
                        source = if (source == "com.eg.android.AlipayGphone") "" else "com.eg.android.AlipayGphone"
                    }
                }
                Text("识别结果", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterPill("全部", stage.isEmpty()) { stage = "" }
                    FilterPill("入账", stage == NotificationStage.SAVED) {
                        stage = if (stage == NotificationStage.SAVED) "" else NotificationStage.SAVED
                    }
                    FilterPill("待确认", stage == NotificationStage.PENDING) {
                        stage = if (stage == NotificationStage.PENDING) "" else NotificationStage.PENDING
                    }
                    FilterPill("已忽略", stage == NotificationStage.IGNORED) {
                        stage = if (stage == NotificationStage.IGNORED) "" else NotificationStage.IGNORED
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !sinceInvalid && !untilInvalid,
                onClick = {
                    onConfirm(
                        DebugLogRepository.LogFilter(
                            since = since,
                            until = until,
                            source = source.ifEmpty { null },
                            stage = stage.ifEmpty { null },
                        ),
                    )
                },
            ) { Text("选择保存位置") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 导出结果：成功报文件名与真实条数，取消与失败各有文案，失败绝不显示「导出成功」。 */
@Composable
private fun ExportResultBar(result: ExportUiResult, onDismiss: () -> Unit) {
    val context = LocalContext.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        when (result) {
            is ExportUiResult.Success -> {
                Text("已保存：${result.fileName}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    // 条数来自实际写入的行数，与页面上的「已加载」和 countFiltered 无关。
                    text = "实际导出 ${result.records} 条 · ${formatBytes(result.bytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row {
                    result.shareFile?.let { file ->
                        TextButton(
                            onClick = {
                                runCatching {
                                    ImageSharing.shareFile(context, file, "text/plain", "分享调试日志")
                                }.onFailure {
                                    Toast.makeText(context, "无法打开分享：${it.message}", Toast.LENGTH_LONG).show()
                                }
                            },
                        ) { Text("分享文件") }
                    }
                    TextButton(onClick = onDismiss) { Text("知道了") }
                }
            }
            is ExportUiResult.Cancelled -> {
                Text("已取消：${result.reason}", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
            is ExportUiResult.Failure -> {
                Text(
                    text = "导出失败：${result.reason}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        }
    }
}

/** yyyy-MM-dd → 当天零点；留空返回 null（不限）。 */
private fun parseDayStart(text: String): Long? {
    if (text.isBlank()) return null
    return try {
        LocalDate.parse(text.trim()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    } catch (e: DateTimeParseException) {
        null
    }
}

/** 结束日期取次日零点：DAO 的条件是 `postTime < until`，当天整天都要包含在内。 */
private fun parseDayEndExclusive(text: String): Long? {
    if (text.isBlank()) return null
    return try {
        LocalDate.parse(text.trim()).plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    } catch (e: DateTimeParseException) {
        null
    }
}

// Locale.US：文件大小的小数点跟着系统地区变成「3,8 KB」，收件人会读成另一个数。
private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}
