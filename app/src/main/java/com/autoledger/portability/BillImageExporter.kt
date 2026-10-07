package com.autoledger.portability

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.autoledger.data.local.CustomCategoryEntity
import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.CategoryOption
import com.autoledger.data.model.TransactionType
import com.autoledger.ui.report.MonthTotals
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode

/** Data-rendered image, never a screenshot. Only one bounded bitmap lives at a time. */
object BillImageExporter {
    const val WIDTH = 1080
    const val ROWS_PER_PAGE = 32
    fun pageCount(count: Int) = maxOf(1, (count + ROWS_PER_PAGE - 1) / ROWS_PER_PAGE)
    fun render(
        rows: List<TransactionEntity>,
        range: ExchangeRange,
        directory: File,
        budget: BigDecimal? = null,
        customCategories: List<CustomCategoryEntity> = emptyList(),
    ): List<File> {
        // 分组键同样要还原到真实分类：长图是给出去的，自定义分类被并进「其他」一眼就看得出来。
        val customIndex = CategoryOption.customIndex(customCategories)
        directory.mkdirs()
        val totals = MonthTotals.of(rows)
        val groups = rows.filter { it.transactionType == TransactionType.EXPENSE }
            .groupBy { (CategoryOption.forTransaction(it, customIndex)?.name ?: "未分类") + if (it.category != null && !it.confirmedByUser) "（推测）" else "" }
            .mapValues { (_, list) -> list.fold(BigDecimal.ZERO) { a, r -> a + r.amount } }
            .entries.sortedByDescending { it.value }.take(5)
        val pages = pageCount(rows.size)
        return (0 until pages).map { page ->
            val chunk = rows.subList((page*ROWS_PER_PAGE).coerceAtMost(rows.size), ((page+1)*ROWS_PER_PAGE).coerceAtMost(rows.size))
            val height = 1250 + chunk.size * 124
            val bitmap = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.rgb(250, 247, 239))
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                fun text(value: String, x: Float, y: Float, size: Float = 32f, green: Boolean = false) {
                    paint.color = if (green) Color.rgb(32, 118, 78) else Color.rgb(36, 44, 41)
                    paint.textSize = size; paint.typeface = if (size >= 45) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    var safe = value.replace('\n', ' ').replace('\r', ' ')
                    while (paint.measureText(safe) > WIDTH - x - 60 && safe.length > 1) safe = safe.dropLast(2) + "…"
                    canvas.drawText(safe, x, y, paint)
                }
                text("误解记账", 64f, 100f, 52f, true)
                text("${range.start} 至 ${range.endInclusive}", 64f, 160f)
                text("总支出 ¥${totals.expense.toPlainString()}", 64f, 264f, 58f, true)
                text("收入 ¥${totals.income}    结余 ¥${totals.balance}", 64f, 332f, 38f)
                text("退款 ¥${totals.refund} · 转账 ¥${totals.transfer}（不计收支）", 64f, 388f, 28f)
                text("共 ${rows.size} 笔 · 第 ${page + 1} / $pages 张", 64f, 446f, 28f)
                text(budget?.let { "所选完整月份预算 ¥${it.toPlainString()}" } ?: "预算按自然月计算，本范围不展示预算", 64f, 508f, 28f)
                if (budget != null && budget.signum() > 0) {
                    val percent = totals.expense.multiply(BigDecimal("100")).divide(budget, 1, RoundingMode.HALF_UP)
                    text("预算使用 $percent% · 剩余 ¥${budget - totals.expense}", 64f, 550f, 28f)
                }
                text("分类支出 TOP 5", 64f, 624f, 38f, true)
                groups.forEachIndexed { i, entry ->
                    val percent = if(totals.expense.signum() == 0) BigDecimal.ZERO else entry.value.multiply(BigDecimal("100")).divide(totals.expense, 1, RoundingMode.HALF_UP)
                    text("${entry.key}    ¥${entry.value}    $percent%", 64f, 684f + 62*i, 30f)
                }
                text("详细流水", 64f, 1030f, 38f, true)
                chunk.forEachIndexed { i, row ->
                    val y = 1100f + i * 124
                    text("${CsvTransactionExporter.date(row.occurredAt)} · ${CategoryOption.forTransaction(row, customIndex)?.name ?: "未分类"}" + if(row.category != null && !row.confirmedByUser) "（推测）" else "", 64f, y, 26f)
                    val direction=when(row.transactionType) { TransactionType.EXPENSE->"支出";TransactionType.INCOME->"收入";TransactionType.REFUND->"退款";TransactionType.TRANSFER->"转账" }
                    text("${row.merchant ?: row.note ?: "未填写商户"} · $direction ¥${row.amount}", 64f, y + 48, 34f)
                    paint.color = Color.rgb(226, 231, 224); canvas.drawLine(64f, y+72, 1016f, y+72, paint)
                }
                text("由“误解记账”生成 · 仅分享所选账单", 64f, height-48f, 26f, true)
                File(directory, "账单_${page+1}.png").also { file -> file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
            } finally { bitmap.recycle() }
        }
    }
}
