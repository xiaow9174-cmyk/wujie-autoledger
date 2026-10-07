package com.autoledger.data.repository

import androidx.room.withTransaction
import com.autoledger.data.local.AppDatabase
import com.autoledger.data.local.CustomCategoryEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.CategorySelection
import com.autoledger.data.model.CustomCategoryThemes
import kotlinx.coroutines.flow.Flow

/**
 * 自定义分类的唯一写入口。
 *
 * 名称校验、使用计数、改绑账单三件事都集中在这一层，UI 不直接碰 DAO——
 * 「删除前必须先改绑」如果靠各个调用方自觉，总有一处会漏。
 *
 * 所有写操作都包在 Room 事务里；改绑与删除中间任何一步失败都整体回滚，
 * 不会留下「账单指向一个已经不存在的分类」这种状态。
 */
class CustomCategoryRepository(private val db: AppDatabase) {

    private val dao get() = db.customCategoryDao()

    fun observe(): Flow<List<CustomCategoryEntity>> = dao.observe()

    suspend fun all(): List<CustomCategoryEntity> = dao.all()

    suspend fun find(id: Long): CustomCategoryEntity? = dao.find(id)

    /** 正在被引用的账单数。删除前必读。 */
    suspend fun usageCount(id: Long): Int = dao.usageCount(id)

    suspend fun create(name: String, iconKey: String, tintKey: String): Long {
        val trimmed = normalizeName(name)
        requireNotDuplicated(trimmed)
        val now = System.currentTimeMillis()
        val id = dao.insert(
            CustomCategoryEntity(
                name = trimmed,
                iconKey = normalizeIcon(iconKey),
                tintKey = normalizeTint(tintKey),
                sortOrder = dao.all().size,
                createdAt = now,
                updatedAt = now,
            ),
        )
        return id
    }

    /**
     * 改名 / 换图标 / 换颜色。id 不变，所以引用它的账单一个字都不用改——
     * 「奶茶」改成「咖啡奶茶」之后，旧账单下次打开就自动显示新名字。
     */
    suspend fun update(id: Long, name: String, iconKey: String, tintKey: String) {
        val trimmed = normalizeName(name)
        dao.find(id) ?: throw IllegalArgumentException("分类不存在")
        requireNotDuplicated(trimmed, excludeId = id)
        dao.update(id, trimmed, normalizeIcon(iconKey), normalizeTint(tintKey), System.currentTimeMillis())
    }

    /**
     * 删除没有任何账单引用的分类。
     *
     * 正在使用的分类一律不许走这里——静默删掉等于让那些账单的分类凭空消失。
     */
    suspend fun deleteUnused(id: Long) = db.withTransaction {
        val used = dao.usageCount(id)
        require(used == 0) { "该分类正在被 $used 笔账单使用" }
        dao.delete(id)
    }

    /**
     * 先把账单改绑到 [target]，再删掉旧分类。
     *
     * 一次事务包到底：改绑成功但删除失败会整体回滚，反过来也一样，
     * 因此不可能出现「账单还指着旧 id」或「分类没了但账单没改」的中间态。
     * 中途的 [checkpoint] 只用于测试注入故障。
     */
    suspend fun replaceAndDelete(
        oldId: Long,
        target: CategorySelection,
        checkpoint: () -> Unit = {},
    ) = db.withTransaction {
        when (target) {
            is CategorySelection.BuiltIn -> dao.rebindToBuiltIn(oldId, target.category)
            is CategorySelection.Custom -> {
                require(target.id != oldId) { "不能把账单改绑回正在删除的分类" }
                dao.find(target.id) ?: throw IllegalArgumentException("替换目标不存在")
                dao.rebindToCustom(oldId, target.id, Category.OTHER)
            }
        }
        checkpoint()
        dao.delete(oldId)
    }

    /**
     * 重名检查要走一遍已有的全部分类：数据库上的唯一索引只对**逐字相同**生效，
     * 「Tea」和「tea」在 BINARY 排序下是两行，但用户眼里就是同一个名字。
     * 分类数量级是几十个，全量读一次的代价可以忽略，换来的是用户不会不小心建出两个长一样的分类。
     */
    private suspend fun requireNotDuplicated(trimmed: String, excludeId: Long? = null) {
        val exists = dao.all().any {
            it.id != excludeId && it.name.equals(trimmed, ignoreCase = true)
        }
        if (exists) throw IllegalArgumentException("分类名称已存在")
    }

    private fun normalizeIcon(key: String) =
        if (key in CustomCategoryThemes.ICONS) key else CustomCategoryThemes.DEFAULT_ICON

    private fun normalizeTint(key: String) =
        if (key in CustomCategoryThemes.TINTS) key else CustomCategoryThemes.DEFAULT_TINT

    /**
     * 名称规范：trim 后 1~16 个字符，且不能与任何**内置**分类同名。
     *
     * 禁止与内置同名是为了不让统计和选择器里出现两个都叫「餐饮」的东西——
     * 那时用户再也没法说清「餐饮」指的是哪一类。
     */
    private fun normalizeName(name: String): String {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "分类名称不能为空" }
        require(trimmed.length <= MAX_NAME_LENGTH) { "分类名称最多 $MAX_NAME_LENGTH 个字符" }
        require(!Category.entries.any { it.label == trimmed }) { "「$trimmed」是系统分类，请直接使用" }
        return trimmed
    }

    companion object {
        /** 与选择器的宽度一致，超出就会被截断，不如直接禁止。 */
        const val MAX_NAME_LENGTH = 16
    }
}
