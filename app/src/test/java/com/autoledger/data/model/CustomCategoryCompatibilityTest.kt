package com.autoledger.data.model

import com.autoledger.data.local.CustomCategoryEntity
import com.autoledger.data.local.TransactionEntity
import com.autoledger.portability.CsvTransactionExporter
import com.autoledger.ui.report.MonthReport
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自定义分类在**读取侧**的兼容性：统计、导出、Top5 展示。
 *
 * 这三条是最容易悄悄出错的地方——写入成功但读出来都成了「其他」，功能看起来完成，
 * 实际上用户一进统计页就发现分类没了。
 */
class CustomCategoryCompatibilityTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val month = YearMonth.of(2026, 9)

    private val milkTea = CustomCategoryEntity(11, "奶茶", "drink", "rose", 0, true, 1, 1)
    private val pet = CustomCategoryEntity(12, "宠物", "pet", "violet", 1, true, 2, 2)
    private val customs = listOf(milkTea, pet)

    private fun row(
        id: String,
        amount: String,
        category: Category,
        customId: Long? = null,
        confirmed: Boolean = true,
    ) = TransactionEntity(
        id = 1,
        amount = BigDecimal(amount),
        transactionType = TransactionType.EXPENSE,
        merchant = "商户$id",
        occurredAt = LocalDate.of(2026, 9, 10).atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
        sourcePackage = "manual",
        sourceNotificationKey = "",
        sourceNotificationId = 0,
        rawNotificationText = "",
        // 自定义分类的账单，category 列就是兜底的「其他」——整套逻辑都靠 customCategoryId 还原。
        category = category,
        userConfirmed = confirmed,
        categoryOrigin = if (confirmed) "USER" else "RULE",
        fingerprint = "fp-$id",
        createdAt = 0L,
        customCategoryId = customId,
    )

    @Test
    fun groupingKeepsCustomCategoriesApartInsteadOfCollapsingIntoOther() {
        val report = MonthReport.of(
            month,
            listOf(
                row("1", "100.00", Category.FOOD),
                row("2", "30.00", Category.OTHER, customId = milkTea.id),
                row("3", "20.00", Category.OTHER, customId = pet.id),
            ),
            prevExpense = BigDecimal.ZERO,
            zone = zone,
            customCategories = customs,
        )

        val names = report.categories.map { it.option?.name }
        assertEquals("餐饮 100、奶茶 30、宠物 20 必须是三行，不能被并成「其他 50」",
            listOf("餐饮", "奶茶", "宠物"), names)
        assertEquals(listOf("100.00", "30.00", "20.00"), report.categories.map { it.amount.toPlainString() })
        assertEquals(listOf(CategoryOption.BuiltIn(Category.FOOD), CategoryOption.of(milkTea), CategoryOption.of(pet)),
            report.categories.map { it.option })
    }

    @Test
    fun groupingUsesTheResolvedKeySoTwoCustomsNeverMerge() {
        // key 不同才是分组正确的前提：两个自定义分类即使 category 列都是 OTHER 也要分开。
        val index = CategoryOption.customIndex(customs)
        val a = CategoryOption.forTransaction(row("a", "1.00", Category.OTHER, customId = milkTea.id), index)!!
        val b = CategoryOption.forTransaction(row("b", "1.00", Category.OTHER, customId = pet.id), index)!!
        assertEquals("奶茶", a.name)
        assertEquals("宠物", b.name)
        assertFalse(a == b)
    }

    @Test
    fun builtInBillWithoutCustomIdStillResolvesToItsEnum() {
        val index = CategoryOption.customIndex(customs)
        val option = CategoryOption.forTransaction(row("1", "1.00", Category.TRANSPORT), index)
        assertEquals(CategoryOption.BuiltIn(Category.TRANSPORT), option)
        assertEquals("交通", option!!.name)
    }

    @Test
    fun missingCustomIdFallsBackInsteadOfReturningNothing() {
        // 分类被外力删掉时也别让账单变成「未分类」——兜底值还在。
        val index = CategoryOption.customIndex(emptyList())
        val option = CategoryOption.forTransaction(row("1", "1.00", Category.OTHER, customId = 999), index)
        assertEquals(CategoryOption.BuiltIn(Category.OTHER), option)
    }

    @Test
    fun nullCategoryMeansUnclassified() {
        assertEquals(null, CategoryOption.forTransaction(
            TransactionEntity(amount = BigDecimal("1.00"), transactionType = TransactionType.EXPENSE, merchant = null,
                occurredAt = 0, sourcePackage = "manual", sourceNotificationKey = "", sourceNotificationId = 0,
                rawNotificationText = "", category = null, userConfirmed = false, fingerprint = "fp", createdAt = 0),
            emptyMap(),
        ))
    }

    @Test
    fun csvExportWritesTheCustomCategoryName() {
        val out = ByteArrayOutputStream()
        CsvTransactionExporter.write(
            listOf(row("1", "30.00", Category.OTHER, customId = milkTea.id)),
            out,
            customCategories = customs,
        )
        val csv = out.toString(Charsets.UTF_8)

        assertTrue("分类列必须是自定义分类的名字", csv.contains("奶茶"))
        assertFalse("不能把兜底的 enum 名写出去", csv.contains(",OTHER,"))
        assertFalse("不能把自定义分类 id 当分类名导出", csv.contains(",11,"))
        assertTrue(csv.contains("商户1"))
    }

    @Test
    fun csvExportStillWritesBuiltInAndEmptyLabels() {
        val out = ByteArrayOutputStream()
        CsvTransactionExporter.write(
            listOf(
                row("1", "100.00", Category.FOOD),
                row("2", "1.00", Category.OTHER, customId = 999),
            ),
            out,
            customCategories = emptyList(),
        )
        val csv = out.toString(Charsets.UTF_8)
        assertTrue("内置分类按标签导出", csv.contains("餐饮"))
        // 自定义分类不在这份快照里（备份/恢复前的极端情况）：显示为空，也不能崩。
        val lines = csv.trim().lines()
        assertEquals(3, lines.size)
    }
}
