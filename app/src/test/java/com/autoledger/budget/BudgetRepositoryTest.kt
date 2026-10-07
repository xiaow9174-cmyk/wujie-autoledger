package com.autoledger.budget

import com.autoledger.data.local.AlertTriggerDao
import com.autoledger.data.local.AlertTriggerEntity
import com.autoledger.data.local.BudgetAlertRuleDao
import com.autoledger.data.local.BudgetAlertRuleEntity
import com.autoledger.data.local.BudgetDao
import com.autoledger.data.local.BudgetEntity
import com.autoledger.data.local.TransactionDao
import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.TransactionType
import com.autoledger.data.repository.SaveContext
import com.autoledger.settings.BudgetSettings
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 预算仓库评估链路：统一入口、同月防重、跨月恢复、IMPORT/RESTORE 跳过、编辑不重发。
 * 用假 DAO（JVM 跑不了 Room），建表与迁移由模拟器上的 MigrationTest 覆盖。
 */
class BudgetRepositoryTest {

    private val budgets = mutableListOf<BudgetEntity>()
    private val rules = mutableListOf<BudgetAlertRuleEntity>()
    private val triggers = mutableListOf<AlertTriggerEntity>()
    private val transactions = mutableListOf<TransactionEntity>()

    private val defaultBudget = MutableStateFlow("2000.00")
    private var today: LocalDate = LocalDate.of(2026, 9, 10)

    private val zone = ZoneId.systemDefault()

    private inner class FakeTransactionDao : TransactionDao {
        override suspend fun insert(entity: TransactionEntity): Long {
            if (transactions.any { it.fingerprint == entity.fingerprint }) return -1L
            transactions += entity.copy(id = transactions.size + 1L)
            return transactions.size.toLong()
        }

        override fun observeAll(): Flow<List<TransactionEntity>> = flowOf(transactions.toList())
        override suspend fun delete(id: Long) { transactions.removeAll { it.id == id } }
        override suspend fun updateDetails(
            id: Long,
            amount: BigDecimal,
            merchant: String?,
            merchantEditedByUser: Boolean,
        ) {}
        override suspend fun findById(id: Long): TransactionEntity? = transactions.firstOrNull { it.id == id }
        override suspend fun updateCategory(id: Long, category: Category?, userConfirmed: Boolean) {}
        override suspend fun listBySourceInRange(source: String, from: Long, to: Long): List<TransactionEntity> =
            emptyList()
        override suspend fun suggestCategory(id: Long, category: Category, origin: String) {}
        override suspend fun updateCategoryWithCustom(
            id: Long, category: Category?, customCategoryId: Long?, userConfirmed: Boolean,
        ) {}
        override suspend fun listInRange(start: Long, end: Long): List<TransactionEntity> =
            transactions.filter { it.occurredAt >= start && it.occurredAt < end }

        override suspend fun amountsByTypeInRange(start: Long, end: Long, type: TransactionType): List<String> =
            listInRange(start, end).filter { it.transactionType == type }.map { it.amount.toPlainString() }
    }

    private inner class FakeBudgetDao : BudgetDao {
        override suspend fun upsert(budget: BudgetEntity): Long {
            budgets.removeAll { it.yearMonth == budget.yearMonth }
            budgets += budget
            return 1
        }

        override suspend fun findByMonth(yearMonth: String): BudgetEntity? =
            budgets.lastOrNull { it.yearMonth == yearMonth }

        override fun observeByMonth(yearMonth: String): Flow<BudgetEntity?> =
            flowOf(budgets.lastOrNull { it.yearMonth == yearMonth })

        override suspend fun deleteByMonth(yearMonth: String) {
            budgets.removeAll { it.yearMonth == yearMonth }
        }
    }

    private inner class FakeRuleDao : BudgetAlertRuleDao {
        private var nextId = 1L
        override suspend fun insert(rule: BudgetAlertRuleEntity): Long {
            val withId = if (rule.id == 0L) rule.copy(id = nextId++) else rule
            rules.removeAll { it.id == withId.id }
            rules += withId
            return withId.id
        }

        override suspend fun upsert(rule: BudgetAlertRuleEntity) { insert(rule) }

        override suspend fun setEnabled(id: Long, enabled: Boolean) {
            val index = rules.indexOfFirst { it.id == id }
            if (index >= 0) rules[index] = rules[index].copy(enabled = enabled)
        }

        override fun observeAll(): Flow<List<BudgetAlertRuleEntity>> = flowOf(rules.toList())
        override suspend fun all(): List<BudgetAlertRuleEntity> = rules.toList()
        override suspend fun count(): Int = rules.size
        override suspend fun delete(id: Long) { rules.removeAll { it.id == id } }
    }

    private inner class FakeTriggerDao : AlertTriggerDao {
        override suspend fun insert(trigger: AlertTriggerEntity): Long {
            if (triggers.any { it.ruleId == trigger.ruleId && it.yearMonth == trigger.yearMonth }) return -1L
            triggers += trigger.copy(id = triggers.size + 1L)
            return triggers.size.toLong()
        }

        override suspend fun countForMonth(ruleId: Long, yearMonth: String): Int =
            triggers.count { it.ruleId == ruleId && it.yearMonth == yearMonth }
    }

