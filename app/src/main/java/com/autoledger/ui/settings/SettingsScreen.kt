package com.autoledger.ui.settings

import com.autoledger.BuildConfig

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autoledger.diagnostics.ServiceStatus
import com.autoledger.diagnostics.ServiceStatusText
import com.autoledger.notification.ListenerHealth
import com.autoledger.ui.common.LedgerSwitch
import com.autoledger.ui.common.SectionCard
import com.autoledger.ui.common.StatusChip
import com.autoledger.ui.common.rememberAccessibilityEnabled
import com.autoledger.ui.common.rememberNotificationAccessGranted
import com.autoledger.ui.common.rememberOpenAccessibilitySettings
import com.autoledger.ui.common.rememberOpenNotificationSettings
import com.autoledger.ui.theme.LedgerGreen
import com.autoledger.ui.theme.LedgerGreenSoft
import com.autoledger.ui.theme.LedgerInk
import com.autoledger.ui.theme.LedgerMuted
import com.autoledger.util.AutoLedgerEnableGate
import com.autoledger.util.BookkeepingPermissionState
import com.autoledger.util.BookkeepingPermission
import com.autoledger.util.BookkeepingPermissionStep
import com.autoledger.util.TimeFormat

/**
 * 设置页按主题分区，而不是把所有技术开关堆成一个列表：
 * 自动记账 / 数据 / 调试与诊断 / 隐私。调试能力完整保留，只是不再混在日常设置里。
 */
