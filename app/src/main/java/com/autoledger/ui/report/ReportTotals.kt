package com.autoledger.ui.report

import com.autoledger.data.local.CustomCategoryEntity
import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.CategoryOption
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.LocalDate

/**
 * 单月收支合计。月报、年报、明细页头部共用同一套口径（PRODUCT_UI_PLAN.md「统计口径」）：
 *
 * - 收入 = `INCOME` 之和；支出 = `EXPENSE` 之和（**毛支出**）；退款单列。
 * - 结余 = 收入 − 支出 + 退款：退款是「支出减少」而不是「新收入」，把它并进收入会让
 *   退款和工资混在一行，对账时说不清（两参考项目都犯这个错）。
 * - `TRANSFER` 不进收支也不进结余——自己转自己是资金挪移，进出都算会双向虚增。
 * - 待确认（pending 表）不在 [rows] 里，天然不参与，正是预算和汇总要的语义。
 */
data class MonthTotals(
    val income: BigDecimal,
    val expense: BigDecimal,
    val refund: BigDecimal,
    val transfer: BigDecimal,
    val count: Int,
) {
    val balance: BigDecimal get() = income - expense + refund

    companion object {
        val EMPTY = MonthTotals(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0)

        fun of(rows: List<TransactionEntity>): MonthTotals = MonthTotals(
            income = rows.sumOfType(TransactionType.INCOME),
            expense = rows.sumOfType(TransactionType.EXPENSE),
            refund = rows.sumOfType(TransactionType.REFUND),
            transfer = rows.sumOfType(TransactionType.TRANSFER),
            count = rows.size,
        )

        /** 该月 1 日 00:00（本地时区），范围查询的包含下界。 */
        fun startOfMonth(month: YearMonth, zone: ZoneId = ZoneId.systemDefault()): Long =
            month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

        /** 下月 1 日 00:00（本地时区），范围查询的排他上界。 */
        fun endOfMonth(month: YearMonth, zone: ZoneId = ZoneId.systemDefault()): Long =
            month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }
}

/** 金额求和只用 BigDecimal 累加：金额以字符串落库，SQL 的 SUM 对它无效。 */
internal fun List<TransactionEntity>.totalAmount(): BigDecimal =
    fold(BigDecimal.ZERO) { acc, row -> acc + row.amount }

internal fun List<TransactionEntity>.sumOfType(type: TransactionType): BigDecimal =
    filter { it.transactionType == type }.totalAmount()

internal fun List<TransactionEntity>.inRange(start: Long, end: Long): List<TransactionEntity> =
    filter { it.occurredAt >= start && it.occurredAt < end }

/**
 * 分类占比切片。
 *
 * 存的是**解析后的** [CategoryOption]：自定义分类的账单在这里已经是它自己，
 * 而不是兜底的「其他」——否则两个不同的自定义分类会被并成一行。
 * `null` 表示未分类，也要有一行：未分类比例大本身就是待办信号。
 */
data class CategorySlice(
    val option: CategoryOption?,
    val amount: BigDecimal,
    val count: Int,
)

/** 按日的支出合计，给趋势图用。 */
data class DailyAmount(val date: LocalDate, val amount: BigDecimal)

/** 指定类型按日合计（升序），统计页与月报共用。 */
fun dailyTotals(
    rows: List<TransactionEntity>,
    type: TransactionType,
    zone: ZoneId = ZoneId.systemDefault(),
): List<DailyAmount> = rows
    .filter { it.transactionType == type }
    .groupBy { Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate() }
    .map { (date, list) -> DailyAmount(date, list.totalAmount()) }
    .sortedBy { it.date }

/**
 * 月账单：月合计 + 分类占比 + 支出排行 + 按日趋势。
 * 全部从月内行一次算出，纯函数、可单测。
 */
data class MonthReport(
    val month: YearMonth,
    val totals: MonthTotals,
    /** 上个月支出，用于「较上月」对比。上个月没数据就是 0。 */
    val prevExpense: BigDecimal,
    val categories: List<CategorySlice>,
    /** 支出 Top N（当前 5）。 */
    val top: List<TransactionEntity>,
    val daily: List<DailyAmount>,
) {
    /** 支出较上月的变化额，正数表示这个月花得更多。 */
    val expenseChange: BigDecimal get() = totals.expense - prevExpense

    companion object {
        fun of(
            month: YearMonth,
            rows: List<TransactionEntity>,
            prevExpense: BigDecimal,
            zone: ZoneId = ZoneId.systemDefault(),
            customCategories: List<CustomCategoryEntity> = emptyList(),
        ): MonthReport {
            val expenseRows = rows.filter { it.transactionType == TransactionType.EXPENSE }
            val index = CategoryOption.customIndex(customCategories)
            val categories = expenseRows
                .groupBy { CategoryOption.forTransaction(it, index) }
                .map { (option, list) -> CategorySlice(option, list.totalAmount(), list.size) }
                .sortedByDescending { it.amount }
            val daily = dailyTotals(rows, TransactionType.EXPENSE, zone)
            return MonthReport(
                month = month,
                totals = MonthTotals.of(rows),
                prevExpense = prevExpense,
                categories = categories,
                top = expenseRows.sortedByDescending { it.amount }.take(5),
                daily = daily,
            )
        }
    }
}

/**
 * 某一年的年报：年合计 + 12 个月的逐月合计（index 0 = 1 月）。
 * 空月是 [MonthTotals.EMPTY]，不是缺失元素——年报列表永远正好 12 行，UI 不用补洞。
 */
data class YearReport(
    val year: Int,
    val months: List<MonthTotals>,
) {
    init {
        require(months.size == 12) { "年报必须正好覆盖 12 个月" }
    }

    val income: BigDecimal get() = months.fold(BigDecimal.ZERO) { acc, m -> acc + m.income }
    val expense: BigDecimal get() = months.fold(BigDecimal.ZERO) { acc, m -> acc + m.expense }
    val refund: BigDecimal get() = months.fold(BigDecimal.ZERO) { acc, m -> acc + m.refund }
    val balance: BigDecimal get() = income - expense + refund

    companion object {
        fun of(rows: List<TransactionEntity>, year: Int, zone: ZoneId = ZoneId.systemDefault()): YearReport {
            val buckets = Array(12) { mutableListOf<TransactionEntity>() }
            rows.forEach { row ->
                // 不用 LocalDate.ofInstant：那是 Java 9 API，Android 要 API 34 才有，minSdk 26 跑不了。
                val date = Instant.ofEpochMilli(row.occurredAt).atZone(zone).toLocalDate()
                if (date.year == year) buckets[date.monthValue - 1] += row
            }
            return YearReport(year, buckets.map { MonthTotals.of(it) })
        }
        /** 该年 1 月 1 日 00:00 的时间戳（本地时区），给 DAO 范围查询用。 */
        fun startOfYear(year: Int, zone: ZoneId = ZoneId.systemDefault()): Long =
            YearMonth.of(year, 1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

        /** 下一年 1 月 1 日 00:00（本地时区），即范围查询的排他上界。 */
        fun endOfYear(year: Int, zone: ZoneId = ZoneId.systemDefault()): Long =
            YearMonth.of(year + 1, 1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }
}
