package com.autoledger.ui.autocategory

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autoledger.data.local.AutoCategoryRuleEntity
import com.autoledger.ui.common.LedgerSwitch
import com.autoledger.ui.common.ReferenceCard
import com.autoledger.ui.common.ScreenHeader
import com.autoledger.ui.theme.LedgerGreen
import com.autoledger.ui.theme.LedgerInk
import com.autoledger.ui.theme.LedgerMuted

/**
 * 自动归类规则列表页。
 *
 * 这是「用户写死的分类指令」的唯一管理入口。列表顺序就是匹配顺序
 * （见 [com.autoledger.classify.AutoCategoryRuleMatcher.ordered]），
 * 所以卡片按数据库返回顺序渲染，不额外重排——用户看到的顺序 = 实际生效的顺序。
 */
@Composable
fun AutoCategoryRulesScreen(
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onEdit: (Long) -> Unit,
    viewModel: AutoCategoryRulesViewModel = viewModel(factory = AutoCategoryRulesViewModel.Factory),
) {
    val rules by viewModel.rules.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<AutoCategoryRuleEntity?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ScreenHeader(
                title = "自动归类",
                onBack = onBack,
                actions = {
                    Text(
                        "＋ 新增规则",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = LedgerGreen,
                        modifier = Modifier
                            .clickable(onClick = onCreate)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                },
            )
        }
        item {
            Text(
                "根据来源、商户或交易文本自动分配分类。命中规则就直接采用，" +
                    "不再走历史商户与关键词；删除与停用都只影响之后的新账单。",
                style = MaterialTheme.typography.bodySmall,
                color = LedgerMuted,
            )
        }
        error?.let { item { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } }

        if (rules.isEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(top = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("还没有自动归类规则", style = MaterialTheme.typography.titleMedium, color = LedgerInk)
                    Text(
                        "在明细里把一笔「未分类」改成某个分类时，也可以顺手为它创建规则。",
                        style = MaterialTheme.typography.bodySmall,
                        color = LedgerMuted,
                        modifier = Modifier.padding(horizontal = 24.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
        }

        items(rules, key = { it.id }) { rule ->
            RuleCard(
                rule = rule,
                onEdit = { onEdit(rule.id) },
                onDelete = { deleting = rule },
                onToggle = { viewModel.setEnabled(rule.id, it) },
            )
        }
    }

    deleting?.let { rule ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除自动归类规则？") },
            text = { Text("删除后不会修改历史账单，只影响之后的新自动记账。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(rule.id)
                    deleting = null
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun RuleCard(
    rule: AutoCategoryRuleEntity,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val active = rule.enabled
    ReferenceCard(radius = 20.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    rule.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (active) LedgerInk else LedgerMuted,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (active) "启用" else "停用",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) LedgerGreen else LedgerMuted,
                    modifier = Modifier.padding(end = 8.dp),
                )
                LedgerSwitch(checked = active, onCheckedChange = onToggle)
            }

            Text(
                "${rule.matchField.label} · ${rule.matchType.label} · ${rule.matchValue}",
                style = MaterialTheme.typography.bodySmall,
                color = LedgerMuted,
            )
            Text(
                "${rule.transactionDirection.label} → ${rule.targetCategory.label}",
                style = MaterialTheme.typography.bodyMedium,
                color = if (active) LedgerInk else LedgerMuted,
                fontWeight = FontWeight.SemiBold,
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onEdit) { Text("编辑", color = LedgerGreen) }
                TextButton(onClick = onDelete) { Text("删除", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