@Composable
fun SettingsScreen(
    onOpenDebugLog: () -> Unit,
    onOpenRules: () -> Unit,
    onOpenBudget: () -> Unit,
    onOpenAutoCategory: () -> Unit,
    onOpenCategoryLearning: () -> Unit,
    onOpenCategoryManage: () -> Unit,
    onOpenDeveloperStatement: () -> Unit,
    onOpenDataBackup: () -> Unit = {},
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val accessGranted by rememberNotificationAccessGranted()
    val openNotificationSettings = rememberOpenNotificationSettings()
    val accessibilityEnabled by rememberAccessibilityEnabled()
    val openAccessibilitySettings = rememberOpenAccessibilitySettings()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var showClearDialog by remember { mutableStateOf(false) }
    var showPermissionsRequiredDialog by remember { mutableStateOf(false) }

    // 权限状态只认系统实际状态，不认「用户点过开启」。两项都从 ON_RESUME 重读，见 ui/common。
    val permissionState = BookkeepingPermission.state(accessGranted, accessibilityEnabled)
    val nextPermissionStep = BookkeepingPermission.nextStep(accessGranted, accessibilityEnabled)

    fun openStep(step: BookkeepingPermissionStep?) {
        when (step) {
            BookkeepingPermissionStep.NOTIFICATION -> openNotificationSettings()
            BookkeepingPermissionStep.ACCESSIBILITY -> openAccessibilitySettings()
            null -> Unit
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(com.autoledger.ui.theme.LedgerCanvas)
            .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("设置", style = MaterialTheme.typography.headlineSmall, color = LedgerInk, modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier.background(LedgerGreenSoft, RoundedCornerShape(50))
                    .padding(horizontal = 11.dp, vertical = 5.dp),
            ) {
                Text("误解记账", color = LedgerGreen, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
        }

        SectionCard {
            SettingsLinkRow("数据与备份", "分享账单、导出、备份恢复与导入", onOpenDataBackup)
        }
        SectionCard {
            Text("自动记账", style = MaterialTheme.typography.titleMedium)

            // ── 核心权限 ──────────────────────────────────────────
            // 自动记账要跑完整，靠的是两项权限：通知使用权发现交易，增强识别补通知里缺的
            // 商户与金额。所以两项并排放在最上面，而不是把增强识别藏在页面下方另一张卡片里。
            GroupLabel("核心权限")
            PermissionRow(
                title = "通知访问权限",
                description = "用于发现微信、支付宝和银行的交易通知",
                statusText = if (accessGranted) "已授权" else "未授权",
                positive = accessGranted,
                onClick = openNotificationSettings,
            )
            PermissionRow(
                title = "增强识别权限",
                description = "用于补充通知中缺失的商户、金额和交易信息，提高自动分类准确率",
                statusText = if (accessibilityEnabled) "已开启" else "未开启",
                positive = accessibilityEnabled,
                onClick = openAccessibilitySettings,
            )
            PermissionSummary(permissionState)
            if (nextPermissionStep != null) {
                OutlinedButton(
                    onClick = { openStep(nextPermissionStep) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("去完成权限设置") }
            }

            HorizontalDivider()

            SwitchRow(
                title = "自动记账",
                description = "关闭后不处理任何通知",
                checked = settings.autoLedgerEnabled,
                onCheckedChange = { want ->
                    if (!want) {
                        viewModel.setAutoLedgerEnabled(false)
                        return@SwitchRow
                    }
                    when (
                        BookkeepingPermission.enableGate(
                            notificationGranted = accessGranted,
                            accessibilityEnabled = accessibilityEnabled,
                        )
                    ) {
                        AutoLedgerEnableGate.NEEDS_PERMISSIONS -> {
                            // 记录用户已经选择使用自动记账；运行状态仍明确显示权限未完整。
                            // 两项系统授权补齐后，服务会自动恢复，无需回来再拨一次总开关。
                            viewModel.setAutoLedgerEnabled(true)
                            showPermissionsRequiredDialog = true
                        }
                        AutoLedgerEnableGate.ENABLE -> viewModel.setAutoLedgerEnabled(true)
                    }
                },
            )
            if (settings.autoLedgerEnabled && permissionState == BookkeepingPermissionState.PERMISSION_INCOMPLETE) {
                Text(
                    text = when {
                        !accessGranted && !accessibilityEnabled ->
                            "自动记账权限不完整，请开启通知访问和增强识别权限。"
                        !accessGranted -> "通知访问权限已关闭，请重新开启。"
                        else -> "增强识别权限已关闭，请重新开启。"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text(
                text = "增强识别由系统权限直接控制；授权后自动用于补充通知中缺失的信息。微信转账金额补全仍待真机验证。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
            )

            HorizontalDivider()

            // ── 来源 ─────────────────────────────────────────────
            GroupLabel("来源")
            SwitchRow(
                title = "微信支付监听",
                description = "来源包名：com.tencent.mm",
                checked = settings.wechatListeningEnabled,
                onCheckedChange = viewModel::setWechatListeningEnabled,
            )
            SwitchRow(
                title = "支付宝监听",
                description = "来源包名：com.eg.android.AlipayGphone",
                checked = settings.alipayListeningEnabled,
                onCheckedChange = viewModel::setAlipayListeningEnabled,
            )
            SwitchRow(
                title = "银行卡通知监听",
                description = "读取已授权银行 App 的消费 / 入账通知",
                checked = settings.bankListeningEnabled,
                onCheckedChange = viewModel::setBankListeningEnabled,
            )

            HorizontalDivider()

            // ── 分类 ─────────────────────────────────────────────
            GroupLabel("分类")
            SettingsLinkRow(
                title = "自动归类",
                description = "根据来源、商户或交易文本自动分配分类",
                onClick = onOpenAutoCategory,
            )
            SwitchRow(
                title = "学习我的分类习惯",
                description = "根据你手动调整的分类学习常用交易对方，提高之后的自动分类准确度。" +
                    "学习数据仅保存在本机；关闭后既不再学习，也不再套用已学到的分类",
                checked = settings.categoryLearningEnabled,
                onCheckedChange = viewModel::setCategoryLearningEnabled,
            )
            SettingsLinkRow(
                title = "分类管理",
                description = "新建、编辑或删除自定义分类",
                onClick = onOpenCategoryManage,
            )
            SettingsLinkRow(
                title = "分类学习",
                description = "查看、忘记或清除系统学到的分类习惯",
                onClick = onOpenCategoryLearning,
            )
            OutlinedButton(onClick = onOpenRules, modifier = Modifier.fillMaxWidth()) { Text("管理分类规则") }
        }

        SectionCard {
            Text("预算与预警", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "设置月预算与预警规则：达到阈值时提醒你。默认规则为月支出超过预算 50% 且日期 ≤ 15 日时触发。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onOpenBudget, modifier = Modifier.fillMaxWidth()) {
                Text("预算与预警设置")
            }
        }

        SectionCard {
            Text("数据", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "清空后账单、分类规则、调试日志都会删除，设置恢复默认，不可撤销。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = { showClearDialog = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Text("清空所有本地数据")
            }
        }

        SectionCard {
            Text("调试与诊断", style = MaterialTheme.typography.titleMedium)
            SwitchRow(
                title = "调试模式",
                description = "把捕获到的通知写入本机调试日志",
                checked = settings.debugModeEnabled,
                onCheckedChange = viewModel::setDebugModeEnabled,
            )
            SwitchRow(
                title = "记录全部微信通知",
                description = "关闭时微信只保存命中支付关键词的通知；支付宝/银行卡与阶段诊断不受此开关影响",
                checked = settings.logAllWeChatNotifications,
                onCheckedChange = viewModel::setLogAllWeChatNotifications,
            )

            HorizontalDivider()

            // 采集状态：只报**带时间的观测**，不说「服务在线」这种没有依据的结论。
            // 「一段时间没有通知」不等于服务断开，所以底部那句必须留着。
            val serviceStatus by viewModel.serviceStatus.collectAsStateWithLifecycle()
            val connectedNow = remember(accessGranted, serviceStatus) {
                ListenerHealth.isConnectedInThisProcess()
            }
            Text("采集状态", style = MaterialTheme.typography.titleSmall, color = LedgerInk)
            ServiceStatusText.lines(
                status = serviceStatus ?: ServiceStatus(),
                permissionGranted = accessGranted,
                connectedInThisProcess = connectedNow,
                format = TimeFormat::full,
            ).forEach { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            OutlinedButton(onClick = onOpenDebugLog, modifier = Modifier.fillMaxWidth()) {
                Text("查看通知调试日志")
            }
        }

        SectionCard {
            Text("隐私", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "自动记账需要通知访问权限，用于识别支付相关通知。交易信息仅保存在本机，" +
                    "不上传任何通知内容。当前只处理允许列表中的应用：微信、支付宝、银行。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 最后一个正式设置项。下面的版本号是页脚，不是设置项。
        SectionCard {
            SettingsLinkRow(
                title = "开发者声明",
                description = "关于误解记账、数据与隐私",
                onClick = onOpenDeveloperStatement,
            )
        }

        // 「关于」把三个标识一起摆出来：版本号给用户认，内部版本号给开发者认，
        // 构建时间用来区分**同一个 versionCode 的两次打包**——只写版本名，
        // 测试者拿到两个都叫 0.6.2 的包时分不出哪个是新交付的。
        SectionCard {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("关于", style = MaterialTheme.typography.titleSmall, color = LedgerInk)
                Text(
                    // 读 BuildConfig，不硬编码：上次版本号写死在文案里，和实际 APK 不一致。
                    text = "误解记账 ${BuildConfig.VERSION_NAME}（内部版本 ${BuildConfig.VERSION_CODE}）",
                    style = MaterialTheme.typography.bodyMedium,
                    color = LedgerInk,
                )
                Text(
                    text = "构建时间 ${TimeFormat.full(BuildConfig.BUILD_TIME_MILLIS)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = LedgerMuted,
                )
            }
        }
    }

    if (showPermissionsRequiredDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionsRequiredDialog = false },
            title = { Text("自动记账权限未完整") },
            text = {
                Text("自动记账需要开启通知访问和增强识别权限。完成系统授权后会自动生效。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPermissionsRequiredDialog = false
                        openStep(nextPermissionStep)
                    },
                ) { Text("去完成权限设置") }
            },
            dismissButton = {
                TextButton(onClick = { showPermissionsRequiredDialog = false }) { Text("取消") }
            },
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("清空所有本地数据？") },
            text = { Text("将删除本机保存的全部账单、分类规则和通知调试日志，并把所有设置恢复为默认值。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAllLocalData()
                        showClearDialog = false
                    },
                ) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("取消") }
            },
        )
    }
}

/**
 * 分组小标题。核心权限 / 来源 / 分类三组都在同一张卡片里，靠它区分层级，
 * 不再各占一张卡片。
 */
@Composable
private fun GroupLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = LedgerMuted,
        fontWeight = FontWeight.Bold,
    )
}

