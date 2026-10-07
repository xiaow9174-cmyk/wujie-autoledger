package com.autoledger.classify

import com.autoledger.data.local.CategoryLearningCount
import com.autoledger.data.model.Category
import com.autoledger.data.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学习阈值的边界。这些数字决定「系统什么时候开始替用户做决定」，
 * 改错任何一个都会让一次随手点击变成一条永久生效的习惯。
 */
class CategoryLearningPolicyTest {

    private fun preference(vararg counts: Pair<Category, Int>, direction: TransactionType = TransactionType.EXPENSE) =
        MerchantCategoryPreference.from(
            counts.map { (category, count) ->
                CategoryLearningCount("测试商户", direction, category, count)
            },
        ).single()

    @Test
    fun aSingleChoiceIsNeverEnoughEvenAtFullConfidence() {
        val one = preference(Category.FOOD to 1)
        assertEquals(1.0, one.confidence, 0.001)
        assertFalse("比例是 1.0 也只见过一次，那可能是随手点的", one.autoApplicable)
        assertEquals(CategoryLearningPolicy.Level.LEARNING, one.level)
    }

    @Test
    fun twoChoicesAreStillBelowTheThreshold() {
        val two = preference(Category.FOOD to 2)
        assertEquals(1.0, two.confidence, 0.001)
        assertFalse(two.autoApplicable)
        assertEquals(CategoryLearningPolicy.Level.LEARNING, two.level)
    }

    @Test
    fun threeConsistentChoicesReachTheThreshold() {
        val three = preference(Category.FOOD to 3)
        assertEquals(CategoryLearningPolicy.Level.HIGH, three.level)
        assertTrue(three.autoApplicable)
    }

    @Test
    fun fourAgainstOneStillApplies() {
        val skewed = preference(Category.FOOD to 4, Category.SHOPPING to 1)
        assertEquals(0.8, skewed.confidence, 0.001)
        assertEquals(3, skewed.margin)
        assertTrue("4 比 1，占比 0.8 且领先 3 次", skewed.autoApplicable)
    }

    @Test
    fun aCloseSplitStopsAutomaticCategorisation() {
        // 用户自己都在摇摆（5 次餐饮、4 次交通），系统替他决定就是错账。
        val split = preference(Category.FOOD to 5, Category.TRANSPORT to 4)
        assertEquals(5.0 / 9.0, split.confidence, 0.001)
        assertFalse(split.autoApplicable)
        assertEquals(CategoryLearningPolicy.Level.CONFLICT, split.level)
    }

    @Test
    fun enoughEvidenceButTooThinAMarginIsOnlyAMedium() {
        // 4 餐饮 / 2 购物：占比 0.67 不达标，也只是「证据够了但不稳」。
        val thin = preference(Category.FOOD to 4, Category.SHOPPING to 2)
        assertFalse(thin.autoApplicable)
        assertEquals(CategoryLearningPolicy.Level.MEDIUM, thin.level)
    }

    @Test
    fun aTieIsAConflictRatherThanAPick() {
        val tie = preference(Category.FOOD to 3, Category.SHOPPING to 3)
        assertEquals(0, tie.margin)
        assertEquals(CategoryLearningPolicy.Level.CONFLICT, tie.level)
        assertFalse("并列时挑一个当主分类等于抛硬币", tie.autoApplicable)
    }

    @Test
    fun switchingHabitErodesTheOldCategoryInsteadOfLockingItIn() {
        // 早期 8 次餐饮；用户改了主意，最近又选了 7 次购物。统计自然接近，
        // 系统必须跟着变得犹豫——第一次学完就永久锁死是这套设计要避免的。
        val shifted = preference(Category.FOOD to 8, Category.SHOPPING to 7)
        assertFalse(shifted.autoApplicable)
        assertEquals(CategoryLearningPolicy.Level.CONFLICT, shifted.level)

        // 继续选购物、直到占比和领先幅度都够，判定才翻转——旧结论是被新证据挤下去的，
        // 不是被一次编辑抹掉的。
        val flipped = preference(Category.FOOD to 8, Category.SHOPPING to 32)
        assertEquals(0.8, flipped.confidence, 0.001)
        assertTrue(flipped.autoApplicable)
        assertEquals(Category.SHOPPING, flipped.topCategory)
    }

    @Test
    fun reasonNamesTheEvidenceInsteadOfPrintingANumber() {
        assertTrue(preference(Category.FOOD to 5).reason().contains("5 次"))
        assertFalse("不要给用户看裸的置信度小数", preference(Category.FOOD to 5).reason().contains("1.0"))
    }

    @Test
    fun preferencesAreGroupedByMerchantAndDirection() {
        val grouped = MerchantCategoryPreference.from(
            listOf(
                CategoryLearningCount("星巴克", TransactionType.EXPENSE, Category.FOOD, 3),
                CategoryLearningCount("星巴克", TransactionType.INCOME, Category.OTHER, 1),
            ),
        )
        assertEquals(2, grouped.size)
        assertTrue(grouped.all { it.totalEvidence == if (it.direction == TransactionType.EXPENSE) 3 else 1 })
    }
}
