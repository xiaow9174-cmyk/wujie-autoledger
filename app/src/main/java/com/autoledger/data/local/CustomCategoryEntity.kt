package com.autoledger.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.autoledger.data.model.Category
import com.autoledger.data.model.CustomCategoryThemes
import kotlinx.coroutines.flow.Flow

/**
 * 用户自建的分类。
 *
 * 与 `Category` 枚举**并行存在**：内置分类继续走枚举，这里只管用户自己造的。
 * 历史账单、分类学习证据、自动归类规则里的 `Category` 全部原样保留，老数据一个字节都不用改。
 *
 * ## 为什么不把 name 当主键
 *
 * 分类可以改名（`奶茶` → `咖啡奶茶`），而账单通过 [TransactionEntity.customCategoryId] 引用它——
 * 主键跟着名字走，一改名所有引用就断了。所以用自增 id，名字只是普通列。
 *
 * ## 外键
 *
 * 故意**不建** `ON DELETE CASCADE`：删分类绝不能顺手删掉账单。
 * 删除路径由 `CustomCategoryRepository.replaceAndDelete` 在同一个事务里先改绑账单再删分类。
 */
@Entity(
    tableName = "custom_categories",
    indices = [
        Index(value = ["name"], unique = true),
        Index(value = ["sortOrder"]),
    ],
)
data class CustomCategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,

    /** 展示名。落库前已 trim，且不能与内置分类名、其它自定义分类名重名。 */
    val name: String,

    /** 见 [CustomCategoryThemes.ICONS]。 */
    val iconKey: String,

    /** 见 [CustomCategoryThemes.TINTS]。 */
    val tintKey: String,

    /** 选择器里自定义分类的排序（内置分类永远排在前面）。第一版不做拖拽。 */
    val sortOrder: Int = 0,

    /** 预留给将来「停用但不删」。UI 暂不开放，删分类仍然走真正的删除。 */
    val enabled: Boolean = true,

    val createdAt: Long,

    val updatedAt: Long,
)

@Dao
interface CustomCategoryDao {

    /**
     * 全量 Flow。分类数量级是「用户会造几个分类」（几十个），
     * 一次读完让选择器、管理页、统计三处共享同一个缓存，不会随账单量增长。
     */
    @Query("SELECT * FROM custom_categories ORDER BY sortOrder ASC, createdAt ASC, id ASC")
    fun observe(): Flow<List<CustomCategoryEntity>>

    @Query("SELECT * FROM custom_categories ORDER BY sortOrder ASC, createdAt ASC, id ASC")
    suspend fun all(): List<CustomCategoryEntity>

    @Query("SELECT * FROM custom_categories WHERE id = :id")
    suspend fun find(id: Long): CustomCategoryEntity?

    /** 唯一索引落在 name 上；大小写由 Repository 侧再比一次。 */
    @Query("SELECT * FROM custom_categories WHERE name = :name LIMIT 1")
    suspend fun findByName(name: String): CustomCategoryEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: CustomCategoryEntity): Long

    @Query(
        "UPDATE custom_categories SET name = :name, iconKey = :iconKey, tintKey = :tintKey, " +
            "updatedAt = :now WHERE id = :id",
    )
    suspend fun update(id: Long, name: String, iconKey: String, tintKey: String, now: Long): Int

    /** 改名只改这一行，账单靠 id 引用，所以一笔账都不用动。 */
    @Query("DELETE FROM custom_categories WHERE id = :id")
    suspend fun delete(id: Long): Int

    /** 正在被多少笔账单引用。删除前必须问一次，绝不能靠猜。 */
    @Query("SELECT COUNT(*) FROM transactions WHERE customCategoryId = :id")
    suspend fun usageCount(id: Long): Int

    /**
     * 把用旧分类的账单改绑到某个内置分类。
     *
     * 只改这两列，**不碰 userConfirmed / categoryOrigin**：这些账单原本就是用户亲自确认过的，
     * 换绑分类不等于没确认过。返回行数，调用方据此对账，删分类后再也查不回这些行，
     * 所以改绑必须先于删除、且在同一个事务里。
     */
    @Query("UPDATE transactions SET category = :category, customCategoryId = NULL WHERE customCategoryId = :oldId")
    suspend fun rebindToBuiltIn(oldId: Long, category: Category): Int

    /** 换绑到另一个自定义分类：分类列退回兜底的 `OTHER`，真分类由 id 决定。 */
    @Query("UPDATE transactions SET category = :fallback, customCategoryId = :newId WHERE customCategoryId = :oldId")
    suspend fun rebindToCustom(oldId: Long, newId: Long, fallback: Category): Int
}
