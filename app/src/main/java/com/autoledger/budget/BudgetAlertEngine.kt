package com.autoledger.budget

import com.autoledger.data.local.BudgetAlertRuleEntity
import com.autoledger.data.local.BudgetThresholdType
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/**
 * 预算预警判定。纯函数、无 Android 依赖。
 *
 * 触发条件**全部满足**才触发（[Decision.Trigger]）：
 * 1. 规则启用，且本月这条规则还没触发过（历史由调用方查，[alreadyTriggeredThisMonth] 传入）；
 * 2. 今天仍在 [BudgetAlertRuleEntity.dayLimit]（含当天）之内；
 * 3. 阈值满足：PERCENT 是「月支出 **>** 预算 × 百分比」（严格大于——预算 2000、50%，
 *    恰好 1000 不算超过）；ABSOLUTE 是「月支出 > 阈值金额」。
 *
 * 任何一条不满足都返回 [Decision.Skip]，由调用方丢弃，不重试不排队。
 */
object BudgetAlertEngine {

    /** 文案模板支持的变量。 */
    object TemplateVars {
        const val SPENT = "{spent}"
        const val BUDGET = "{budget}"
        const val REMAINING = "{remaining}"
        const val PERCENT = "{percent}"
        const val DAY = "{day}"
        const val AMOUNT = "{amount}"
    }

    sealed interface Decision {
        data object Skip : Decision
        data class Trigger(val message: String) : Decision
    }

    fun evaluate(
        rule: BudgetAlertRuleEntity,
        budget: BigDecimal,
        monthExpense: BigDecimal,
        today: LocalDate,
        alreadyTriggeredThisMonth: Boolean,
        lastSavedAmount: BigDecimal? = null,
    ): Decision {
        if (!rule.enabled) return Decision.Skip
        if (alreadyTriggeredThisMonth) return Decision.Skip
        if (rule.dayLimit != null && today.dayOfMonth > rule.dayLimit) return Decision.Skip
        if (!thresholdMet(rule, budget, monthExpense)) return Decision.Skip

        return Decision.Trigger(
            render(rule.messageTemplate, budget, monthExpense, today.dayOfMonth, lastSavedAmount)
        )
    }

    private fun thresholdMet(
        rule: BudgetAlertRuleEntity,
        budget: BigDecimal,
        monthExpense: BigDecimal,
    ): Boolean = when (rule.thresholdType) {
        BudgetThresholdType.PERCENT -> {
            val percent = requireNotNull(rule.thresholdPercent) { "PERCENT 规则必须有阈值百分比" }
            val limit = budget.multiply(BigDecimal(percent)).divide(BigDecimal(100))
            // 严格大于：花到恰好 1000（预算 2000 的 50%）不算「超过」。
            monthExpense > limit
        }
        BudgetThresholdType.ABSOLUTE -> {
            val amount = requireNotNull(rule.thresholdAmount) { "ABSOLUTE 规则必须有阈值金额" }
            monthExpense > amount
        }
    }

    /** 把模板变量替换成真实值。百分比保留两位，0.05% 级别的差别对预警没有意义。 */
    fun render(
        template: String,
        budget: BigDecimal,
        spent: BigDecimal,
        day: Int,
        lastSavedAmount: BigDecimal? = null,
    ): String {
        val remaining = budget - spent
        val percent = if (budget.signum() == 0) BigDecimal.ZERO else spent
            .multiply(BigDecimal(100))
            .divide(budget, 2, RoundingMode.HALF_UP)
        return template
            .replace(TemplateVars.SPENT, spent.toPlainString())
            .replace(TemplateVars.BUDGET, budget.toPlainString())
            .replace(TemplateVars.REMAINING, remaining.toPlainString())
            .replace(TemplateVars.PERCENT, percent.toPlainString())
            .replace(TemplateVars.DAY, day.toString())
            // {amount} 是「刚刚新增的这笔支出」；自动重复评估等场景拿不到单笔时留空。
            .replace(TemplateVars.AMOUNT, lastSavedAmount?.toPlainString().orEmpty())
    }
}
