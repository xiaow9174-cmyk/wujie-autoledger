package com.autoledger.ui.ledger

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.CategoryOption
import com.autoledger.data.model.TransactionType
import com.autoledger.notification.SourceName
import com.autoledger.ui.customcategory.CategoryDraft
import com.autoledger.ui.customcategory.CategoryEditorDialog
import com.autoledger.ui.customcategory.CustomCategoryViewModel
import com.autoledger.data.repository.TransactionRepository
import com.autoledger.ui.common.EmptyState
import com.autoledger.ui.common.CategoryBadge
import com.autoledger.ui.common.CategoryOptionBadge
import com.autoledger.ui.common.KeyValueRow
import com.autoledger.ui.common.LedgerMoney
import com.autoledger.ui.common.MonthSummaryCard
import com.autoledger.ui.common.ReferenceCard
import com.autoledger.ui.common.rememberNotificationAccessGranted
import com.autoledger.ui.common.rememberOpenNotificationSettings
import com.autoledger.ui.theme.LedgerGreen
import com.autoledger.ui.theme.LedgerGreenSoft
import com.autoledger.ui.theme.LedgerInk
import com.autoledger.ui.theme.LedgerLine
import com.autoledger.ui.theme.LedgerMuted
import com.autoledger.ui.theme.LedgerOrange
import com.autoledger.ui.theme.LedgerPurple
import com.autoledger.ui.theme.LedgerRose
import com.autoledger.util.MoneyFormat
import com.autoledger.util.TimeFormat
import java.math.BigDecimal
import java.time.LocalDate

/**
 * 商户位为空时的界面占位文案。**只是显示用的字面量，永不写进 `merchant` 字段**——
 * 一旦落库，「还没读到商户」与「商户就叫这个名字」就再也分不开了。
 */
private const val MERCHANT_PLACEHOLDER = "待补充商户"

