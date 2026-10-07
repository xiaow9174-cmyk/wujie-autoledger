package com.autoledger.classify

import com.autoledger.data.local.CategoryLearningDao

/**
 * 分类学习的管理入口：读用户已养成的习惯、忘掉某个交易对方、清空全部学习记录。
 *
 * **只碰 `category_learning_events` 一张表**。「忘记这个商户」和「清除学习记录」都不动账单、
 * 不动自动归类规则、不动预算——用户想清掉的是系统对他的印象，不是他自己的账。
 */
class CategoryLearningRepository(private val dao: CategoryLearningDao) {

    /** 按 (交易对方, 方向) 汇总的分类习惯，供管理页展示与「是否够稳定」的判断。 */
    suspend fun preferences(): List<MerchantCategoryPreference> =
        MerchantCategoryPreference.from(dao.counts()).sortedWith(
            compareByDescending<MerchantCategoryPreference> { it.totalEvidence }.thenBy { it.merchantNormalized },
        )

    suspend fun evidenceCount(): Int = dao.total()

    /**
     * 忘掉一个交易对方。返回删掉的证据条数。
     *
     * 只删学习证据；账单和分类一概不动——用户想纠正的是「系统以后别自作主张」，
     * 不是「把我过去的账改掉」。
     */
    suspend fun forgetMerchant(merchantNormalized: String): Int = dao.deleteMerchant(merchantNormalized)

    /**
     * 清除全部学习记录。**不是 `clearAllTables`**：账单、规则、预算、调试日志一条都不碰。
     */
    suspend fun clearAll(): Int = dao.clear()
}
