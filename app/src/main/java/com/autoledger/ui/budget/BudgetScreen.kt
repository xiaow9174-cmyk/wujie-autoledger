package com.autoledger.ui.budget

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autoledger.budget.BudgetRepository
import com.autoledger.data.local.BudgetAlertRuleEntity
import com.autoledger.data.local.BudgetThresholdType
import com.autoledger.ui.common.ScreenHeader
import com.autoledger.ui.common.ReferenceCard
import com.autoledger.ui.theme.LedgerCanvas
import com.autoledger.ui.theme.LedgerGreen
import com.autoledger.ui.theme.LedgerGreenSoft
import com.autoledger.ui.theme.LedgerInk
import com.autoledger.ui.theme.LedgerMuted
import com.autoledger.util.MoneyFormat

/**
 * 预算与预警设置。
 *
 * 规则是数据不是硬编码：阈值（比例 / 绝对额）、日期上限、文案都可以改，
 * 默认规则（超预算 50% 且 ≤15 日 →「富公哦，这么奢侈~」）只是首次使用时的种子。
 */
@Composable
fun BudgetScreen(
    onBack: () -> Unit,
    viewModel: BudgetViewModel = viewModel(factory = BudgetViewModel.Factory),
) {
    val rules by viewModel.rules.collectAsStateWithLifecycle()
    val monthBudget by viewModel.monthBudget.collectAsStateWithLifecycle()
    val monthOverridden by viewModel.monthOverridden.collectAsStateWithLifecycle()
    val defaultBudget by viewModel.defaultBudget.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var editingBudget by remember { mutableStateOf(false) }
    var editingDefault by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<BudgetAlertRuleEntity?>(null) }
    var addingRule by remember { mutableStateOf(false) }
    var deletingRule by remember { mutableStateOf<BudgetAlertRuleEntity?>(null) }

    val notificationGranted = if (Build.VERSION.SDK_INT >= 33) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
    val requestPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(LedgerCanvas),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ScreenHeader(
                title = "预算与预警",
                onBack = onBack,
                actions = {
                    Text(
                        "新增规则",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        color = LedgerGreen,
                        modifier = Modifier
                            .background(LedgerGreenSoft, RoundedCornerShape(50))
                            .clickable { addingRule = true }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                },
            )
        }

        item {
            ReferenceCard(radius = 20.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingBudget = true }
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("本月预算", style = MaterialTheme.typography.titleSmall, color = LedgerMuted)
                    Text(MoneyFormat.display(monthBudget), style = MaterialTheme.typography.headlineMedium, color = LedgerInk)
                    Text(
                        text = if (monthOverridden) "已为本月单独设置，点按修改" else "使用默认预算，点按为本月单独设置",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            ReferenceCard(radius = 20.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingDefault = true }
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("默认预算", style = MaterialTheme.typography.titleSmall, color = LedgerMuted)
                    Text(MoneyFormat.display(java.math.BigDecimal(defaultBudget)), style = MaterialTheme.typography.titleMedium, color = LedgerInk)
                    Text(
                        text = "没有单独设置的月份都使用这个值",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("预警通知权限", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (notificationGranted) "已允许，触发时发系统通知" else "未允许，预警不会弹出",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!notificationGranted) {
                    OutlinedButton(onClick = {
                        if (Build.VERSION.SDK_INT >= 33) {
                            requestPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }) { Text("允许") }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("预警规则", style = MaterialTheme.typography.titleMedium, color = LedgerInk)
                Text(
                    "每条规则每月仅提醒一次",
                    style = MaterialTheme.typography.bodySmall,
                    color = LedgerMuted,
                )
            }
        }

        if (rules.isEmpty()) {
            item { Text("还没有规则。默认规则会在首次使用时自动创建。") }
        }
        rules.forEach { rule ->
            item(key = "rule-${rule.id}") {
                RuleCard(
                    rule = rule,
                    onToggle = { viewModel.setRuleEnabled(rule.id, it) },
                    onEdit = { editingRule = rule },
                    onDelete = { deletingRule = rule },
                )
            }
        }

        error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }

        item {
            Text(
                text = "预警只统计已确认的支出（不含退款、转账与待确认项）。同一条规则在一个自然月只提醒一次，编辑或删除账单不会撤回已发提醒。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (editingBudget) {
        AmountDialog(
            title = "设置本月预算",
            initial = monthBudget.toPlainString(),
            onDismiss = { editingBudget = false },
            onSave = { viewModel.setMonthBudget(it); editingBudget = false },
        )
    }
    if (editingDefault) {
        AmountDialog(
            title = "设置默认预算",
            initial = defaultBudget,
            onDismiss = { editingDefault = false },
            onSave = { viewModel.setDefaultBudget(it); editingDefault = false },
        )
    }
    if (addingRule) {
        RuleDialog(
            rule = null,
            onDismiss = { addingRule = false },
            onSave = { name, type, percent, amount, dayLimit, message ->
                viewModel.saveRule(0L, name, type, percent, amount, dayLimit, message)
                addingRule = false
            },
        )
    }
    editingRule?.let { rule ->
        RuleDialog(
            rule = rule,
            onDismiss = { editingRule = null },
            onSave = { name, type, percent, amount, dayLimit, message ->
                viewModel.saveRule(rule.id, name, type, percent, amount, dayLimit, message)
                editingRule = null
            },
        )
    }
    deletingRule?.let { rule ->
        AlertDialog(
            onDismissRequest = { deletingRule = null },
            title = { Text("删除规则「${rule.name}」？") },
            text = { Text("删除后这个月已触发的提醒不会撤回，规则不再生效。") },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteRule(rule.id); deletingRule = null }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { deletingRule = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun RuleCard(
    rule: BudgetAlertRuleEntity,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    ReferenceCard(radius = 20.dp) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(rule.name, style = MaterialTheme.typography.titleSmall, color = LedgerInk, modifier = Modifier.weight(1f))
                com.autoledger.ui.common.LedgerSwitch(checked = rule.enabled, onCheckedChange = onToggle)
            }
            Text(describeRule(rule), style = MaterialTheme.typography.bodyMedium, color = LedgerInk)
            Text(
                text = "文案：${rule.messageTemplate}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row {
                TextButton(onClick = onEdit) { Text("编辑") }
                TextButton(onClick = onDelete) { Text("删除") }
            }
        }
    }
}

private fun describeRule(rule: BudgetAlertRuleEntity): String {
    val threshold = when (rule.thresholdType) {
        BudgetThresholdType.PERCENT -> "支出超过预算 ${rule.thresholdPercent}%"
        BudgetThresholdType.ABSOLUTE -> "支出超过 ¥${rule.thresholdAmount?.toPlainString().orEmpty()}"
    }
    val day = rule.dayLimit?.let { "，且仅当日期 ≤ ${it} 日" } ?: ""
    return "$threshold$day"
}

@Composable
private fun AmountDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val valid = runCatching { BudgetRepository.parseAmount(text) }.isSuccess
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("金额（元）") },
                prefix = { Text("¥") },
                singleLine = true,
                isError = !valid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                supportingText = { Text("大于 0，最多两位小数") },
            )
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onSave(text) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun RuleDialog(
    rule: BudgetAlertRuleEntity?,
    onDismiss: () -> Unit,
    onSave: (name: String, type: BudgetThresholdType, percent: String, amount: String, dayLimit: String, message: String) -> Unit,
) {
    var name by remember { mutableStateOf(rule?.name ?: "") }
    var type by remember { mutableStateOf(rule?.thresholdType ?: BudgetThresholdType.PERCENT) }
    var percent by remember { mutableStateOf(rule?.thresholdPercent?.toString() ?: "50") }
    var amount by remember { mutableStateOf(rule?.thresholdAmount?.toPlainString() ?: "") }
    var dayLimit by remember { mutableStateOf(rule?.dayLimit?.toString() ?: "") }
    var message by remember { mutableStateOf(rule?.messageTemplate ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (rule == null) "新增预警规则" else "编辑规则") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("规则名称") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = type == BudgetThresholdType.PERCENT,
                        onClick = { type = BudgetThresholdType.PERCENT },
                        label = { Text("按预算比例") },
                    )
                    FilterChip(
                        selected = type == BudgetThresholdType.ABSOLUTE,
                        onClick = { type = BudgetThresholdType.ABSOLUTE },
                        label = { Text("按绝对金额") },
                    )
                }
                if (type == BudgetThresholdType.PERCENT) {
                    OutlinedTextField(
                        value = percent,
                        onValueChange = { percent = it },
                        label = { Text("阈值（%，例如 50）") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                } else {
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { amount = it },
                        label = { Text("阈值（元，例如 1000）") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
                OutlinedTextField(
                    value = dayLimit,
                    onValueChange = { dayLimit = it },
                    label = { Text("日期上限（1–31，留空不限）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it },
                    label = { Text("提醒文案") },
                    supportingText = {
                        Text("可用变量：{spent} {budget} {remaining} {percent} {day} {amount}")
                    },
                )
                Text(
                    "触发条件是「满足阈值且仍在日期上限内」，同月只发一次。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, type, percent, amount, dayLimit, message) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
