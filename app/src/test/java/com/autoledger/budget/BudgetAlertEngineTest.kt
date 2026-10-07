package com.autoledger.budget

import com.autoledger.data.local.BudgetAlertRuleEntity
import com.autoledger.data.local.BudgetRepeatPolicy
import com.autoledger.data.local.BudgetThresholdType
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 默认规则的验收矩阵（用户需求第 41 节 + 边界）：
 * budget = 2000，day = 10：999 不触发，1000 不触发（「超过」是严格大于），1001 触发；
 * day = 15 触发，day = 16 不触发；同月不重发；下月可重发。
 */
class BudgetAlertEngineTest {

    private val defaultRule = BudgetAlertRuleEntity(
        id = 1,
        name = "默认预算预警",
        enabled = true,
        thresholdType = BudgetThresholdType.PERCENT,
        thresholdPercent = 50,
        thresholdAmount = null,
        dayLimit = 15,
        messageTemplate = BudgetRepository.DEFAULT_MESSAGE,
        repeatPolicy = BudgetRepeatPolicy.ONCE_PER_MONTH,
        createdAt = 0,
    )

    private val budget = BigDecimal("2000.00")

    private fun evaluate(
        rule: BudgetAlertRuleEntity = defaultRule,
        spent: String,
        day: Int,
        alreadyTriggered: Boolean = false,
    ): BudgetAlertEngine.Decision = BudgetAlertEngine.evaluate(
        rule = rule,
        budget = budget,
        monthExpense = BigDecimal(spent),
        today = LocalDate.of(2026, 9, day),
        alreadyTriggeredThisMonth = alreadyTriggered,
    )

    @Test
    fun spent999AtDay10DoesNotTrigger() {
        assertEquals(BudgetAlertEngine.Decision.Skip, evaluate(spent = "999.00", day = 10))
    }

    @Test
    fun spentExactlyAtThresholdDoesNotTrigger() {
        // 「超过 50%」是严格大于：恰好 1000（预算 2000 的 50%）不算超过。
        assertEquals(BudgetAlertEngine.Decision.Skip, evaluate(spent = "1000.00", day = 10))
    }

    @Test
    fun spent1001AtDay10TriggersWithDefaultMessage() {
        val decision = evaluate(spent = "1001.00", day = 10)
        assertTrue(decision is BudgetAlertEngine.Decision.Trigger)
        assertEquals("富公哦，这么奢侈~", (decision as BudgetAlertEngine.Decision.Trigger).message)
    }

    @Test
    fun triggersOnDay15ButNotDay16() {
        assertTrue(evaluate(spent = "1001.00", day = 15) is BudgetAlertEngine.Decision.Trigger)
        assertEquals(BudgetAlertEngine.Decision.Skip, evaluate(spent = "1001.00", day = 16))
    }

    @Test
    fun noLimitDayRuleEvaluatesEveryDay() {
        val rule = defaultRule.copy(dayLimit = null)
        assertTrue(evaluate(rule = rule, spent = "1001.00", day = 25) is BudgetAlertEngine.Decision.Trigger)
    }

    @Test
    fun disabledRuleNeverTriggers() {
        assertEquals(
            BudgetAlertEngine.Decision.Skip,
            evaluate(rule = defaultRule.copy(enabled = false), spent = "1001.00", day = 10),
        )
    }

    @Test
    fun alreadyTriggeredThisMonthSuppressesRepeat() {
        // 9月10日 ¥1001 触发后又花 ¥3（变成 1004）——不重发。
        assertEquals(
            BudgetAlertEngine.Decision.Skip,
            evaluate(spent = "1004.00", day = 10, alreadyTriggered = true),
        )
    }

    @Test
    fun nextMonthCanTriggerAgainBecauseHistoryIsScopedByMonth() {
        // 历史按「规则 + 年月」去重：下个月 alreadyTriggered 自然为 false，引擎不感知月份，
        // 恢复触发是调用方（历史键）的职责——这里验证的正是传参语义。
        assertTrue(evaluate(spent = "1001.00", day = 10, alreadyTriggered = false) is BudgetAlertEngine.Decision.Trigger)
    }

    @Test
    fun absoluteThresholdUsesStrictComparison() {
        val rule = defaultRule.copy(
            thresholdType = BudgetThresholdType.ABSOLUTE,
            thresholdPercent = null,
            thresholdAmount = BigDecimal("1000.00"),
        )
        assertEquals(BudgetAlertEngine.Decision.Skip, evaluate(rule = rule, spent = "1000.00", day = 10))
        assertTrue(evaluate(rule = rule, spent = "1000.01", day = 10) is BudgetAlertEngine.Decision.Trigger)
    }

    @Test
    fun templateVariablesAreRendered() {
        val rendered = BudgetAlertEngine.render(
            template = "才{day}号就花了{percent}%？这个月已经花了{spent}，剩{remaining}，预算{budget}",
            budget = BigDecimal("2000.00"),
            spent = BigDecimal("1001.00"),
            day = 10,
        )
        assertEquals("才10号就花了50.05%？这个月已经花了1001.00，剩999.00，预算2000.00", rendered)
    }

    @Test
    fun amountVariableUsesTheJustSavedTransaction() {
        val rendered = BudgetAlertEngine.render(
            template = "刚花{amount}，已到{percent}%",
            budget = BigDecimal("2000.00"),
            spent = BigDecimal("1001.00"),
            day = 10,
            lastSavedAmount = BigDecimal("1.00"),
        )
        assertEquals("刚花1.00，已到50.05%", rendered)
    }
}
