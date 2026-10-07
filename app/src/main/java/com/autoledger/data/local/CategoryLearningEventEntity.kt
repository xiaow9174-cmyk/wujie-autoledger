package com.autoledger.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.autoledger.data.model.Category
import com.autoledger.data.model.TransactionType

/**
 * 分类学习证据：**一笔账单最多一条**。
 *
 * `transactionId` 上的唯一索引是整个设计的关键。用户把同一笔账反复改（餐饮 → 购物 → 餐饮）
 * 时，更新的是同一条证据，而不是不断追加——否则「改十次」会被记成十次选择，
 * 统计立刻失去意义，用户越犹豫系统越自信。
 *
 * ## 只有用户能写这张表
 *
 * 自动分类的结果**绝不能回流成证据**，否则一次错判会被自己当成事实，下一轮更确信，
 * 错误自我强化。所以写入只发生在用户显式动作上（改分类、确认建议、手动记账选分类），
 * 通知自动入账和账单导入都不写。
 *
 * ## 为什么不是 merchant_category
 *
 * 原来那张表是 `商户 → 一个分类`，新证据直接覆盖旧值：用户 5 次餐饮后改 1 次购物，
 * 历史就只剩「购物 ×6」，冲突彻底消失。这里保住每次选择的分布，
 * 由 [com.autoledger.classify.CategoryLearningPolicy] 判断稳不稳定。
 *
 * 也不做 `ON DELETE CASCADE`：恢复备份时会重映射账单 ID，外键级联与批量插入的顺序耦合太紧。
 * 删除账单时由 Repository 显式清理。
 */
@Entity(
    tableName = "category_learning_events",
    indices = [
        Index(value = ["transactionId"], unique = true),
        Index(value = ["merchantNormalized", "direction"]),
    ],
)
data class CategoryLearningEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,

    /** 产生这条证据的账单。[MIGRATED_TRANSACTION_ID_BASE] 以下是迁移自旧表的占位行。 */
    val transactionId: Long,

    /** 归一化后的交易对方，见 [com.autoledger.classify.MerchantNormalizer]。 */
    val merchantNormalized: String,

    /**
     * 收支方向。**必须分开学**：同一个人「我付给他」和「他转给我」是两类事，
     * 共用一个统计会让支出习惯污染收入分类。
     */
    val direction: TransactionType,

    val category: Category,

    /** 证据来源，见 [CategoryLearningSource]。 */
    val evidenceSource: String,

    val createdAt: Long,

    val updatedAt: Long,
) {
    companion object {
        /**
         * 从旧 `merchant_category` 表迁移过来的行使用这个区间以下的合成 ID。
         *
         * 真实账单 ID 由 Room 自增，从 1 开始，永远不会落到这个区间；因此迁移行不可能与
         * 某笔真实账单冲突，也不会被「删除账单时清理证据」误删。
         */
        const val MIGRATED_TRANSACTION_ID_BASE = 0L
    }
}

/** 学习证据的来源。只有用户显式动作才算。 */
object CategoryLearningSource {
    /** 用户把某笔账的分类改成另一个。 */
    const val USER_EDIT = "USER_EDIT"

    /** 用户确认了系统的分类建议。 */
    const val USER_CONFIRM = "USER_CONFIRM"

    /** 用户手动记一笔时自己选的分类。 */
    const val USER_MANUAL = "USER_MANUAL"

    /** 从旧 `merchant_category` 表迁移来的推定值，不是新观测。 */
    const val MIGRATED = "MIGRATED"

    val all = setOf(USER_EDIT, USER_CONFIRM, USER_MANUAL, MIGRATED)
}

/** 聚合计数：一个 (商户, 方向, 分类) 组合下的独立账单笔数。 */
data class CategoryLearningCount(
    val merchantNormalized: String,
    val direction: TransactionType,
    val category: Category,
    val count: Int,
)

@Dao
interface CategoryLearningDao {

    @Query("SELECT * FROM category_learning_events WHERE transactionId = :transactionId LIMIT 1")
    suspend fun find(transactionId: Long): CategoryLearningEventEntity?

    /** 更新同一笔账单的既有证据。返回 0 表示还没有证据，调用方再插入。 */
    @Query(
        "UPDATE category_learning_events SET merchantNormalized = :merchant, direction = :direction, " +
            "category = :category, evidenceSource = :source, updatedAt = :now WHERE transactionId = :transactionId",
    )
    suspend fun update(
        transactionId: Long,
        merchant: String,
        direction: TransactionType,
        category: Category,
        source: String,
        now: Long,
    ): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: CategoryLearningEventEntity): Long

    /** 账单被删除时同步清理，避免不存在的交易永久污染学习历史。 */
    @Query("DELETE FROM category_learning_events WHERE transactionId = :transactionId")
    suspend fun delete(transactionId: Long)

    /** 「忘记这个商户」：只删证据，不动账单。 */
    @Query("DELETE FROM category_learning_events WHERE merchantNormalized = :merchant")
    suspend fun deleteMerchant(merchant: String): Int

    /** 「清除所有分类学习记录」：只清这张表，账单、规则、预算一概不动。 */
    @Query("DELETE FROM category_learning_events")
    suspend fun clear(): Int

    /**
     * 按 (商户, 方向, 分类) 聚合计数。
     *
     * 在 SQL 里 GROUP BY 而不是把整表读进内存：证据行数随「用户确认过多少笔账」增长，
     * 最终会有几千上万行，每次分类都全量加载是不可接受的。
     */
    @Query(
        "SELECT merchantNormalized, direction, category, COUNT(*) AS count FROM category_learning_events " +
            "GROUP BY merchantNormalized, direction, category",
    )
    suspend fun counts(): List<CategoryLearningCount>

    @Query("SELECT * FROM category_learning_events ORDER BY updatedAt DESC")
    suspend fun all(): List<CategoryLearningEventEntity>

    /** 管理页要显示「共学习了多少条」，不需要把行读出来。 */
    @Query("SELECT COUNT(*) FROM category_learning_events")
    suspend fun total(): Int

    /** 恢复备份时用来判断某笔账单是否已经有本机证据，避免重复插入撞上唯一索引。 */
    @Query("SELECT transactionId FROM category_learning_events")
    suspend fun transactionIds(): List<Long>
}
