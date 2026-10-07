package com.autoledger.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.autoledger.ui.report.DailyAmount

/**
 * 极简按日趋势：Canvas 上画圆角柱，按最大值归一。
 * 刻意不引入图表库——个人记账的趋势图不需要交互缩放，自绘足够且不添依赖。
 */
@Composable
fun DailyTrendChart(daily: List<DailyAmount>, modifier: Modifier = Modifier) {
    if (daily.isEmpty()) return
    val maxAmount = daily.maxOf { it.amount }
    val barColor = MaterialTheme.colorScheme.primary
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(96.dp)) {
                val slot = size.width / daily.size
                val barWidth = slot * 0.6f
                daily.forEachIndexed { index, day ->
                    val barHeight = if (maxAmount.signum() == 0) 0f else {
                        (day.amount.toDouble() / maxAmount.toDouble()).toFloat() * (size.height - 8f)
                    }
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(index * slot + (slot - barWidth) / 2f, size.height - barHeight),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(4f, 4f),
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = daily.first().date.let { "${it.monthValue}/${it.dayOfMonth}" },
                    style = MaterialTheme.typography.labelSmall,
                    color = textColor,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = daily.last().date.let { "${it.monthValue}/${it.dayOfMonth}" },
                    style = MaterialTheme.typography.labelSmall,
                    color = textColor,
                )
            }
        }
    }
}
