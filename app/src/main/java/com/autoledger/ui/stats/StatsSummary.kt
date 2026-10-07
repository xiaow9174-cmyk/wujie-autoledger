package com.autoledger.ui.stats

import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.TransactionType
import com.autoledger.ui.report.totalAmount
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.YearMonth
import java.time.ZoneId

data class StatsSummary(val total: BigDecimal, val count: Int, val confirmed: Map<Category, BigDecimal>, val pending: BigDecimal, val unclassified: BigDecimal) {
    fun percent(amount: BigDecimal): String = if (total.signum() == 0) "0.0%" else
        amount.multiply(BigDecimal("100")).divide(total, 1, RoundingMode.HALF_UP).toPlainString() + "%"

    companion object {
        /**
         * 统计只针对**一个**交易类型：把收入和支出混进同一个总数没有意义，
         * 收入也不会有「支出分类」可言。默认支出，与历史行为一致。
         */
        fun of(
            rows: List<TransactionEntity>,
            month: YearMonth,
            zone: ZoneId = ZoneId.systemDefault(),
            type: TransactionType = TransactionType.EXPENSE,
        ): StatsSummary {
            val start = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val end = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val included = rows.filter {
                it.occurredAt >= start && it.occurredAt < end && it.transactionType == type
            }
            return StatsSummary(included.totalAmount(), included.size,
                included.filter { it.category != null && it.confirmedByUser }
                    .groupBy { requireNotNull(it.category) }.mapValues { it.value.totalAmount() },
                included.filter { it.category != null && !it.confirmedByUser }.totalAmount(),
                included.filter { it.category == null }.totalAmount())
        }
    }
}
