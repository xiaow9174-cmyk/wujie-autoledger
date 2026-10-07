package com.autoledger.data.model

import com.autoledger.data.local.CustomCategoryEntity
import com.autoledger.data.local.TransactionEntity

/**
 * 分类选择的统一模型：内置枚举 + 自定义分类并存，而不是把 [Category] 改成动态表。
 *
 * ## 为什么不直接改枚举
 *
 * `Category` 的枚举名已经写进历史账单、分类学习证据、自动归类规则和备份文件；
 * 把它换成数据库模型意味着同时动这些地方，一次失误就是老账单分类集体读不出来。
 * 内置分类继续用枚举，自定义分类作为并行的一层，才是改动面最小的做法。
 *
 * ## key 的用途
 *
 * [key] 是稳定的分组键（`builtin:FOOD` / `custom:12`），统计里按它分组，
 * 同一个自定义分类的多笔账单自然聚成一行，不同自定义分类不会被算进「其他」。
 * 它同时是 data class 的相等性基础，可以直接当 Map key。
 */
sealed interface CategoryOption {

    /** 稳定分组/引用键。 */
    val key: String

    /** 展示名称。 */
    val name: String

    /** 图标 key，取值见 [CustomCategoryThemes.ICONS]。 */
    val iconKey: String

    /** 配色 key，取值见 [CustomCategoryThemes.TINTS]。 */
    val tintKey: String

    /** 内置分类；自定义分类为 null。 */
    val builtIn: Category?

    /** 自定义分类 id；内置分类为 null。 */
    val customId: Long?

    data class BuiltIn(val category: Category) : CategoryOption {
        override val key: String get() = "$BUILT_IN_PREFIX:${category.name}"
        override val name: String get() = category.label
        override val iconKey: String get() = category.name
        override val tintKey: String get() = category.name
        override val builtIn: Category get() = category
        override val customId: Long? get() = null
    }

    data class Custom(
        val id: Long,
        override val name: String,
        override val iconKey: String,
        override val tintKey: String,
    ) : CategoryOption {
        override val key: String get() = "$CUSTOM_PREFIX:$id"
        override val builtIn: Category? get() = null
        override val customId: Long? get() = id
    }

    companion object {
        const val BUILT_IN_PREFIX = "builtin"
        const val CUSTOM_PREFIX = "custom"

        fun of(category: Category?): CategoryOption? = category?.let { BuiltIn(it) }

        fun of(row: CustomCategoryEntity): Custom =
            Custom(row.id, row.name, row.iconKey, row.tintKey)

        /**
         * 从账单行还原它现在属于哪个分类。
         *
         * 自定义优先——选了自定义分类的账单，`category` 列是兜底的「其他」，
         * 按它显示就会把每一笔自定义分类的账单都写成「其他」。只有在自定义分类
         * 已经不存在时（正常流程删分类前会先改绑，这种情况理论上不会出现）才退回内置列。
         */
        fun resolve(
            customId: Long?,
            category: Category?,
            all: List<CategoryOption>,
        ): CategoryOption? = when {
            customId != null -> all.firstOrNull { it.customId == customId } ?: builtInOrNone(category)
            else -> builtInOrNone(category)
        }

        private fun builtInOrNone(category: Category?) = category?.let { BuiltIn(it) }

        /**
         * 统计分组用的索引：先把自分类列表压成 `id → 分类`，再逐笔查。
         * 不建索引就要每笔账单都扫一遍分类表，账单一多分组就退化成 O(n·m)。
         */
        fun customIndex(customs: List<CustomCategoryEntity>): Map<Long, Custom> =
            customs.associate { it.id to of(it) }

        /**
         * 这笔账单实际属于哪个分类。
         *
         * 自定义分类优先——它们的 `category` 列是兜底的「其他」，按它分组会把
         * 每一类自定义分类都算进「其他」，统计一下就失真了。
         */
        fun forTransaction(
            tx: TransactionEntity,
            customs: Map<Long, Custom>,
        ): CategoryOption? = when {
            tx.customCategoryId != null -> customs[tx.customCategoryId] ?: builtInOrNone(tx.category)
            else -> builtInOrNone(tx.category)
        }

        fun all(
            builtIns: List<Category> = Category.entries,
            customs: List<CustomCategoryEntity> = emptyList(),
        ): List<CategoryOption> =
            builtIns.map { BuiltIn(it) } + customs.sortedWith(
                compareBy({ it.sortOrder }, { it.createdAt }, { it.id }),
            ).map { of(it) }
    }
}
