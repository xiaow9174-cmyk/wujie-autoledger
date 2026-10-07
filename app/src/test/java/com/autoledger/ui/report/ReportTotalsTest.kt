package com.autoledger.ui.report

import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class ReportTotalsTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun row(amount: String, type: TransactionType, date: LocalDate) = TransactionEntity(
        amount = BigDecimal(amount),
        transactionType = type,
        merchant = null,
        occurredAt = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
        sourcePackage = "com.tencent.mm",
        sourceNotificationKey = "key",
        sourceNotificationId = 1,
        rawNotificationText = "raw",
        category = null,
        userConfirmed = false,
        fingerprint = "$amount-$type-$date",
        createdAt = 0L,
    )

    @Test
    fun monthTotalsFollowTheDocumentedSemantics() {
        val totals = MonthTotals.of(
            listOf(
                row("100.00", TransactionType.EXPENSE, LocalDate.of(2026, 9, 10)),
                row("30.00", TransactionType.INCOME, LocalDate.of(2026, 9, 11)),
                row("12.00", TransactionType.REFUND, LocalDate.of(2026, 9, 12)),
                row("80.00", TransactionType.TRANSFER, LocalDate.of(2026, 9, 13)),
            ),
        )

        assertEquals(BigDecimal("100.00"), totals.expense)
        assertEquals(BigDecimal("30.00"), totals.income)
        assertEquals(BigDecimal("12.00"), totals.refund)
        assertEquals(BigDecimal("80.00"), totals.transfer)
        // 结余 = 收入 − 支出 + 退款；转账双向都不算。
        assertEquals(BigDecimal("-58.00"), totals.balance)
        assertEquals(4, totals.count)
    }

    @Test
    fun exactMoneyAccumulationWithoutFloatDrift() {
        val totals = MonthTotals.of(
            listOf(
                row("0.10", TransactionType.EXPENSE, LocalDate.of(2026, 9, 1)),
                row("0.20", TransactionType.EXPENSE, LocalDate.of(2026, 9, 2)),
            ),
        )
        assertEquals(BigDecimal("0.30"), totals.expense)
    }

    @Test
    fun yearReportBucketsByLocalMonthAndIgnoresOtherYears() {
        val report = YearReport.of(
            listOf(
                row("10.00", TransactionType.EXPENSE, LocalDate.of(2026, 1, 5)),
                row("20.00", TransactionType.EXPENSE, LocalDate.of(2026, 3, 25)),
                row("5.00", TransactionType.EXPENSE, LocalDate.of(2025, 12, 31)),
                row("7.00", TransactionType.EXPENSE, LocalDate.of(2027, 1, 1)),
                // 跨月边界：月末 23:59 属于当月，次月 00:00 属于下月。
                row("1.00", TransactionType.EXPENSE, LocalDate.of(2026, 2, 28)),
            ),
            year = 2026,
            zone = zone,
        )

        assertEquals(12, report.months.size)
        assertEquals(BigDecimal("10.00"), report.months[0].expense)
        assertEquals(BigDecimal("1.00"), report.months[1].expense)
        assertEquals(BigDecimal("20.00"), report.months[2].expense)
        assertEquals(BigDecimal("31.00"), report.expense)
        assertEquals(BigDecimal("-31.00"), report.balance)
    }

    @Test
    fun emptyMonthsArePresentNotMissing() {
        val report = YearReport.of(emptyList(), year = 2026, zone = zone)

        assertEquals(12, report.months.size)
        report.months.forEach { assertEquals(MonthTotals.EMPTY, it) }
        assertEquals(BigDecimal.ZERO, report.expense)
    }

    @Test
    fun yearBoundariesFollowLocalMidnight() {
        val start = YearReport.startOfYear(2026, zone)
        val end = YearReport.endOfYear(2026, zone)

        assertEquals(LocalDate.of(2026, 1, 1), Instant.ofEpochMilli(start).atZone(zone).toLocalDate())
        assertEquals(LocalDate.of(2027, 1, 1), Instant.ofEpochMilli(end).atZone(zone).toLocalDate())
        org.junit.Assert.assertTrue(end > start)
    }
}
