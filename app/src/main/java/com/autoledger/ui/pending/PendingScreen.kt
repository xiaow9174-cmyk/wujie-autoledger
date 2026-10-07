package com.autoledger.ui.pending

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autoledger.data.local.PendingTransactionEntity
import com.autoledger.data.model.TransactionType
import com.autoledger.notification.SourceName
import com.autoledger.ui.common.ScreenHeader
import com.autoledger.ui.ledger.LedgerViewModel
import com.autoledger.util.MoneyFormat
import com.autoledger.util.TimeFormat

/**
 * 待确认账单。
 *
 * 这些是解析器**没能完整读出**的通知：金额被截断、收支方向不明、格式没验证过。
 * 它们不会出现在账单列表里，也**不计入任何汇总**——直到用户在这里确认。
 *
 * 与「分类待确认」是两回事：那笔账已经确定存在，只是分类没定，在账单页处理。
 * 这里要回答的是更前置的问题：**这到底是不是一笔交易、金额是多少**。
 */
@Composable
fun PendingScreen(
    onBack: () -> Unit,
    model: LedgerViewModel = viewModel(factory = LedgerViewModel.Factory),
) {
    val items by model.pending.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    val rechecks by model.recheckResults.collectAsStateWithLifecycle()
    val notice by model.recheckNotice.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<PendingTransactionEntity?>(null) }
    var ignoring by remember { mutableStateOf<PendingTransactionEntity?>(null) }
    var booking by remember { mutableStateOf<PendingRecheckItem?>(null) }

    // 只显示仍在待确认里的建议：入账或忽略之后，对应卡片必须跟着消失，
    // 否则页面会留一张点了没反应的卡片。
    val activeRechecks = rechecks.filter { suggestion -> items.any { it.id == suggestion.pendingId } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenHeader(title = "待确认账单", onBack = onBack) }
        item {
            Text(
                "解析器没能完整读出这些通知。它们不进账单、也不计入统计，确认后才成为正式账单。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (items.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { model.recheckPending() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("重新识别未处理项")
                    }
                    Text(
                        "用现在的解析器重新判断这些通知。识别只在页面上给出建议、不改动任何记录，" +
                            "入账与忽略仍要你逐条确认。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        notice?.let { message ->
            item { Text(message, color = MaterialTheme.colorScheme.primary) }
        }
        error?.let { message ->
            item { Text(message, color = MaterialTheme.colorScheme.error) }
        }

        // 识别结果按四组展示，标签本身就是给用户看的结论。
        RecheckGroup.entries.forEach { group ->
            val groupItems = activeRechecks.filter { it.group == group }
            if (groupItems.isEmpty()) return@forEach
            item(key = "recheck-header-${group.name}") {
                Text(
                    text = "${group.label}（${groupItems.size}）",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            items(groupItems, key = { "recheck-${it.pendingId}" }) { suggestion ->
                RecheckCard(
                    suggestion = suggestion,
                    onBook = { booking = suggestion },
                    onIgnore = {
                        items.firstOrNull { row -> row.id == suggestion.pendingId }?.let { ignoring = it }
                    },
                )
            }
        }

        if (activeRechecks.isNotEmpty()) {
            item {
                Text(
                    "全部待确认项（下方仍可手动确认或忽略）",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }

        if (items.isEmpty()) {
            item {
                Text(
                    "没有待确认的账单。解析结果不完整时，通知会自动出现在这里。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        items(items, key = { it.id }) { item ->
            Card(Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        // 金额读不出来时如实说明，不显示一个猜测值。
                        text = item.amount?.let { MoneyFormat.display(it) } ?: "金额未读出",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(TimeFormat.full(item.occurredAt), style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = "需要确认：${item.reason}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = "通知原文：${item.rawNotificationText}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        // 来源显示可读名称（微信 / 支付宝 / 银行）。解析器标识留着——
                        // 它解释了「为什么没认出来」，而包名对用户没有任何用处。
                        //
                        // **两个版本号要写清楚**：`parserVersion` 是这条记录**生成当时**的规则版本，
                        // 括号里的才是现在装的这一版。只写前者会让测试者以为装的是旧包。
                        text = "来源 ${SourceName.of(item.sourcePackage)} · 记录由 ${item.parserId} " +
                            "v${item.parserVersion} 生成" +
                            PendingRecheck.currentParserLabel(item.sourcePackage)
                                ?.let { "（当前解析器 $it）" }.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { editing = item }) { Text("确认入账") }
                        TextButton(onClick = { ignoring = item }) { Text("忽略") }
                    }
                }
            }
        }
    }

    editing?.let { item ->
        ConfirmPendingDialog(
            item = item,
            onDismiss = { editing = null },
            onConfirm = { amount, type, merchant ->
                model.confirmPending(item.id, amount, type, merchant)
                editing = null
            },
        )
    }

    booking?.let { suggestion ->
        val row = items.firstOrNull { it.id == suggestion.pendingId }
        if (row != null) {
            ConfirmPendingDialog(
                item = row,
                suggestion = suggestion,
                onDismiss = { booking = null },
                onConfirm = { amount, type, merchant ->
                    model.confirmRecheckedPending(row.id, amount, type, merchant)
                    booking = null
                },
            )
        }
    }

    ignoring?.let { item ->
        AlertDialog(
            onDismissRequest = { ignoring = null },
            title = { Text("忽略这条通知？") },
            text = { Text("不会生成账单。如果它其实是一笔真实交易，这笔账就少了——稍后可以在账单页手动补录。") },
            confirmButton = {
                TextButton(onClick = { model.ignorePending(item.id); ignoring = null }) { Text("忽略") }
            },
            dismissButton = { TextButton(onClick = { ignoring = null }) { Text("取消") } },
        )
    }
}

/**
 * 一条重新识别结果。
 *
 * 只有 [RecheckGroup.CAN_BOOK] 给「按识别结果入账」、[RecheckGroup.SHOULD_IGNORE] 给「忽略」——
 * 另外两组没有可执行的结论，多一个按钮只会诱导用户去点一个没有依据的动作。
 */
@Composable
private fun RecheckCard(
    suggestion: PendingRecheckItem,
    onBook: () -> Unit,
    onIgnore: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when (suggestion.group) {
                RecheckGroup.CAN_BOOK -> {
                    val direction = suggestion.transactionType?.label() ?: "方向未知"
                    val identified = suggestion.amount?.let { MoneyFormat.display(it) } ?: "金额未知"
                    Text(
                        text = "识别为：$direction $identified",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    suggestion.merchant?.let { merchant ->
                        Text(
                            text = "交易对方：$merchant",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = suggestion.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    suggestion.currentParser?.let { parser ->
                        Text(
                            text = "由当前解析器 $parser 重新判定",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StoredAmountNote(suggestion)
                    TextButton(onClick = onBook) { Text("按识别结果入账") }
                }
                RecheckGroup.SHOULD_IGNORE -> {
                    Text(suggestion.reason, style = MaterialTheme.typography.bodyMedium)
                    suggestion.currentParser?.let { parser ->
                        Text(
                            text = "由当前解析器 $parser 重新判定",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onIgnore) { Text("忽略") }
                }
                RecheckGroup.STILL_UNCLEAR, RecheckGroup.NO_RAW_TEXT -> {
                    Text(
                        text = suggestion.reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "仍可在下方原卡片里手动确认或忽略。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * 这行待确认**自己已经存了金额**时，把两个数并排摆出来。
 *
 * 识别结果**绝不静默替换**已有金额：老金额可能来自增强识别或用户手工填写，
 * 覆盖它就是拿一个还没被确认的判断推翻用户已经做过的动作。两者不一致时用醒目色——
 * 用户按下确认前必须看见这个差异。
 */
@Composable
private fun StoredAmountNote(suggestion: PendingRecheckItem) {
    val stored = suggestion.storedAmount ?: return
    val storedText = MoneyFormat.display(stored)
    val identified = suggestion.amount
    if (identified != null && stored.compareTo(identified) == 0) {
        Text(
            text = "已有金额 $storedText，与识别结果一致。识别结果不会自动替换它，按下确认才入账。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        val identifiedText = identified?.let { MoneyFormat.display(it) } ?: "识别未给出金额"
        Text(
            text = "已有金额 $storedText，识别结果为 $identifiedText——两者不同，识别结果不会自动替换；" +
                "确认时以你在对话框里核对过的金额为准。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

/** 确认对话框顶部说明：识别结果是什么，以及已有金额会不会被换掉。 */
private fun bookingNote(suggestion: PendingRecheckItem): String {
    val direction = suggestion.transactionType?.label() ?: "方向未知"
    val identified = suggestion.amount?.let { MoneyFormat.display(it) } ?: "金额未知"
    val stored = suggestion.storedAmount ?: return "重新识别结果：$direction $identified。核对无误后计入账单。"
    val storedText = MoneyFormat.display(stored)
    return if (suggestion.amount != null && stored.compareTo(suggestion.amount) == 0) {
        "重新识别结果：$direction $identified，与已有金额 $storedText 一致。" +
            "识别结果不会自动替换已有金额，按下「计入账单」才入账。"
    } else {
        "已有金额 $storedText，重新识别结果：$direction $identified。" +
            "识别结果不会自动替换已有金额，按下「计入账单」才按下方输入入账。"
    }
}

/** 识别值与已有金额不一致（或识别没给出金额）时，说明文字必须醒目。 */
private fun bookingNoteEmphasized(suggestion: PendingRecheckItem): Boolean {
    val stored = suggestion.storedAmount ?: return false
    return suggestion.amount == null || stored.compareTo(suggestion.amount) != 0
}

@Composable
private fun ConfirmPendingDialog(
    item: PendingTransactionEntity,
    onDismiss: () -> Unit,
    onConfirm: (amount: String, type: TransactionType, merchant: String) -> Unit,
    /**
     * 「重新识别」给出的建议。非 null 时作为输入初值并显示说明——
     * **初值而已**：用户可以改，按了「计入账单」才算数。
     */
    suggestion: PendingRecheckItem? = null,
) {
    // 解析器读出的金额作为初值，用户可以直接改；读不出来就留空，由用户填。
    // 识别建议优先于行上已有的金额——但只体现在初值上，见 bookingNote 的说明。
    var amount by remember(item.id, suggestion) {
        mutableStateOf((suggestion?.amount ?: item.amount)?.setScale(2)?.toPlainString() ?: "")
    }
    // 方向不明时默认选中支出**只是输入框的初值**——用户必须按确认键，这个选择才算数。
    // 解析器不会替用户做这个决定（参考项目 Seamless 会在解析阶段默认按支出入库，那是错账）。
    var type by remember(item.id, suggestion) {
        mutableStateOf(suggestion?.transactionType ?: item.transactionType ?: TransactionType.EXPENSE)
    }
    var merchant by remember(item.id, suggestion) {
        mutableStateOf(suggestion?.merchant ?: item.merchant.orEmpty())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("确认这笔账单") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                suggestion?.let { s ->
                    Text(
                        text = bookingNote(s),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (bookingNoteEmphasized(s)) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                }
                Text(
                    "需要确认：${item.reason}",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = amount,
                    onValueChange = { if (it.isEmpty() || it.matches(Regex("^\\d{0,9}(\\.\\d{0,2})?$"))) amount = it },
                    label = { Text("金额") },
                    prefix = { Text("¥") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TransactionType.entries.forEach { candidate ->
                        FilterChip(
                            selected = type == candidate,
                            onClick = { type = candidate },
                            label = { Text(candidate.label()) },
                        )
                    }
                }
                OutlinedTextField(
                    value = merchant,
                    onValueChange = { merchant = it.take(40) },
                    label = { Text("商户（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "通知原文：${item.rawNotificationText}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(amount, type, merchant) }) { Text("计入账单") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun TransactionType.label(): String = when (this) {
    TransactionType.EXPENSE -> "支出"
    TransactionType.INCOME -> "收入"
    TransactionType.REFUND -> "退款"
    TransactionType.TRANSFER -> "转账"
}
