package com.autoledger.data.model

/**
 * 「分类指向谁」的最小表达，用来表达**删除自定义分类时账单要改绑到哪**。
 *
 * 刻意不复用 [CategoryOption]：替换目标只需要 id 或枚举，不需要带 name/icon——
 * 拿着一个可能已经被改名的 option 去删另一条，反而是自找麻烦。
 */
sealed interface CategorySelection {
    data class BuiltIn(val category: Category) : CategorySelection
    data class Custom(val id: Long) : CategorySelection
}
