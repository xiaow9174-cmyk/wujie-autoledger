package com.autoledger.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.autoledger.data.model.Category
import com.autoledger.data.model.TransactionType
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {

    /** fingerprint 唯一索引命中时返回 -1，表示这条通知已经记过。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: TransactionEntity): Long

    /**
     * 全部交易，按发生时间倒序。
     *
     * 故意不在 SQL 里做求和：金额是以字符串存的，SQLite 的 `SUM` 对它无效，强行转型会引入
     * 浮点误差。汇总在 Kotlin 里用 BigDecimal 累加。
     */
    @Query("SELECT * FROM transactions ORDER BY occurredAt DESC, id DESC")
    fun observeAll(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun findById(id: Long): TransactionEntity?

    /**
     * 某个时间范围（含头不含尾）内的全部交易，按时间倒序。
     *
     * 月报 / 年报用它避免把无关历史整表读进内存；金额求和仍在 Kotlin 里做。
     */
    @Query("SELECT * FROM transactions WHERE occurredAt >= :start AND occurredAt < :end ORDER BY occurredAt DESC, id DESC")
    suspend fun listInRange(start: Long, end: Long): List<TransactionEntity>

    /**
     * 范围内指定类型的金额列表（字符串，BigDecimal 经 TypeConverter 的存储形式）。
     * 专给预算评估用：只取一列、只取一个类型，不做任何 SQL 聚合。
     */
    /**
     * 写一条**推测**分类（区别于 [updateCategoryWithCustom] 那条用户确认路径）。
     *
     * `userConfirmed` 固定 0、来源由调用方给：补全商户后重新分类，是系统在信息变多以后
     * 重新推断，**不能**伪装成「用户确认过」。
     */
    @Query(
        "UPDATE transactions SET category = :category, categoryOrigin = :origin, userConfirmed = 0 " +
            "WHERE id = :id",
    )
    suspend fun suggestCategory(id: Long, category: Category, origin: String)

    @Query("SELECT amount FROM transactions WHERE occurredAt >= :start AND occurredAt < :end AND transactionType = :type")
    suspend fun amountsByTypeInRange(start: Long, end: Long, type: TransactionType): List<String>

    /**
     * 增强识别关联用：同来源、时间窗内的账单。
     *
     * 金额比较放在 Kotlin 里用 [java.math.BigDecimal.compareTo] 做，不走 SQL——
     * 金额是以字符串落库的，`27.50` 与 `27.5` 在 SQL 里是两个不同的值，但在钱上是同一笔。
     */
    @Query(
        "SELECT * FROM transactions WHERE sourcePackage = :source " +
            "AND occurredAt >= :from AND occurredAt <= :to ORDER BY occurredAt ASC",
    )
    suspend fun listBySourceInRange(source: String, from: Long, to: Long): List<TransactionEntity>


    @Query("UPDATE transactions SET category = :category, userConfirmed = :userConfirmed, categoryOrigin = 'USER' WHERE id = :id")
    suspend fun updateCategory(id: Long, category: Category?, userConfirmed: Boolean)

    /**
     * 同时写内置与自定义两列。
     *
     * 一次写干净，不留「category 还是旧值但 customCategoryId 已经变了」的中间状态——
     * 那种状态会让同一笔账在列表和统计里显示成两个分类。
     */
    @Query(
        "UPDATE transactions SET category = :category, customCategoryId = :customCategoryId, " +
            "userConfirmed = :userConfirmed, categoryOrigin = 'USER' WHERE id = :id",
    )
    suspend fun updateCategoryWithCustom(
        id: Long,
        category: Category?,
        customCategoryId: Long?,
        userConfirmed: Boolean,
    )

    /**
     * 改金额 / 商户。[merchantEditedByUser] 必须由调用方显式给出：
     * 用户改或清空商户时要置 1（之后不许自动覆盖），而增强识别补商户时要**原样保留**——
     * 一个统一的「顺手置 0」会让用户的清空动作在一次自动补全后失效。
     */
    @Query(
        "UPDATE transactions SET amount = :amount, merchant = :merchant, " +
            "merchantEditedByUser = :merchantEditedByUser WHERE id = :id",
    )
    suspend fun updateDetails(
        id: Long,
        amount: java.math.BigDecimal,
        merchant: String?,
        merchantEditedByUser: Boolean,
    )

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun delete(id: Long)
}
