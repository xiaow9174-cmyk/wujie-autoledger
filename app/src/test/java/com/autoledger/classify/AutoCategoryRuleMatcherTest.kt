package com.autoledger.classify

import com.autoledger.data.local.AutoCategoryRuleEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.MatchField
import com.autoledger.data.model.MatchType
import com.autoledger.data.model.RuleDirection
import com.autoledger.data.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 自动归类规则匹配。
 *
 * 锁的是三件事：**命中条件对不对**、**方向与启用状态拦不拦得住**、
 * 以及**两条规则打架时结果是不是稳定可预测的**——最后一条最容易在重构时悄悄变掉。
 */
class AutoCategoryRuleMatcherTest {

    private fun rule(
        value: String,
        id: Long = 1L,
        field: MatchField = MatchField.SOURCE,
        type: MatchType = MatchType.CONTAINS,
        direction: RuleDirection = RuleDirection.ANY,
        category: Category = Category.FOOD,
        enabled: Boolean = true,
        priority: Int = 100,
        createdAt: Long = 0L,
    ) = AutoCategoryRuleEntity(
        id = id,
        name = "$value → ${category.label}",
        matchField = field,
        matchType = type,
        matchValue = value,
        transactionDirection = direction,
        targetCategory = category,
        enabled = enabled,
        priority = priority,
        createdAt = createdAt,
        updatedAt = 0L,
    )

    private fun subject(
        source: String? = null,
        merchant: String? = null,
        text: String? = null,
        direction: TransactionType? = TransactionType.EXPENSE,
    ) = AutoCategoryRuleMatcher.Subject(source, merchant, text, direction)

    // ── 1–4：三种匹配方式 ──

    @Test
    fun containsMatchesLongerSource() {
        val matched = AutoCategoryRuleMatcher.match(
            listOf(rule("暨南大学")),
            subject(source = "暨南大学食堂"),
        )
        assertEquals(Category.FOOD, matched)
    }

    @Test
    fun exactMatchesOnlyTheWholeValue() {
        val rules = listOf(rule("暨南大学", type = MatchType.EXACT))
        assertEquals(Category.FOOD, AutoCategoryRuleMatcher.match(rules, subject(source = "暨南大学")))
    }

    @Test
    fun exactDoesNotMatchAPrefixedSource() {
        // 「完全匹配」被当成「包含」用，规则的语义就没了——用户写 EXACT 就是不想要子串。
        val rules = listOf(rule("暨南大学", type = MatchType.EXACT))
        assertNull(AutoCategoryRuleMatcher.match(rules, subject(source = "暨南大学校园卡")))
    }

    @Test
    fun startsWithMatchesPrefixOnly() {
        val rules = listOf(rule("暨南大学", type = MatchType.STARTS_WITH))
        assertEquals(Category.FOOD, AutoCategoryRuleMatcher.match(rules, subject(source = "暨南大学食堂")))
        assertNull(AutoCategoryRuleMatcher.match(rules, subject(source = "华南暨南大学")))
    }

    @Test
    fun merchantFieldMatchesMerchant() {
        val rules = listOf(rule("瑞幸", field = MatchField.MERCHANT))
        assertEquals(Category.FOOD, AutoCategoryRuleMatcher.match(rules, subject(merchant = "瑞幸咖啡")))
    }

    @Test
    fun textFieldMatchesRawNotificationText() {
        val rules = listOf(rule("校园卡充值", field = MatchField.TEXT, category = Category.UTILITIES))
        val matched = AutoCategoryRuleMatcher.match(rules, subject(text = "校园卡充值成功 50.00 元"))
        assertEquals(Category.UTILITIES, matched)
    }

    @Test
    fun fieldMismatchIsNotAMatchEvenIfTheValueIsPresentElsewhere() {
        // 关键词出现在商户里，但规则盯的是来源——不能顺手命中。
        val rules = listOf(rule("瑞幸", field = MatchField.SOURCE))
        assertNull(AutoCategoryRuleMatcher.match(rules, subject(source = "com.tencent.mm", merchant = "瑞幸咖啡")))
    }

    // ── 5–6：方向与启用状态 ──

    @Test
    fun expenseOnlyRuleDoesNotFireOnIncome() {
        val rules = listOf(rule("暨南大学", direction = RuleDirection.EXPENSE))
        assertNull(
            AutoCategoryRuleMatcher.match(rules, subject(source = "暨南大学", direction = TransactionType.INCOME)),
        )
        assertEquals(
            Category.FOOD,
            AutoCategoryRuleMatcher.match(rules, subject(source = "暨南大学", direction = TransactionType.EXPENSE)),
        )
    }

    @Test
    fun expenseOnlyRuleAlsoSkipsRefundsAndTransfers() {
        // 方向字段写「支出」就是只对支出生效；否则退款会被悄悄算成餐饮。
        val rules = listOf(rule("暨南大学", direction = RuleDirection.EXPENSE))
        listOf(TransactionType.REFUND, TransactionType.TRANSFER, null).forEach { direction ->
            assertNull(
                "direction=$direction 时不该命中",
                AutoCategoryRuleMatcher.match(rules, subject(source = "暨南大学", direction = direction)),
            )
        }
    }

