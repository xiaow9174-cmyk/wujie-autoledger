package com.autoledger.budget

import com.autoledger.data.local.AlertTriggerDao
import com.autoledger.data.local.AlertTriggerEntity
import com.autoledger.data.local.BudgetAlertRuleDao
import com.autoledger.data.local.BudgetAlertRuleEntity
import com.autoledger.data.local.BudgetDao
import com.autoledger.data.local.BudgetEntity
import com.autoledger.data.local.BudgetRepeatPolicy
import com.autoledger.data.local.BudgetThresholdType
import com.autoledger.data.local.TransactionDao
import com.autoledger.data.model.TransactionType
import com.autoledger.data.repository.SaveContext
import com.autoledger.settings.BudgetSettings
import com.autoledger.ui.report.MonthTotals
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * 预算仓库：月预算的读写、预警规则的维护、以及**所有正式支出写入后的统一评估入口**。
 *
 * 评估只对当前自然月进行：预警的意义是「这个月花了多少」的行为反馈，不是事后补账——
 * 用户 20 号补录一笔上个月的账，不该为上个月弹预警。
 */
class BudgetRepository(
    private val budgetDao: BudgetDao,
    private val ruleDao: BudgetAlertRuleDao,
    private val triggerDao: AlertTriggerDao,
    private val transactionDao: TransactionDao,
    private val settings: BudgetSettings,
    private val clock: () -> LocalDate = LocalDate::now,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {

    private val monthFormatter = DateTimeFormatter.ofPattern("yyyy-MM")

    /** 已渲染的预警文案。AutoLedgerApp 收集它并投递系统通知。 */
    private val _alertEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val alertEvents: SharedFlow<String> = _alertEvents.asSharedFlow()

    fun observeRules(): Flow<List<BudgetAlertRuleEntity>> = ruleDao.observeAll()

    fun observeMonthBudget(month: YearMonth): Flow<BigDecimal> =
        budgetDao.observeByMonth(month.format(monthFormatter))
            .combine(settings.defaultBudget()) { override, default ->
                override?.amount ?: parseAmount(default)
            }

    /** 按月覆盖行本体，UI 用它判断「这个月是否覆盖了默认预算」。 */
    fun observeMonthBudgetOverride(month: YearMonth): Flow<BudgetEntity?> =
        budgetDao.observeByMonth(month.format(monthFormatter))

    /** 当前月预算（覆盖行或默认值）。 */
    suspend fun effectiveBudget(month: YearMonth = YearMonth.from(clock())): BigDecimal {
        val override = budgetDao.findByMonth(month.format(monthFormatter))
        if (override != null) return override.amount
        return parseAmount(settings.defaultBudget().first())
    }

    suspend fun setMonthBudget(month: YearMonth, amountText: String) {
        val amount = parseAmount(amountText)
        budgetDao.upsert(
            BudgetEntity(
                yearMonth = month.format(monthFormatter),
                amount = amount,
                createdAt = System.currentTimeMillis(),
            )
        )
    }

    /** 删除按月覆盖，回落到默认预算。 */
    suspend fun clearMonthBudget(month: YearMonth) =
        budgetDao.deleteByMonth(month.format(monthFormatter))

    suspend fun setDefaultBudget(amountText: String) {
        val amount = parseAmount(amountText)
        settings.setDefaultBudget(amount.toPlainString())
    }

    suspend fun setRuleEnabled(id: Long, enabled: Boolean) = ruleDao.setEnabled(id, enabled)

    suspend fun updateRule(rule: BudgetAlertRuleEntity) = ruleDao.upsert(rule)

    suspend fun deleteRule(id: Long) = ruleDao.delete(id)

    /**
     * 首次使用时种入默认规则：月支出超过预算 50% 且日期 ≤ 15 →「富公哦，这么奢侈~」。
     * 用户没有主动改过就是这一条；规则可查可改可关，不从 UI 上消失。
     */
    suspend fun ensureDefaultRule() {
        if (ruleDao.count() == 0) {
            ruleDao.insert(
                BudgetAlertRuleEntity(
                    name = "默认预算预警",
                    enabled = true,
                    thresholdType = BudgetThresholdType.PERCENT,
                    thresholdPercent = 50,
                    thresholdAmount = null,
                    dayLimit = 15,
                    messageTemplate = DEFAULT_MESSAGE,
                    repeatPolicy = BudgetRepeatPolicy.ONCE_PER_MONTH,
                    createdAt = System.currentTimeMillis(),
                )
            )
        }
    }

    /**
     * 统一评估入口：由 [com.autoledger.data.repository.TransactionRepository] 在正式
     * EXPENSE 写入成功后调用。IMPORT / RESTORE 不做即时评估（会连环刷预警）。
     *
     * 通知发送由收集 [alertEvents] 的订阅者负责；这里只做判定与去重落库，
     * 仓库层保持无 Android 依赖。
     */
    suspend fun onTransactionSaved(context: SaveContext, savedAmount: BigDecimal) {
        if (context == SaveContext.IMPORT || context == SaveContext.RESTORE) return
        val today = clock()
        val yearMonth = YearMonth.from(today)
        val key = yearMonth.format(monthFormatter)
        val start = MonthTotals.startOfMonth(yearMonth, zone)
        val end = MonthTotals.endOfMonth(yearMonth, zone)
        val expense = transactionDao.amountsByTypeInRange(start, end, TransactionType.EXPENSE)
            .fold(BigDecimal.ZERO) { acc, text -> acc + BigDecimal(text) }
        val budget = effectiveBudget(yearMonth)

        ruleDao.all().forEach { rule ->
            val decision = BudgetAlertEngine.evaluate(
                rule = rule,
                budget = budget,
                monthExpense = expense,
                today = today,
                alreadyTriggeredThisMonth = triggerDao.countForMonth(rule.id, key) > 0,
                lastSavedAmount = savedAmount,
            )
            if (decision is BudgetAlertEngine.Decision.Trigger) {
                // 先占历史再发事件：唯一索引冲突说明并发下已经触发过，直接放弃，
                // 绝不因为并发评估给用户发两条一样的提醒。
                val inserted = triggerDao.insert(
                    AlertTriggerEntity(
                        ruleId = rule.id,
                        yearMonth = key,
                        triggeredAt = System.currentTimeMillis(),
                        expenseAtTrigger = expense,
                        message = decision.message,
                    )
                )
                if (inserted != -1L) _alertEvents.tryEmit(decision.message)
            }
        }
    }

    companion object {
        const val DEFAULT_MESSAGE = "富公哦，这么奢侈~"

        /** 与 TransactionRepository.parseAmount 同一套校验：正数、最多两位小数。 */
        fun parseAmount(text: String): BigDecimal {
            val trimmed = text.trim()
            require(Regex("[0-9]+(?:\\.[0-9]{1,2})?").matches(trimmed)) { "请输入正数金额，最多两位小数" }
            val amount = trimmed.toBigDecimal().setScale(2)
            require(amount.signum() > 0) { "金额必须大于 0" }
            return amount
        }
    }
}
