package com.autoledger.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface BudgetDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(budget: BudgetEntity): Long

    @Query("SELECT * FROM budgets WHERE yearMonth = :yearMonth LIMIT 1")
    suspend fun findByMonth(yearMonth: String): BudgetEntity?

    @Query("SELECT * FROM budgets WHERE yearMonth = :yearMonth LIMIT 1")
    fun observeByMonth(yearMonth: String): Flow<BudgetEntity?>

    @Query("DELETE FROM budgets WHERE yearMonth = :yearMonth")
    suspend fun deleteByMonth(yearMonth: String)
}

@Dao
interface BudgetAlertRuleDao {

    @Insert
    suspend fun insert(rule: BudgetAlertRuleEntity): Long

    /** 编辑规则走 upsert：有 id 替换字段，无 id 插入。 */
    @Upsert
    suspend fun upsert(rule: BudgetAlertRuleEntity)

    @Query("UPDATE budget_alert_rules SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("SELECT * FROM budget_alert_rules ORDER BY id")
    fun observeAll(): Flow<List<BudgetAlertRuleEntity>>

    @Query("SELECT * FROM budget_alert_rules ORDER BY id")
    suspend fun all(): List<BudgetAlertRuleEntity>

    @Query("SELECT COUNT(*) FROM budget_alert_rules")
    suspend fun count(): Int

    @Query("DELETE FROM budget_alert_rules WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface AlertTriggerDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(trigger: AlertTriggerEntity): Long

    @Query("SELECT COUNT(*) FROM alert_trigger_history WHERE ruleId = :ruleId AND yearMonth = :yearMonth")
    suspend fun countForMonth(ruleId: Long, yearMonth: String): Int
}