/**
 * 权限行：整行可点，右侧是状态，不是开关。
 *
 * 刻意**不用 Switch**：这两项权限都只能由用户在系统设置里开启，
 * 应用既不能静默打开也不能代为关闭，摆一个开关会让人以为在这里就能拨。
 */
@Composable
private fun PermissionRow(
    title: String,
    description: String,
    statusText: String,
    positive: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = LedgerInk)
            Text(
                text = description,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        StatusChip(statusText, positive = positive)
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = LedgerMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** 当前自动记账权限状态。产品层不再暴露 BASIC / FULL 模式。 */
@Composable
private fun PermissionSummary(state: BookkeepingPermissionState) {
    val ready = state == BookkeepingPermissionState.READY
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "权限状态：${if (ready) "准备就绪" else "权限未完整"}",
            style = MaterialTheme.typography.bodyMedium,
            color = if (ready) LedgerGreen else LedgerInk,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = if (ready) {
                "通知访问和增强识别权限均已开启。"
            } else {
                "自动记账需要同时开启通知访问和增强识别权限。"
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = description,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LedgerSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * 跳转型设置项。与 [SwitchRow] 同一版式，只是右侧换成箭头——
 * 用户一眼能分出「这里可以开关」和「这里会进入另一个页面」。
 */
@Composable
private fun SettingsLinkRow(title: String, description: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = LedgerInk)
            Text(
                description,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = LedgerMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}
