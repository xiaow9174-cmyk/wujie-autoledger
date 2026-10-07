package com.autoledger.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.math.BigDecimal

/** 阈值类型：按预算比例，或绝对金额。 */
enum class BudgetThresholdType { PERCENT, ABSOLUTE }

/** 触发去重的粒度。本轮只实现 ONCE_PER_MONTH，其余是给将来留的语义占位。 */
enum class BudgetRepeatPolicy { ONCE_PER_MONTH, ONCE_PER_DAY, EVERY_THRESHOLD_CROSSING }

/**
 * 预算预警规则。**不要把它写死成一个 if**——阈值、日期、文案都由用户配置。
 *
 * 触发语义（BudgetAlertEngine 实现，测试固定）：
 * 「当月已确认支出」满足阈值 **且** 今天仍在 [dayLimit]（含当天）之内 **且**
 * 本月这条规则还没触发过（历史表按 ruleId + 年月去重）。
 */
@Entity(tableName = "budget_alert_rules")
data class BudgetAlertRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val enabled: Boolean,
    val thresholdType: BudgetThresholdType,
    /** PERCENT 时使用，0-100 之外的值没有意义，校验在 UI 层。 */
    val thresholdPercent: Int?,
    /** ABSOLUTE 时使用，BigDecimal 字符串落库。 */
    val thresholdAmount: BigDecimal?,
    /** 只在当月日期 ≤ 此值时评估；null 表示不限制日期。 */
    val dayLimit: Int?,
    /** 文案模板，支持 {spent} {budget} {remaining} {percent} {day} {amount}。 */
    val messageTemplate: String,
    val repeatPolicy: BudgetRepeatPolicy,
    val createdAt: Long,
)
