package com.autoledger.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autoledger.data.model.TransactionType
import com.autoledger.ui.common.CategoryBadge
import com.autoledger.ui.common.CategoryOptionBadge
import com.autoledger.ui.common.ReferenceCard
import com.autoledger.ui.common.DailyTrendChart
import com.autoledger.ui.common.LedgerMoney
import com.autoledger.ui.common.SegmentedControl
import com.autoledger.ui.common.categoryTint
import com.autoledger.ui.theme.LedgerInk
import com.autoledger.ui.theme.LedgerMuted
import com.autoledger.util.MoneyFormat

/**
 * 统计页（分析视角）：收入/支出切换、分类金额与笔数、每日趋势、分类确认状态分布。
 * 月/年总览在「账单」页；这里回答的是「钱花在哪类、哪些分类还没确认」。
 */
@Composable
fun StatsScreen(model: StatsViewModel = viewModel(factory = StatsViewModel.Factory)) {
    val month by model.month.collectAsStateWithLifecycle()
    val summary by model.summary.collectAsStateWithLifecycle()
    val direction by model.currentDirection.collectAsStateWithLifecycle()
    val slices by model.slices.collectAsStateWithLifecycle()
    val daily by model.daily.collectAsStateWithLifecycle()

    LazyColumn(
        Modifier.fillMaxSize().background(com.autoledger.ui.theme.LedgerCanvas),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("统计", style = MaterialTheme.typography.headlineSmall, color = LedgerInk, modifier = Modifier.weight(1f))
                IconButtonMonth(onPrevious = { model.shiftMonth(-1) }, onNext = { model.shiftMonth(1) }, label = "${month.year}年${month.monthValue}月", onLabel = model::currentMonth)
            }
        }
        item {
            SegmentedControl(
                labels = listOf("支出", "收入"),
                selectedIndex = if (direction == TransactionType.EXPENSE) 0 else 1,
                onSelect = { index -> model.setDirection(if (index == 0) TransactionType.EXPENSE else TransactionType.INCOME) },
            )
        }
        item {
            ReferenceCard(radius = 20.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 15.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "本月${if (direction == TransactionType.EXPENSE) "支出" else "收入"} · ${summary.count}笔",
                        style = MaterialTheme.typography.bodyMedium,
                        color = LedgerMuted,
                    )
                    Text(LedgerMoney.display(summary.total), style = MaterialTheme.typography.headlineMedium, color = LedgerInk)
                }
            }
        }
        if (slices.isEmpty()) {
            item {
                Text(
                    "这个月还没有${if (direction == TransactionType.EXPENSE) "支出" else "收入"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = LedgerMuted,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        } else {
            item(key = "donut-card") {
                ReferenceCard(radius = 20.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            DonutChart(slices.map { it.amount }, slices.map { categoryTint(it.option) }, 150.dp)
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(if (direction == TransactionType.EXPENSE) "总支出" else "总收入", style = MaterialTheme.typography.bodySmall, color = LedgerMuted)
                                Text(
                                    LedgerMoney.display(summary.total),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = LedgerInk,
                                )
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            slices.take(4).forEach { slice ->
                                LegendRow(categoryTint(slice.option), slice.option?.name ?: "未分类", slice.amount, slice.count)
                            }
                        }
                    }
                }
            }
            item(key = "rank-card") {
                ReferenceCard(radius = 20.dp) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("分类排行", style = MaterialTheme.typography.titleSmall, color = LedgerInk)
                        Text("金额 / 占比", style = MaterialTheme.typography.bodySmall, color = LedgerMuted)
                    }
                    slices.forEachIndexed { index, slice ->
                        SliceRow(slice, summary.total)
                        if (index < slices.lastIndex) {
                            androidx.compose.material3.HorizontalDivider(
                                Modifier.padding(start = 16.dp, end = 16.dp),
                                thickness = 1.dp,
                                color = com.autoledger.ui.theme.LedgerLine,
                            )
                        }
                    }
                }
            }
            if (direction == TransactionType.EXPENSE) {
                item { HorizontalDividerSpacer() }
                item { Text("分类确认状态", style = MaterialTheme.typography.titleSmall) }
                item { StatLine("已确认", MoneyFormat.display(summary.total - summary.pending - summary.unclassified)) }
                item { StatLine("待确认（含推测）", MoneyFormat.display(summary.pending)) }
                item { StatLine("未分类", MoneyFormat.display(summary.unclassified)) }
                item {
                    Text(
                        "推测分类不会自动算数：确认状态分布能看出这个月有多少笔还没定。占比以本月该类型总额为分母。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (daily.size >= 2) {
                item { Text("每日趋势", style = MaterialTheme.typography.titleSmall) }
                item { DailyTrendChart(daily) }
            }
        }
    }
}

@Composable
private fun HorizontalDividerSpacer() {
    androidx.compose.material3.HorizontalDivider()
}

@Composable
private fun SliceRow(slice: com.autoledger.ui.report.CategorySlice, total: java.math.BigDecimal) {
    val fraction = if (total.signum() == 0) 0f else slice.amount.divide(total, 4, java.math.RoundingMode.HALF_UP).toFloat().coerceIn(0f, 1f)
    val tint = categoryTint(slice.option)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CategoryOptionBadge(slice.option, size = 38.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(slice.option?.name ?: "未分类", style = MaterialTheme.typography.bodyMedium, color = LedgerInk, modifier = Modifier.weight(1f))
                Text(LedgerMoney.display(slice.amount), style = MaterialTheme.typography.bodyMedium, color = LedgerInk, fontWeight = FontWeight.SemiBold)
            }
            androidx.compose.material3.LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(4.dp), color = tint, trackColor = tint.copy(alpha = .12f))
        }
    }
}

@Composable
private fun IconButtonMonth(onPrevious: () -> Unit, onNext: () -> Unit, label: String, onLabel: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.IconButton(onClick = onPrevious, modifier = Modifier.size(32.dp)) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, tint = LedgerMuted) }
        Text(label, modifier = Modifier.clickable(onClick = onLabel), style = MaterialTheme.typography.labelLarge, color = LedgerInk)
        androidx.compose.material3.IconButton(onClick = onNext, modifier = Modifier.size(32.dp)) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = LedgerMuted) }
    }
}

@Composable
private fun DonutChart(values: List<java.math.BigDecimal>, colors: List<Color>, diameter: androidx.compose.ui.unit.Dp = 174.dp) {
    Canvas(Modifier.size(diameter)) {
        val total = values.fold(java.math.BigDecimal.ZERO, java.math.BigDecimal::add)
        var start = -90f
        values.forEachIndexed { index, value ->
            val sweep = if (total.signum() == 0) 0f else value.divide(total, 6, java.math.RoundingMode.HALF_UP).toFloat() * 360f
            drawArc(color = colors[index], startAngle = start, sweepAngle = (sweep - 2.5f).coerceAtLeast(0f), useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(8.dp.toPx(), 8.dp.toPx()),
                size = Size(size.width - 16.dp.toPx(), size.height - 16.dp.toPx()), style = Stroke(width = 18.dp.toPx(), cap = StrokeCap.Round))
            start += sweep
        }
    }
}

@Composable
private fun LegendRow(color: Color, label: String, amount: java.math.BigDecimal, count: Int) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.bodySmall, color = LedgerInk, modifier = Modifier.padding(start = 7.dp).weight(1f))
        Text("${LedgerMoney.display(amount)} · ${count}笔", style = MaterialTheme.typography.bodySmall, color = LedgerMuted)
    }
}

@Composable
private fun StatLine(label: String, amount: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f))
        Text(amount)
    }
}