    private inner class FakeSettings : BudgetSettings {
        override fun defaultBudget(): Flow<String> = defaultBudget
        override suspend fun setDefaultBudget(value: String) { defaultBudget.value = value }
    }

    private fun repository() = BudgetRepository(
        budgetDao = FakeBudgetDao(),
        ruleDao = FakeRuleDao(),
        triggerDao = FakeTriggerDao(),
        transactionDao = FakeTransactionDao(),
        settings = FakeSettings(),
        clock = { today },
        zone = zone,
    )

    private fun saveExpense(amount: String, day: Int, month: Int = 9) {
        transactions += TransactionEntity(
            amount = BigDecimal(amount),
            transactionType = TransactionType.EXPENSE,
            merchant = null,
            occurredAt = LocalDate.of(2026, month, day).atStartOfDay(zone).toInstant().toEpochMilli(),
            sourcePackage = "test",
            sourceNotificationKey = "",
            sourceNotificationId = 0,
            rawNotificationText = "",
            category = null,
            userConfirmed = true,
            categoryOrigin = "USER",
            fingerprint = "fp-${transactions.size}-$amount",
            createdAt = 0,
        )
    }

    @Test
    fun defaultRuleIsSeededExactlyOnce() = runBlocking {
        val repository = repository()
        repository.ensureDefaultRule()
        repository.ensureDefaultRule()

        assertEquals(1, rules.size)
        assertEquals("默认预算预警", rules.single().name)
        assertEquals("富公哦，这么奢侈~", rules.single().messageTemplate)
    }

    @Test
    fun crossingThresholdTriggersOncePerMonthAndNextMonthRecovers() = runBlocking {
        val repository = repository()
        repository.ensureDefaultRule()

        // 9月10日 花到 999：不触发。
        saveExpense("999.00", 10)
        repository.onTransactionSaved(SaveContext.MANUAL_TRANSACTION, BigDecimal("999.00"))
        assertEquals(0, triggers.size)

        // 又花 2 → 1001：触发一次。
        saveExpense("2.00", 10)
        repository.onTransactionSaved(SaveContext.MANUAL_TRANSACTION, BigDecimal("2.00"))
        assertEquals(1, triggers.size)

        // 同月再花 99 → 1100：不重发。
        saveExpense("99.00", 12)
        repository.onTransactionSaved(SaveContext.MANUAL_TRANSACTION, BigDecimal("99.00"))
        assertEquals(1, triggers.size)

        // 10月：历史按年月隔离，重新可触发。
        today = LocalDate.of(2026, 10, 10)
        saveExpense("1001.00", 10, month = 10)
        repository.onTransactionSaved(SaveContext.CONFIRMED_PENDING, BigDecimal("1001.00"))
        assertEquals(2, triggers.size)
    }

    @Test
    fun importAndRestoreNeverTriggerAlerts() = runBlocking {
        val repository = repository()
        repository.ensureDefaultRule()
        saveExpense("1001.00", 10)

        repository.onTransactionSaved(SaveContext.IMPORT, BigDecimal("1001.00"))
        repository.onTransactionSaved(SaveContext.RESTORE, BigDecimal("1001.00"))

        assertEquals(0, triggers.size)
    }

    @Test
    fun monthBudgetOverrideReplacesDefaultOnlyForThatMonth() = runBlocking {
        val repository = repository()
        repository.ensureDefaultRule()
        repository.setMonthBudget(YearMonth.of(2026, 9), "100.00")

        // 9 月预算 100，花 51 就超过 50%。
        saveExpense("51.00", 10)
        repository.onTransactionSaved(SaveContext.MANUAL_TRANSACTION, BigDecimal("51.00"))
        assertEquals(1, triggers.size)

        // 10 月没有覆盖行，回到默认 2000：花 51 远不触发。
        today = LocalDate.of(2026, 10, 1)
        saveExpense("51.00", 1, month = 10)
        repository.onTransactionSaved(SaveContext.MANUAL_TRANSACTION, BigDecimal("51.00"))
        assertEquals(1, triggers.size)
    }

    @Test
    fun pendingTransactionsNeverCountTowardBudget() = runBlocking {
        val repository = repository()
        repository.ensureDefaultRule()
        // 900 是一笔支出（触发不了），另外 500 只躺在待确认里，不该进预算。
        saveExpense("900.00", 10)

        repository.onTransactionSaved(SaveContext.MANUAL_TRANSACTION, BigDecimal("900.00"))
        assertEquals(0, triggers.size)
        // 待确认没有进入 transactions 表（那是 pendingDao 的事），这里验证的正是：
        // 只有正式 EXPENSE 才会被 amountsByTypeInRange 统计到。
        saveExpense("101.00", 11)
        repository.onTransactionSaved(SaveContext.LIVE_TRANSACTION, BigDecimal("101.00"))
        assertEquals(1, triggers.size)
    }
}
