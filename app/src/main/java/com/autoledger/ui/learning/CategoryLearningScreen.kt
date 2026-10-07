package com.autoledger.ui.learning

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autoledger.classify.CategoryLearningPolicy
import com.autoledger.classify.MerchantCategoryPreference
import com.autoledger.data.model.TransactionType
import com.autoledger.ui.common.ReferenceCard
import com.autoledger.ui.common.ScreenHeader
import com.autoledger.ui.theme.LedgerGreen
import com.autoledger.ui.theme.LedgerGreenSoft
import com.autoledger.ui.theme.LedgerInk
import com.autoledger.ui.theme.LedgerLine
import com.autoledger.ui.theme.LedgerMuted
import com.autoledger.ui.theme.LedgerOrange
import com.autoledger.ui.theme.LedgerPurple

/**
 * 分类学习管理页。
 *
 * 告诉用户「系统对你的了解」，并让他能随时否掉其中任何一条。没有这个页面，
 * 学习就是一个黑箱：分类被自动套用时，用户既不知道为什么，也无从纠正。
 *
 * 页面上**不出现置信度小数**——「0.8333」对普通用户没有意义，
 * 只给「高可信 / 学习中 / 存在冲突」三档人话。
 */
@Composable
fun CategoryLearningScreen(
    onBack: () -> Unit,
    viewModel: CategoryLearningViewModel = viewModel(factory = CategoryLearningViewModel.Factory),
) {
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    var detail by remember { mutableStateOf<MerchantCategoryPreference?>(null) }
    var confirmingClear by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenHeader(title = "分类学习", onBack = onBack) }
        item {
            Text(
                "你在明细里手动改过的分类会被记下来。同一个交易对方反复选同一类，之后遇到它就会自动归类；" +
                    "如果你自己也常改来改去，系统不会替你决定。全部数据只保存在本机。",
                style = MaterialTheme.typography.bodySmall,
                color = LedgerMuted,
            )
        }
        if (message.isNotBlank()) {
            item { Text(message, style = MaterialTheme.typography.bodySmall, color = LedgerGreen) }
        }

        if (preferences.isEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(top = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("还没有学到任何习惯", style = MaterialTheme.typography.titleMedium, color = LedgerInk)
                    Text(
                        "在明细里把一笔账单的分类改成你想要的那一类，改过的交易对方会出现在这里。",
                        style = MaterialTheme.typography.bodySmall,
                        color = LedgerMuted,
                        modifier = Modifier.padding(horizontal = 24.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
        } else {
            items(preferences, key = { it.merchantNormalized to it.direction }) { preference ->
                LearnedMerchantCard(preference) { detail = preference }
            }
            item {
                TextButton(onClick = { confirmingClear = true }) { Text("清除所有分类学习记录") }
            }
        }
    }

    detail?.let { preference ->
        AlertDialog(
            onDismissRequest = { detail = null },
            title = { Text(preference.merchantNormalized) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${preference.direction.label()}方向 · 共 ${preference.totalEvidence} 次选择")
                    Text("${preference.topCategory.label} ${preference.topCount} 次")
                    preference.secondCategory?.let { Text("${it.label} ${preference.secondCount} 次") }
                    Text(preference.level.label() + "：" + when (preference.level) {
                        CategoryLearningPolicy.Level.HIGH -> "之后遇到这个交易对方会直接归到${preference.topCategory.label}"
                        CategoryLearningPolicy.Level.CONFLICT -> "你的选择前后不一致，系统不会自动分类"
                        CategoryLearningPolicy.Level.MEDIUM -> "证据还不够稳，暂时只作为参考"
                        CategoryLearningPolicy.Level.LEARNING -> "还在观察，攒够 3 次一致才会自动分类"
                    }, style = MaterialTheme.typography.bodySmall, color = LedgerMuted)
                    Text("「忘记」只删除这条学习记录，不会改动任何账单。", style = MaterialTheme.typography.bodySmall, color = LedgerMuted)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.forget(preference.merchantNormalized)
                    detail = null
                }) { Text("忘记这个交易对方") }
            },
            dismissButton = { TextButton(onClick = { detail = null }) { Text("关闭") } },
        )
    }

    if (confirmingClear) {
        AlertDialog(
            onDismissRequest = { confirmingClear = false },
            title = { Text("清除所有分类学习记录？") },
            text = { Text("只删除系统学到的分类习惯。账单、自动归类规则、预算与统计都不会改动。清除后需要重新手动分类若干次，系统才会重新学会。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearAll()
                    confirmingClear = false
                }) { Text("清除") }
            },
            dismissButton = { TextButton(onClick = { confirmingClear = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun LearnedMerchantCard(preference: MerchantCategoryPreference, onClick: () -> Unit) {
    ReferenceCard(radius = 20.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(preference.merchantNormalized, style = MaterialTheme.typography.titleSmall, color = LedgerInk)
                Text(
                    "${preference.topCategory.label} · ${preference.totalEvidence} 次${preference.direction.label()}记录",
                    style = MaterialTheme.typography.bodySmall,
                    color = LedgerMuted,
                )
            }
            LevelChip(preference.level)
        }
    }
}

@Composable
private fun LevelChip(level: CategoryLearningPolicy.Level) {
    val container: Color = when (level) {
        CategoryLearningPolicy.Level.HIGH -> LedgerGreenSoft
        CategoryLearningPolicy.Level.CONFLICT -> LedgerOrange
        CategoryLearningPolicy.Level.MEDIUM -> LedgerPurple
        CategoryLearningPolicy.Level.LEARNING -> LedgerLine
    }
    val ink: Color = when (level) {
        CategoryLearningPolicy.Level.HIGH -> LedgerGreen
        CategoryLearningPolicy.Level.CONFLICT -> Color(0xFF8A4B1F)
        CategoryLearningPolicy.Level.MEDIUM -> Color(0xFF5B4A7D)
        CategoryLearningPolicy.Level.LEARNING -> LedgerMuted
    }
    Text(
        level.label(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = ink,
        modifier = Modifier
            .background(container, RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    )
}

private fun TransactionType.label(): String = when (this) {
    TransactionType.EXPENSE -> "支出"
    TransactionType.INCOME -> "收入"
    TransactionType.REFUND -> "退款"
    TransactionType.TRANSFER -> "转账"
}
