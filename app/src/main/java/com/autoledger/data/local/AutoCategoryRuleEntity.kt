package com.autoledger.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.autoledger.data.model.Category
import com.autoledger.data.model.MatchField
import com.autoledger.data.model.MatchType
import com.autoledger.data.model.RuleDirection

/**
 * 自动归类规则：**用户写下的、命中即生效的分类指令。**
 *
 * 与既有的 [CategoryRuleEntity]（金额 + 时段，学出来才生效）是两套东西，不要混：
 * 这张表由用户在「自动归类」页显式创建，条件是来源 / 商户 / 交易文本，
 * 在分类链路里排**最高优先级**——命中了就不会再轮到历史商户、关键词或启发式。
 *
 * ## 关于多条件
 *
 * 第一版一条规则 = 一个主条件 + 一个方向。方向本身已经是第二个 AND 条件了，
 * 匹配器内部就是按「条件列表全部成立」来求值的（见
 * [com.autoledger.classify.AutoCategoryRuleMatcher]）。以后要加「来源包含 X AND 金额 < 100」，
 * 是**加一张子表 + 迁移**，这张表和匹配器的求值循环都不用改。
 *
 * ## 本地数据
 *
 * 只存本机。规则里含商户、来源与关键词——这些绝不上传，也没有任何上传路径。
 */
@Entity(tableName = "auto_category_rules")
data class AutoCategoryRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,

    /** 规则名，用于展示。用户没填时保存前自动生成，所以**恒不为空**。 */
    val name: String,

    val matchField: MatchField,

    val matchType: MatchType,

    /** 匹配关键词，保存前已 trim。匹配时两侧都会再归一化一次。 */
    val matchValue: String,

    val transactionDirection: RuleDirection,

    /** 目标分类。**用项目已有的 [Category]**，落库是枚举名（`FOOD`…），不是另起一套 id。 */
    @androidx.room.ColumnInfo(name = "targetCategoryId")
    val targetCategory: Category,

    /** 停用只是不参与匹配，**记录保留**——用户关掉开关不是想删规则。 */
    val enabled: Boolean,

    /**
     * 优先级，越大越先。新规则默认 [DEFAULT_PRIORITY]。
     * 第一版没有调序 UI，但字段与排序都已就位：将来加「上移/下移」只需要重写这些数值，
     * 不需要迁移。
     */
    val priority: Int,

    val createdAt: Long,
    val updatedAt: Long,
) {
    companion object {
        const val DEFAULT_PRIORITY = 100
    }
}

@Dao
interface AutoCategoryRuleDao {

    /** 列表页展示顺序：优先级高的在上，同优先级按创建时间。 */
    @Query("SELECT * FROM auto_category_rules ORDER BY priority DESC, createdAt ASC, id ASC")
    fun observeAll(): kotlinx.coroutines.flow.Flow<List<AutoCategoryRuleEntity>>

    /**
     * 匹配时用。一次全表读取，与 [CategoryRuleDao.all] 同一个取舍——
     * 这张表的规模随用户自己写的规则数增长，是个位数到两位数。
     */
    @Query("SELECT * FROM auto_category_rules")
    suspend fun all(): List<AutoCategoryRuleEntity>

    @Query("SELECT * FROM auto_category_rules WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): AutoCategoryRuleEntity?

    /** 新增传 id = 0，编辑传原 id。REPLACE 靠主键生效。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: AutoCategoryRuleEntity): Long

    @Query("DELETE FROM auto_category_rules WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE auto_category_rules SET enabled = :enabled, updatedAt = :now WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean, now: Long)
}
