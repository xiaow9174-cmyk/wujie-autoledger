package com.autoledger.portability

import androidx.room.*
import com.autoledger.data.local.*

/** Dedicated portability access: never invokes live capture, learning or budget alerts. */
@Dao
interface ExchangeDao {
    @Query("SELECT * FROM transactions ORDER BY id") suspend fun transactions(): List<TransactionEntity>
    @Query("SELECT * FROM pending_transactions ORDER BY id") suspend fun pending(): List<PendingTransactionEntity>
    @Query("SELECT * FROM budgets ORDER BY id") suspend fun budgets(): List<BudgetEntity>
    @Query("SELECT * FROM category_rules ORDER BY id") suspend fun categoryRules(): List<CategoryRuleEntity>
    @Query("SELECT * FROM merchant_category ORDER BY id") suspend fun merchants(): List<MerchantCategoryEntity>
    @Query("SELECT * FROM auto_category_rules ORDER BY id") suspend fun autoRules(): List<AutoCategoryRuleEntity>
    @Query("SELECT * FROM budget_alert_rules ORDER BY id") suspend fun budgetRules(): List<BudgetAlertRuleEntity>
    @Query("SELECT * FROM alert_trigger_history ORDER BY id") suspend fun triggers(): List<AlertTriggerEntity>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertTransaction(row: TransactionEntity): Long
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertPending(row: PendingTransactionEntity): Long
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertBudget(row: BudgetEntity): Long
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertRule(row: CategoryRuleEntity): Long
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertMerchant(row: MerchantCategoryEntity): Long
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertAutoRule(row: AutoCategoryRuleEntity): Long
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertBudgetRule(row: BudgetAlertRuleEntity): Long
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertTrigger(row: AlertTriggerEntity): Long
    @Query("UPDATE transactions SET relatedTransactionId = :related WHERE id = :id") suspend fun link(id: Long, related: Long?)
}
