package com.autoledger.ui.rules

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autoledger.data.local.CategoryRuleEntity
import com.autoledger.data.model.TimeBucket
import com.autoledger.ui.ledger.LedgerViewModel
import com.autoledger.util.MoneyFormat

@Composable
fun RulesScreen(onBack: () -> Unit, model: LedgerViewModel = viewModel(factory = LedgerViewModel.Factory)) {
    val rules by model.rules.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<CategoryRuleEntity?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { TextButton(onClick = onBack) { Text("返回设置") } }
        item { Text("分类规则", style = MaterialTheme.typography.headlineSmall) }
        item { Text("规则只为新账单提供推测，仍需逐笔确认。删除规则不改变已有账单；没有规则时仍可能出现内置建议。") }
        error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        if (rules.isEmpty()) item { Text("还没有规则。在账单中选择分类，勾选“用于以后同金额、同时段的消费”即可创建。") }
        items(rules, key = { it.id }) { rule ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${MoneyFormat.display(rule.amountText.toBigDecimal())} → ${rule.category.label}", style = MaterialTheme.typography.titleMedium)
                    Text(when (rule.timeBucket) {
                        TimeBucket.MORNING -> "早间 05:00–10:59"
                        TimeBucket.NOON -> "午间 11:00–13:59"
                        TimeBucket.AFTERNOON -> "下午 14:00–17:59"
                        TimeBucket.EVENING -> "晚间 18:00–次日 04:59"
                    })
                    TextButton(onClick = { deleting = rule }) { Text("删除规则") }
                }
            }
        }
    }
    deleting?.let { rule ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除这条规则？") },
            text = { Text("以后的消费不再匹配此规则，已有账单保持不变。") },
            confirmButton = { TextButton(onClick = { model.deleteRule(rule); deleting = null }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } })
    }
}