@Composable
fun LedgerScreen(
    onOpenPending: () -> Unit,
    onOpenSettings: () -> Unit,
    onCreateAutoCategoryRule: (AutoRuleOffer) -> Unit = {},
    viewModel: LedgerViewModel = viewModel(factory = LedgerViewModel.Factory),
) {
    val error by viewModel.error.collectAsStateWithLifecycle()
    val transactions by viewModel.visibleTransactions.collectAsStateWithLifecycle()
    val totals by viewModel.monthTotals.collectAsStateWithLifecycle()
    val month by viewModel.month.collectAsStateWithLifecycle()
    val filter by viewModel.currentFilter.collectAsStateWithLifecycle()
    val needsAttention by viewModel.needsAttentionCount.collectAsStateWithLifecycle()
    val pendingCount by viewModel.pendingCount.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val budget by viewModel.budget.collectAsStateWithLifecycle()
    val accessGranted by rememberNotificationAccessGranted()
    val openNotificationSettings = rememberOpenNotificationSettings()
    var expensesOnly by remember { mutableStateOf(false) }
    var pickerForId by remember { mutableStateOf<Long?>(null) }
    var creatingCategory by remember { mutableStateOf(false) }
    val categoryViewModel: CustomCategoryViewModel = viewModel(factory = CustomCategoryViewModel.Factory)
    val categoryOptions by categoryViewModel.options.collectAsStateWithLifecycle()
    val categoryError by categoryViewModel.editorError.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<TransactionEntity?>(null) }
    var deleting by remember { mutableStateOf<TransactionEntity?>(null) }
    val shownTransactions = remember(transactions, expensesOnly) {
        if (expensesOnly) transactions.filter { it.transactionType == TransactionType.EXPENSE } else transactions
    }
    val daysByDate = remember(shownTransactions) { shownTransactions.groupBy { TimeFormat.dateOf(it.occurredAt) } }
    val enabled = accessGranted && settings.autoLedgerEnabled && settings.wechatListeningEnabled

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        item(key = "month") {
            Row(
                modifier = Modifier.fillMaxWidth().height(34.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MonthArrow(left = true) { viewModel.shiftMonth(-1) }
                Text(
                    "${month.year}年${month.monthValue}月",
                    style = MaterialTheme.typography.titleLarge,
                    color = LedgerInk,
                    modifier = Modifier.padding(horizontal = 13.dp).clickable(onClick = viewModel::backToCurrentMonth),
                )
                MonthArrow(left = false) { viewModel.shiftMonth(1) }
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier.background(if (enabled) LedgerGreenSoft else Color(0xFFFFF3E9), RoundedCornerShape(50))
                        .clickable { if (enabled) onOpenSettings() else if (!accessGranted) openNotificationSettings() else onOpenSettings() }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                ) {
                    Text(if (enabled) "• 自动记账" else "• 待开启", color = if (enabled) LedgerGreen else Color(0xFFB66625), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
        item(key = "summary") { MonthSummaryCard(totals) }
        item(key = "budget") { BudgetProgressCard(spent = totals.expense, budget = budget) }
        if (pendingCount > 0) {
            item(key = "pending") { PendingBadge(count = pendingCount, onOpenPending = onOpenPending) }
        }
        if (!enabled) {
            item(key = "permission") {
                AutoLedgerStatusRow(
                    accessGranted = accessGranted,
                    autoLedgerEnabled = settings.autoLedgerEnabled,
                    wechatListeningEnabled = settings.wechatListeningEnabled,
                    onGrant = openNotificationSettings,
                    onOpenSettings = onOpenSettings,
                )
            }
        }
        if (error != null) {
            item(key = "error") { Text(error.orEmpty(), color = MaterialTheme.colorScheme.error) }
        }
        item(key = "filters") {
            FilterRow(
                current = filter,
                needsAttention = needsAttention,
                total = totals.count,
                expensesOnly = expensesOnly,
                onAll = { expensesOnly = false; viewModel.setFilter(LedgerFilter.ALL) },
                onAttention = { expensesOnly = false; viewModel.setFilter(LedgerFilter.NEEDS_ATTENTION) },
                onExpenses = { expensesOnly = true; viewModel.setFilter(LedgerFilter.ALL) },
            )
        }
        if (shownTransactions.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    title = if (filter == LedgerFilter.NEEDS_ATTENTION) "没有待处理的" else "这个月还没有账单",
                    description = if (filter == LedgerFilter.NEEDS_ATTENTION) "本月所有交易的分类都已经确认过了。" else "点底部的 + 手动记一笔，或开启自动记账。",
                )
            }
        } else {
            daysByDate.forEach { (date, rows) ->
                item(key = "day-$date") {
                    Column {
                        DayHeader(date, rows)
                        Spacer(Modifier.height(4.dp))
                        ReferenceCard {
                            rows.forEachIndexed { index, row ->
                                TransactionRow(
                                    options = categoryOptions,
                                    item = row,
                                    onEditCategory = { pickerForId = row.id },
                                    onConfirm = { viewModel.confirmCategory(row.id) },
                                    onEdit = { editing = row },
                                    onDelete = { deleting = row },
                                )
                                if (index < rows.lastIndex) {
                                    HorizontalDivider(Modifier.padding(start = 14.dp, end = 14.dp), thickness = 1.dp, color = LedgerLine)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { row ->
        EditBillDialog(row, onSave = { amount, merchant ->
            viewModel.editDetails(row.id, amount, merchant)
            editing = null
        }, onDismiss = { editing = null })
    }
    deleting?.let { row ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除这笔账单？") },
            text = { Text("将删除 ${MoneyFormat.display(row.amount)} 的账单，汇总和统计随之更新。已学习的分类规则保留，可在设置中管理。") },
            confirmButton = { TextButton(onClick = { viewModel.delete(row.id); deleting = null }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
        )
    }
    pickerForId?.let { id ->
        val row = transactions.firstOrNull { it.id == id }
        CategoryPickerDialog(
            current = CategoryOption.resolve(row?.customCategoryId, row?.category, categoryOptions),
            options = categoryOptions,
            onPick = { option, learn ->
                viewModel.setCategory(id, option.builtIn ?: Category.OTHER, learn, option.customId)
                pickerForId = null
            },
            onCreateCategory = { creatingCategory = true },
            onClear = { viewModel.clearCategory(id); pickerForId = null },
            onDismiss = { pickerForId = null },
        )
    }
    if (creatingCategory) {
        CategoryEditorDialog(
            title = "新建分类",
            initial = CategoryDraft.new,
            error = categoryError,
            onConfirm = { draft ->
                categoryViewModel.create(draft.name, draft.iconKey, draft.tintKey) { option ->
                    pickerForId?.let { id ->
                        viewModel.setCategory(id, option.builtIn ?: Category.OTHER, learn = false, customCategoryId = option.customId)
                    }
                    creatingCategory = false
                    pickerForId = null
                }
            },
            onDismiss = { creatingCategory = false; categoryViewModel.clearError() },
        )
    }

    // 用户刚把一笔未分类的自动账单改成了明确分类——这是问「要不要顺手建条规则」的最佳时机。
    // 两次选择都明确：点「创建规则」才进编辑页，点「仅这一次」就此结束，绝不自动建规则。
    val ruleOffer by viewModel.autoRuleOffer.collectAsStateWithLifecycle()
    ruleOffer?.let { offer ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissRuleOffer() },
            title = { Text("以后自动归类类似交易吗？") },
            text = {
                Text(
                    "是否以后将${offer.field.label}「${offer.value}」自动归类为「${offer.category.label}」？\n\n" +
                        "创建的规则只影响之后的新账单，不会修改历史账单。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onCreateAutoCategoryRule(offer)
                    viewModel.dismissRuleOffer()
                }) { Text("创建规则") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissRuleOffer() }) { Text("仅这一次") }
            },
        )
    }
}

@Composable
private fun MonthArrow(left: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(28.dp).background(Color.White, RoundedCornerShape(10.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (left) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = if (left) "上个月" else "下个月",
            tint = LedgerInk,
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun BudgetProgressCard(spent: BigDecimal, budget: BigDecimal) {
    if (budget.signum() <= 0) return
    val remaining = budget - spent
    val fraction = spent.divide(budget, 4, java.math.RoundingMode.HALF_UP).toFloat().coerceIn(0f, 1f)
    val percentage = spent.multiply(BigDecimal(100)).divide(budget, 0, java.math.RoundingMode.HALF_UP).toPlainString()
    ReferenceCard(modifier = Modifier.height(108.dp)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 13.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("本月预算", style = MaterialTheme.typography.titleSmall, color = LedgerMuted)
                Text("${LedgerMoney.display(spent).substringBeforeLast(".")} / ${LedgerMoney.display(budget).substringBeforeLast(".")}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = LedgerInk)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Text("$percentage%", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = LedgerInk)
                Text(if (remaining.signum() >= 0) "剩余 ${LedgerMoney.display(remaining)}" else "已超支 ${LedgerMoney.display(remaining.negate())}", style = MaterialTheme.typography.bodySmall, color = LedgerMuted)
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(7.dp).background(LedgerLine, CircleShape)) {
                Box(Modifier.fillMaxWidth(fraction).height(7.dp).background(LedgerGreen, CircleShape))
            }
            Spacer(Modifier.height(5.dp))
            val today = LocalDate.now()
            val daysLeft = today.lengthOfMonth() - today.dayOfMonth
            val estimatedDays = if (spent.signum() > 0) remaining.max(BigDecimal.ZERO)
                .multiply(BigDecimal(today.dayOfMonth))
                .divide(spent, 0, java.math.RoundingMode.HALF_UP)
                .toInt().coerceIn(0, daysLeft) else null
            Text(if (estimatedDays == null) "按当前速度，预算仍有余量" else "按当前速度，预计还能安心花 $estimatedDays 天", style = MaterialTheme.typography.bodySmall, color = LedgerMuted)
        }
    }
}

@Composable
private fun PendingBadge(count: Int, onOpenPending: () -> Unit) {
    ReferenceCard(
        modifier = Modifier.clickable(onClick = onOpenPending),
        containerColor = Color(0xFFFFF7EF),
        outline = Color(0xFFFFDAC3),
        radius = 17.dp,
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("待确认 $count 笔 · 点击处理", color = LedgerInk, style = MaterialTheme.typography.titleSmall)
            Text("查看 ›", color = LedgerGreen, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun AutoLedgerStatusRow(
    accessGranted: Boolean,
    autoLedgerEnabled: Boolean,
    wechatListeningEnabled: Boolean,
    onGrant: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val action = if (!accessGranted) onGrant else onOpenSettings
    ReferenceCard(
        modifier = Modifier.clickable(onClick = action),
        containerColor = Color(0xFFFFFAF6),
        outline = Color(0xFFFFD9C2),
        radius = 17.dp,
    ) {
        Row(Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).background(Color(0xFFFFEADF), RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
                Text("🔔", style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(if (!accessGranted) "还差一步即可自动记账" else "自动记账尚未开启", style = MaterialTheme.typography.titleSmall, color = LedgerInk)
                Text(if (!accessGranted) "允许通知访问后，微信支付会自动出现在这里" else "前往设置，开启自动记账与微信支付监听", style = MaterialTheme.typography.bodySmall, color = LedgerMuted, maxLines = 1)
            }
            Text("开启", style = MaterialTheme.typography.labelLarge, color = LedgerGreen, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun FilterRow(
    current: LedgerFilter,
    needsAttention: Int,
    total: Int,
    expensesOnly: Boolean,
    onAll: () -> Unit,
    onAttention: () -> Unit,
    onExpenses: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        FilterPill("全部 $total", !expensesOnly && current == LedgerFilter.ALL, onAll)
        FilterPill("待处理 $needsAttention", current == LedgerFilter.NEEDS_ATTENTION, onAttention)
        FilterPill("仅支出", expensesOnly, onExpenses)
    }
}

@Composable
private fun FilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.background(if (selected) LedgerPurple else Color(0xFFF3F6F4), RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF594A70) else LedgerMuted, style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun DayHeader(date: LocalDate, rows: List<TransactionEntity>) {
    val expense = rows.filter { it.transactionType == TransactionType.EXPENSE }.fold(BigDecimal.ZERO) { acc, r -> acc + r.amount }
    val income = rows.filter { it.transactionType == TransactionType.INCOME }.fold(BigDecimal.ZERO) { acc, r -> acc + r.amount }
    val summary = buildString {
        if (expense.signum() != 0) append("支出 ${LedgerMoney.display(expense)}  ")
        if (income.signum() != 0) append("收入 ${LedgerMoney.display(income)}")
    }.trim()
    Row(Modifier.fillMaxWidth().offset(y = (-2).dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("${TimeFormat.monthDayChinese(date)} · ${TimeFormat.weekdayChinese(date)}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = LedgerInk)
        Text(summary, style = MaterialTheme.typography.labelLarge, color = LedgerMuted)
    }
}

@Composable
private fun TransactionRow(
    item: TransactionEntity,
    /** 可选分类列表：分类徽标、右侧标签、展开后的胶囊都要用它还原「这笔到底属于谁」。 */
    options: List<CategoryOption>,
    onEditCategory: () -> Unit,
    onConfirm: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    // 自定义分类优先：它的 category 列是兜底的「其他」，按它显示每笔都会变成「其他」。
    val option = CategoryOption.resolve(item.customCategoryId, item.category, options)
    // 推测只在「系统给的、用户还没确认」时成立；自定义分类是用户亲手选的，永远不算推测。
    val suggested = item.category != null && !item.confirmedByUser
    // 白色账单区显示的是「这笔钱给了谁」：有商户就显示商户（用户认得的正是它），
    // 没有则退回备注，再没有就显示占位文案。**不拿分类名冒充商户**——
    // 分类已经由左边的方块和右侧的小字表达了，再拿它填商户位只会让人以为读到了商户。
    val merchant = item.merchant?.takeIf { it.isNotBlank() }
    val note = item.note?.takeIf { it.isNotBlank() }
    val title = merchant ?: note ?: MERCHANT_PLACEHOLDER
    val titleIsPlaceholder = merchant == null && note == null
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.height(62.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CategoryOptionBadge(option, modifier = Modifier.clickable(onClick = onEditCategory), size = 38.dp)
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                // 长商户名省略显示：行宽是有限的，宁可截断名字也不能把金额挤出屏幕。
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    // 占位文案用弱色，免得「待补充商户」看起来像一个真的商户名。
                    color = if (titleIsPlaceholder) LedgerMuted else LedgerInk,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${TimeFormat.clock(item.occurredAt)} · " + (if (item.sourcePackage == TransactionRepository.MANUAL_SOURCE) "手动" else "自动记账") + (if (suggested) " · 推测" else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = LedgerMuted,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(signedAmount(item), style = MaterialTheme.typography.bodySmall, color = amountColor(item.transactionType))
                Text(option?.name ?: "未分类", style = MaterialTheme.typography.bodySmall, color = LedgerMuted)
            }
        }
        if (expanded) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CategoryChip(option, suggested, item.categoryOrigin, onEditCategory)
                if (suggested) TextButton(onClick = onConfirm) { Text("确认分类") }
                if (item.note != null) KeyValueRow("备注", item.note)
                if (item.rawNotificationText.isNotEmpty()) KeyValueRow("通知原文", item.rawNotificationText)
                // 详情里要能看全：列表里被省略的长商户名在这里完整显示；确实是空的就说清楚是「待补充」。
                KeyValueRow("商户", merchant ?: MERCHANT_PLACEHOLDER)
                // 来源显示可读名称（微信 / 支付宝 / 银行）；技术包名留在调试日志页，日常界面不出现。
                KeyValueRow("来源", SourceName.of(item.sourcePackage))
                KeyValueRow("指纹", item.fingerprint)
                Row {
                    TextButton(onClick = onEdit) { Text("编辑账单") }
                    TextButton(onClick = onDelete) { Text("删除账单") }
                }
            }
        }
    }
}

private fun signedAmount(item: TransactionEntity): String = when (item.transactionType) {
    TransactionType.INCOME, TransactionType.REFUND -> "+" + LedgerMoney.display(item.amount)
    else -> "-" + LedgerMoney.display(item.amount)
}

@Composable
private fun amountColor(type: TransactionType): Color = when (type) {
    TransactionType.INCOME -> LedgerGreen
    TransactionType.REFUND -> LedgerRose
    TransactionType.TRANSFER -> LedgerMuted
    TransactionType.EXPENSE -> LedgerMuted
}

@Composable
private fun EditBillDialog(item: TransactionEntity, onSave: (String, String) -> Unit, onDismiss: () -> Unit) {
    var amount by remember(item.id) { mutableStateOf(item.amount.toPlainString()) }
    var merchant by remember(item.id) { mutableStateOf(item.merchant.orEmpty()) }
    val valid = runCatching { TransactionRepository.parseAmount(amount) }.isSuccess
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑账单") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("金额（元）") },
                    singleLine = true,
                    isError = !valid,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal,
                    ),
                    supportingText = { Text("大于 0，最多两位小数") },
                )
                androidx.compose.material3.OutlinedTextField(
                    value = merchant,
                    onValueChange = { merchant = it },
                    label = { Text("商户（可留空）") },
                    singleLine = true,
                    supportingText = { Text("清空后不会再被自动补全覆盖") },
                )
                Text("原始通知保留。修改金额后，尚未确认的分类会清除；已确认分类和学习规则保持不变。")
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onSave(amount, merchant) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * 分类标签。三种状态在视觉上必须分得开：
 *
 * - 未分类 —— 还没定，用错误色提示需要处理
 * - 推测 —— 系统猜的，用次要色 + 「推测」字样，绝不能和已确认长得一样
 * - 已确认 —— 用户自己定的
 */
@Composable
private fun CategoryChip(
    option: CategoryOption?,
    suggested: Boolean,
    origin: String,
    onClick: () -> Unit,
) {
    val label = when {
        option == null -> "未分类"
        suggested -> "${option.name} · " + when (origin) {
            "AUTO_RULE" -> "自动归类"
            "RULE" -> "规则推测"
            "LEARNED" -> "历史习惯"
            "MERCHANT" -> "历史商户推测"
            "KEYWORD" -> "关键词推测"
            "LEGACY" -> "旧版待复核"
            else -> "推测"
        }
        else -> "${option.name} · 已确认"
    }
    val container = when {
        option == null -> MaterialTheme.colorScheme.errorContainer
        suggested -> MaterialTheme.colorScheme.secondaryContainer
        else -> AssistChipDefaults.assistChipColors().containerColor
    }

    AssistChip(
        onClick = onClick,
        label = { Text(label) },
        colors = AssistChipDefaults.assistChipColors(containerColor = container),
    )
}

/**
 * 改分类对话框。
 *
 * 数据源是统一的 [CategoryOption] 列表（内置 + 自定义），末尾另加「新建分类」入口，
 * 所以这里不再写死 [Category.entries]——否则新建完的分类在这个入口里根本看不见。
 *
 * 「用于以后同金额」这一项对自定义分类不成立：规则的目标分类只能是内置分类，
 * 打勾却什么都不做等于骗用户，所以选中自定义分类时直接把这段文案换成说明。
 */
@Composable
private fun CategoryPickerDialog(
    current: CategoryOption?,
    options: List<CategoryOption>,
    onPick: (CategoryOption, Boolean) -> Unit,
    onCreateCategory: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var learn by remember { mutableStateOf(false) }
    val picksCustomRules = current?.customId != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择分类") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (picksCustomRules) {
                    Text(
                        "自定义分类暂不支持「以后同金额、同时段都用它」的规则，本次只修改这一笔。",
                        style = MaterialTheme.typography.bodySmall,
                        color = LedgerMuted,
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = learn, onCheckedChange = { learn = it })
                        Text("用于以后同金额、同时段的消费")
                    }
                    Text("勾选后会替换同条件的旧规则；不勾选只修改这一笔。")
                }
                options.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { option ->
                            FilterChip(
                                selected = option == current,
                                onClick = { onPick(option, learn) },
                                label = { Text(option.name) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                TextButton(onClick = onCreateCategory, modifier = Modifier.fillMaxWidth()) {
                    Text("＋ 新建分类", color = LedgerGreen)
                }
            }
        },
        confirmButton = {
            if (current != null) {
                TextButton(onClick = onClear) { Text("清除分类") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