    @Test
    fun anyDirectionRuleAcceptsEveryDirection() {
        val rules = listOf(rule("暨南大学", direction = RuleDirection.ANY))
        listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER, null).forEach { direction ->
            assertEquals(
                "direction=$direction 时应当命中",
                Category.FOOD,
                AutoCategoryRuleMatcher.match(rules, subject(source = "暨南大学", direction = direction)),
            )
        }
    }

    @Test
    fun disabledRuleIsNotEvenConsidered() {
        // 停用 = 保留记录但不参与匹配，绝不能「只是排在后面」。
        val rules = listOf(rule("暨南大学", enabled = false), rule("食堂", enabled = true, category = Category.SHOPPING))
        assertEquals(
            "停用的规则不该参与",
            Category.SHOPPING,
            AutoCategoryRuleMatcher.match(rules, subject(source = "暨南大学食堂")),
        )
    }

    @Test
    fun missingFieldNeverMatches() {
        // 规则盯商户，但这笔账没有商户 → 不是「匹配空串」，是不命中。
        val rules = listOf(rule("瑞幸", field = MatchField.MERCHANT))
        assertNull(AutoCategoryRuleMatcher.match(rules, subject(source = "com.icbc", merchant = null)))
    }

    // ── 7：冲突与优先级 ──

    @Test
    fun higherPriorityWinsWhenBothRulesMatch() {
        val rules = listOf(
            rule("暨南大学", id = 1, priority = 100, category = Category.FOOD),
            rule("食堂", id = 2, priority = 200, category = Category.UTILITIES),
        )
        assertEquals(
            "priority 更高的说了算",
            Category.UTILITIES,
            AutoCategoryRuleMatcher.match(rules, subject(source = "暨南大学食堂")),
        )
    }

    @Test
    fun equalPriorityPrefersTheMoreSpecificMatchType() {
        val rules = listOf(
            rule("暨南大学", id = 1, type = MatchType.CONTAINS, priority = 100, category = Category.FOOD),
            rule("暨南大学食堂", id = 2, type = MatchType.EXACT, priority = 100, category = Category.UTILITIES),
        )
        assertEquals(
            Category.UTILITIES,
            AutoCategoryRuleMatcher.match(rules, subject(source = "暨南大学食堂")),
        )
    }

    @Test
    fun equalPriorityAndTypePrefersTheLongerValue() {
        // 两条都只能 CONTAINS：`暨南大学食堂` 比 `暨南大学` 更具体，应当赢。
        val rules = listOf(
            rule("暨南大学", id = 1, priority = 100, category = Category.FOOD),
            rule("暨南大学食堂", id = 2, priority = 100, category = Category.UTILITIES),
        )
        assertEquals(
            Category.UTILITIES,
            AutoCategoryRuleMatcher.match(rules, subject(source = "暨南大学食堂")),
        )
        // 换个只含短关键词的来源：长规则命不中，短规则接管。
        assertEquals(
            Category.FOOD,
            AutoCategoryRuleMatcher.match(rules, subject(source = "暨南大学石牌校区")),
        )
    }

    @Test
    fun equalRulesResolveByCreationTimeSoTheResultNeverFlips() {
        val rules = listOf(
            rule("a", id = 2, priority = 100, category = Category.SHOPPING, createdAt = 200L),
            rule("a", id = 1, priority = 100, category = Category.FOOD, createdAt = 100L),
        )
        repeat(3) {
            assertEquals(
                "同一批规则每次必须给出同一个答案",
                Category.FOOD,
                AutoCategoryRuleMatcher.match(rules, subject(source = "a")),
            )
        }
    }

    @Test
    fun noRulesAndNoHitBothReturnNull() {
        assertNull(AutoCategoryRuleMatcher.match(emptyList(), subject(source = "暨南大学")))
        assertNull(AutoCategoryRuleMatcher.match(listOf(rule("暨南大学")), subject(source = "华南师范大学")))
    }

    // ── 归一化：空格、大小写、全角 ──

    @Test
    fun surroundingSpacesAndCaseDoNotBreakAMatch() {
        val rules = listOf(rule("  StaRbUcKs  ", field = MatchField.MERCHANT))
        assertEquals(Category.FOOD, AutoCategoryRuleMatcher.match(rules, subject(merchant = "STARBUCKS coffee")))
    }

    @Test
    fun fullWidthCharactersAreFoldedToHalfWidth() {
        val rules = listOf(rule("ｊｎｕ", type = MatchType.EXACT))
        assertEquals(Category.FOOD, AutoCategoryRuleMatcher.match(rules, subject(source = "JNU")))
    }

    @Test
    fun extraWhitespaceInsideTheSourceIsRemoved() {
        val rules = listOf(rule("暨南大学", type = MatchType.EXACT))
        assertEquals(
            Category.FOOD,
            AutoCategoryRuleMatcher.match(rules, subject(source = "  暨南   大学  ")),
        )
    }

    @Test
    fun chineseIsNeverRewrittenSoRealDifferencesStayVisible() {
        // 繁简与店名后缀是真实差异，抹掉会把两个不同条件合成一个。
        val rules = listOf(rule("瑞幸咖啡", type = MatchType.EXACT))
        assertNull(AutoCategoryRuleMatcher.match(rules, subject(merchant = "瑞幸咖啡（望京店）")))
    }

    // ── 排序：ordered 是「先试谁」的全部答案 ──

    @Test
    fun orderedPutsDisabledRulesAsideAndSortsTheRest() {
        val ordered = AutoCategoryRuleMatcher.ordered(
            listOf(
                rule("c", id = 3, priority = 100, createdAt = 300L),
                rule("b", id = 2, priority = 200, createdAt = 200L),
                rule("off", id = 4, priority = 999, enabled = false),
                rule("a", id = 1, priority = 100, createdAt = 100L),
            ),
        )
        assertEquals(listOf(2L, 1L, 3L), ordered.map { it.id })
    }
}
