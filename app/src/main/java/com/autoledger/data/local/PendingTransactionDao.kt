package com.autoledger.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingTransactionDao {

    /** fingerprint 唯一索引命中时返回 -1，表示同一条通知已经产生过待确认。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: PendingTransactionEntity): Long

    @Query("SELECT * FROM pending_transactions ORDER BY occurredAt DESC, id DESC")
    fun observeAll(): Flow<List<PendingTransactionEntity>>

    @Query("SELECT * FROM pending_transactions WHERE id = :id")
    suspend fun findById(id: Long): PendingTransactionEntity?

    @Query("DELETE FROM pending_transactions WHERE id = :id")
    suspend fun delete(id: Long)

    /** 增强识别补全金额：只补字段，不改状态——补全后仍是待确认，等用户确认。 */
    @Query("UPDATE pending_transactions SET amount = :amount, reason = :reason WHERE id = :id")
    suspend fun updateAmount(id: Long, amount: java.math.BigDecimal, reason: String)

    /** 只补空商户，不覆盖已有值；并发确认已删除记录时自然无操作。 */
    @Query("UPDATE pending_transactions SET merchant = :merchant WHERE id = :id AND (merchant IS NULL OR merchant = '')")
    suspend fun fillMerchantIfEmpty(id: Long, merchant: String): Int


    @Query("DELETE FROM pending_transactions")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM pending_transactions")
    fun observeCount(): Flow<Int>

    /** 按通知键查（页面补记的键是稳定的「页身份」，用来保证同一页面只留一条）。 */
    @Query("SELECT * FROM pending_transactions WHERE sourceNotificationKey = :key LIMIT 1")
    suspend fun findByKey(key: String): PendingTransactionEntity?

    /** 页面（无障碍）生成的补记。通知侧的补记不会出现在这里。 */
    @Query("SELECT * FROM pending_transactions WHERE parserId = 'accessibility' AND sourcePackage = :source")
    suspend fun pageBackedPending(source: String): List<PendingTransactionEntity>
}
