package com.autoledger.ui.stats

import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.TransactionType
import com.autoledger.data.model.Category
import java.math.BigDecimal
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class StatsSummaryTest {
    private val month = YearMonth.of(2026, 9)
    private val zone = ZoneId.of("Asia/Shanghai")
    private val start = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    private val end = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun row(amount: String, origin: String, category: Category? = Category.FOOD, time: Long = start) = TransactionEntity(
        amount = amount.toBigDecimal(), transactionType = TransactionType.EXPENSE, merchant = null, occurredAt = time, sourcePackage = "com.tencent.mm",
        sourceNotificationKey = "test", sourceNotificationId = 1, rawNotificationText = "test",
        category = category, userConfirmed = origin == "USER" || origin == "LEGACY", categoryOrigin = origin,
        fingerprint = "$amount-$time", createdAt = time)

    @Test fun separatesConfirmedGuessesLegacyAndUnclassified() {
        val result = StatsSummary.of(listOf(row("10.00", "USER"), row("20.00", "RULE"),
            row("5.00", "HEURISTIC"), row("5.00", "LEGACY"), row("10.00", "NONE", null)), month, zone)
        assertEquals(BigDecimal("50.00"), result.total)
        assertEquals(BigDecimal("10.00"), result.confirmed[Category.FOOD])
        assertEquals(BigDecimal("30.00"), result.pending)
        assertEquals(BigDecimal("10.00"), result.unclassified)
        assertEquals("60.0%", result.percent(result.pending))
    }
    @Test fun monthUsesInclusiveStartExclusiveEndAndExactMoney() {
        val result = StatsSummary.of(listOf(row("0.10", "USER"), row("0.20", "USER", time = end - 1),
            row("99.00", "USER", time = start - 1), row("99.00", "USER", time = end)), month, zone)
        assertEquals(BigDecimal("0.30"), result.total)
        assertEquals(2, result.count)
    }
    @Test fun emptyMonthDoesNotDivideByZero() {
        val result = StatsSummary.of(emptyList(), month, zone)
        assertEquals("0.0%", result.percent(BigDecimal.ZERO))
        assertEquals(0, result.count)
    }
    @Test fun expenseViewExcludesOtherTypesAndIncomeViewWorks() {
        val rows = listOf(
            row("10.00", "USER"),
            row("20.00", "USER", time = end - 1).copy(transactionType = TransactionType.INCOME),
            row("5.00", "NONE", null).copy(transactionType = TransactionType.TRANSFER),
        )
        val expense = StatsSummary.of(rows, month, zone)
        assertEquals(BigDecimal("10.00"), expense.total)
        assertEquals(1, expense.count)
        val income = StatsSummary.of(rows, month, zone, type = TransactionType.INCOME)
        assertEquals(BigDecimal("20.00"), income.total)
        assertEquals(1, income.count)
    }
}
