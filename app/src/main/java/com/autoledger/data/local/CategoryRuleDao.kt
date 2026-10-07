package com.autoledger.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.autoledger.data.model.TimeBucket

@Dao
interface CategoryRuleDao {
    @Query("SELECT * FROM category_rules ORDER BY createdAt DESC, id DESC")
    fun observeAll(): kotlinx.coroutines.flow.Flow<List<CategoryRuleEntity>>

    @Query("SELECT * FROM category_rules")
    suspend fun all(): List<CategoryRuleEntity>

    /** 同一「金额 + 时段」只保留最新的一条规则，REPLACE 靠唯一索引生效。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: CategoryRuleEntity): Long

    @Query("DELETE FROM category_rules WHERE amountText = :amountText AND timeBucket = :timeBucket")
    suspend fun delete(amountText: String, timeBucket: TimeBucket)
}
