package com.autoledger.classify

import com.autoledger.data.local.CategoryLearningCount
import com.autoledger.data.model.Category
import com.autoledger.data.model.TransactionType

/**
 * 分类学习的判定阈值，**集中在这里**。
 *
 * 阈值散落在分类器、Repository、UI 里，任何一次调整都会漏改其中一处，
 * 于是「页面上写着高可信、实际却不会自动套用」这类不一致会悄悄存在。
 *
 * ## 为什么是这四个条件
 *
 * 只看 `confidence = 主分类 / 总数` 是不够的：
 *
 * - `2 / 2 = 1.0` —— 一次都没错，但只见过两次，可能就是用户随手点的。所以要求
 *   [MIN_TOTAL_EVIDENCE] 与 [MIN_TOP_COUNT]，先攒够证据。
 * - `5 餐饮 / 4 交通 = 0.56` —— 用户自己都摇摆，自动套用等于替他做决定。所以要求
 *   [MIN_CONFIDENCE]。
 * - `4 餐饮 / 2 购物 = 0.67` 与 `5 餐饮 / 1 购物 = 0.83` 都可能通过比例检查，
 *   但前者只领先 2 次、后者领先 4 次。所以要求 [MIN_MARGIN]：**领先幅度**比**比例**
 *   更能说明习惯是否稳定。
 *
 * 全部满足才自动套用；只满足一部分时降级为建议（[Level.MEDIUM] / [Level.CONFLICT]），
 * 让用户自己决定。
 */
object CategoryLearningPolicy {

    /** 至少见过这么多笔才谈得上「习惯」。 */
    const val MIN_TOTAL_EVIDENCE = 3

    /** 主分类本身至少被选择过这么多次。 */
    const val MIN_TOP_COUNT = 3

    /** 主分类占比下限。 */
    const val MIN_CONFIDENCE = 0.80

    /** 主分类相对第二分类至少要领先这么多次。 */
    const val MIN_MARGIN = 2

    /** 给用户看的档位。内部用具体数字判断，界面只说人话。 */
    enum class Level {
        /** 证据还不够，继续观察。 */
        LEARNING,

        /** 证据够了但不够稳（占比或领先幅度不足）。 */
        MEDIUM,

        /** 用户在两个分类之间反复摇摆。 */
        CONFLICT,

        /** 稳定到可以自动套用。 */
        HIGH,
    }

    fun confidence(topCount: Int, totalEvidence: Int): Double =
        if (totalEvidence <= 0) 0.0 else topCount.toDouble() / totalEvidence

    /**
     * 是否允许自动套用用户习惯。
     *
     * [secondCount] 是没有第二分类时的 0——只有一种分类被选过时它天然为 0，
     * 领先幅度等于主分类次数，不需要特殊分支。
     */
    fun canAutoApply(totalEvidence: Int, topCount: Int, secondCount: Int): Boolean =
        totalEvidence >= MIN_TOTAL_EVIDENCE &&
            topCount >= MIN_TOP_COUNT &&
            topCount - secondCount >= MIN_MARGIN &&
            confidence(topCount, totalEvidence) >= MIN_CONFIDENCE

    fun level(totalEvidence: Int, topCount: Int, secondCount: Int): Level = when {
        secondCount > 0 && topCount - secondCount < MIN_MARGIN -> Level.CONFLICT
        canAutoApply(totalEvidence, topCount, secondCount) -> Level.HIGH
        totalEvidence >= MIN_TOTAL_EVIDENCE -> Level.MEDIUM
        else -> Level.LEARNING
    }
}

/**
 * 用户对某个「交易对方 × 收支方向」的分类习惯。
 *
 * 保留第二分类而不是只留一个「主分类」，是因为**冲突本身就是结论**：
 * 用户对美团 5 次餐饮 4 次交通，正确答案是「不自动分类」，而不是「餐饮，置信度 0.56」。
 */
data class MerchantCategoryPreference(
    val merchantNormalized: String,
    val direction: TransactionType,
    val topCategory: Category,
    val topCount: Int,
    val secondCategory: Category?,
    val secondCount: Int,
    val totalEvidence: Int,
) {
    val confidence: Double get() = CategoryLearningPolicy.confidence(topCount, totalEvidence)
    val margin: Int get() = topCount - secondCount
    val level: CategoryLearningPolicy.Level get() = CategoryLearningPolicy.level(totalEvidence, topCount, secondCount)

    /** 只有高可信才允许自动套用；其余档位最多只作为建议。 */
    val autoApplicable: Boolean get() = level == CategoryLearningPolicy.Level.HIGH

    /** 给用户看的一句话依据，也是写进账单 `categoryOrigin` 时的说明。 */
    fun reason(): String = when {
        secondCategory != null -> "你过去对「$merchantNormalized」的分类：${topCategory.label} $topCount 次、${secondCategory.label} $secondCount 次"
        else -> "你过去 $totalEvidence 次把「$merchantNormalized」分为${topCategory.label}"
    }

    companion object {
        /**
         * 把 DAO 的聚合计数折成「每个 (商户, 方向) 一条偏好」。
         *
         * 并列时取哪一个作为主分类不重要——[CategoryLearningPolicy.canAutoApply] 会因
         * 领先幅度为 0 而拒绝自动套用，这正是并列该有的结果。这里按分类枚举顺序取，
         * 保证同一份数据每次得到同一个结果（可测试、可复现）。
         */
        fun from(counts: List<CategoryLearningCount>): List<MerchantCategoryPreference> =
            counts.groupBy { it.merchantNormalized to it.direction }.map { (key, rows) ->
                val ordered = rows.sortedWith(
                    compareByDescending<CategoryLearningCount> { it.count }.thenBy { it.category.ordinal },
                )
                val top = ordered.first()
                val second = ordered.getOrNull(1)
                MerchantCategoryPreference(
                    merchantNormalized = key.first,
                    direction = key.second,
                    topCategory = top.category,
                    topCount = top.count,
                    secondCategory = second?.category,
                    secondCount = second?.count ?: 0,
                    totalEvidence = rows.sumOf { it.count },
                )
            }

        /** 建索引供分类器按 (商户, 方向) 直接查。 */
        fun index(preferences: List<MerchantCategoryPreference>) =
            preferences.associateBy { it.merchantNormalized to it.direction }
    }
}
