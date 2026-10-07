package com.autoledger.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.autoledger.data.model.Category

/**
 * 历史商户 → 分类。**分类反馈学习的落库形态。**
 *
 * 用户在明细里把「瑞幸咖啡」改成餐饮之后，这条映射就被记下来；下一次同名商户再出现时
 * 直接用历史分类，不必再问一次。整个过程只在本机完成，没有任何云端依赖。
 *
 * ## 为什么它比已有的金额规则可靠
 *
 * `category_rules` 的键是「金额 + 时段」——同金额同时段完全可能是两件不相干的事，
 * 所以那条路径必须显式勾选才学习。商户名是用户可见、可校验的身份，`瑞幸咖啡` 只会是餐饮，
 * 因此这条路径**不需要额外勾选**：用户主动把某笔改成某个分类，本身就是一条明确的商户指令。
 *
 * ## 不回溯历史
 *
 * 写入这条映射只影响**之后**的交易。老账保持老分类——新规则让历史记录集体改分类不是
 * 「学习」，是篡改。
 */
@Entity(
    tableName = "merchant_category",
    indices = [Index(value = ["merchantNormalized"], unique = true)],
)
data class MerchantCategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,

    /** 归一化后的商户键，见 [com.autoledger.classify.MerchantNormalizer]。 */
    val merchantNormalized: String,

    val category: Category,

    /** 该商户累计被用户指定过多少次。保留它是为了将来能判断映射有多稳固。 */
    val hitCount: Int = 1,

    val updatedAt: Long,

    val createdAt: Long,
)

@Dao
interface MerchantCategoryDao {

    @Query("SELECT * FROM merchant_category WHERE merchantNormalized = :key LIMIT 1")
    suspend fun find(key: String): MerchantCategoryEntity?

    /**
     * 全表读取。
     *
     * 这张表的行数和「用户见过多少个不同商户」同量级（几百行），一次读进内存做 Map 查询，
     * 比给每一笔交易发一次 SELECT 更简单也更快——与 [CategoryRuleDao.all] 同一个取舍。
     */
    @Query("SELECT * FROM merchant_category")
    suspend fun all(): List<MerchantCategoryEntity>

    /**
     * 命中已有商户时只加计数并更新分类，不新建行。
     * 用 REPLACE 会连 `createdAt` 一起覆盖，历史就看不出这条映射是哪天建立的了。
     */
    @Query(
        "UPDATE merchant_category SET category = :category, hitCount = hitCount + 1, updatedAt = :now " +
            "WHERE merchantNormalized = :key",
    )
    suspend fun touch(key: String, category: Category, now: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(row: MerchantCategoryEntity): Long

    /** 用户改主意时删除映射，让系统回到「未分类」而不是继续用旧映射。 */
    @Query("DELETE FROM merchant_category WHERE merchantNormalized = :key")
    suspend fun delete(key: String)
}
