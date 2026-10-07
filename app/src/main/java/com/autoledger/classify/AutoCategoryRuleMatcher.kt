package com.autoledger.classify

import com.autoledger.data.local.AutoCategoryRuleEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.MatchField
import com.autoledger.data.model.MatchType
import com.autoledger.data.model.RuleDirection
import com.autoledger.data.model.TransactionType

/**
 * 自动归类规则匹配。
 *
 * 输入是交易的一个**切面**（来源 / 商户 / 文本 / 方向），输出是命中的分类或 null。
 * 不碰数据库、不读通知对象——所以整套排序与匹配逻辑可以在 JVM 上直接测。
 *
 * ## 排序：第一条命中就结束
 *
 * [ordered] 给出尝试顺序，[match] 取第一条成立的规则：
 *
 * 1. **priority 越大越先**——用户显式调过优先级时，高的说了算；
 * 2. 同优先级 → **更精确的先**：`EXACT` > `STARTS_WITH` > `CONTAINS`；
 * 3. 还同分 → **matchValue 更长的先**（`暨南大学食堂` 比 `暨南大学` 更具体）；
 * 4. 仍同分 → 创建早的先，保证**同一批规则每次跑出同一个结果**。
 *
 * 第 2、3 条是「冲突要可预测」的全部内容：没有它们，两条都能命中的规则谁先谁后
 * 只取决于数据库返回顺序，用户改一次无关字段就可能让分类翻转。
 *
 * ## 多条件
 *
 * 一条规则 = **方向**（第一个 AND 条件）+ **主条件**（字段比对）。求值写成「所有条件都成立」，
 * 将来加第二个主条件（来源包含 X AND 金额 < 100）只是往这个循环里多推一个条件，
 * 排序与「第一条命中即结束」的语义都不用改。
 */
object AutoCategoryRuleMatcher {

    /**
     * 参与匹配的交易切面。只放规则可能用到的四个字段——
     * 不传整个 TransactionEntity，是为了让「规则能看到什么」在类型上就是明确的。
     */
    data class Subject(
        val source: String?,
        val merchant: String?,
        val text: String?,
        val direction: TransactionType?,
    ) {
        fun valueOf(field: MatchField): String? = when (field) {
            MatchField.SOURCE -> source
            MatchField.MERCHANT -> merchant
            MatchField.TEXT -> text
        }
    }

    /** 命中的分类；没有任何规则成立时返回 null（→ 继续走后面的分类层）。 */
    fun match(rules: List<AutoCategoryRuleEntity>, subject: Subject): Category? =
        ordered(rules).firstOrNull { applies(it, subject) }?.targetCategory

    /** 按上面四条排序后的尝试顺序，只保留启用的规则。停用的规则连比较都不参与。 */
    fun ordered(rules: List<AutoCategoryRuleEntity>): List<AutoCategoryRuleEntity> =
        rules.filter { it.enabled }
            .sortedWith(
                compareByDescending<AutoCategoryRuleEntity> { it.priority }
                    .thenByDescending { it.matchType.specificity }
                    .thenByDescending { normalizedValue(it).length }
                    .thenBy { it.createdAt }
                    .thenBy { it.id },
            )

    private fun normalizedValue(rule: AutoCategoryRuleEntity): String =
        MatchTextNormalizer.normalize(rule.matchValue)

    private fun applies(rule: AutoCategoryRuleEntity, subject: Subject): Boolean =
        conditions(rule).all { it(subject) }

    /**
     * 一条规则的全部条件，**必须全部成立**。
     *
     * 第一个条件永远是方向，第二个是主字段比对。写成列表而不是两个 early-return，
     * 是为了让将来「多个 AND 条件」只是往这个列表里多推一项，
     * 排序、「第一条命中即结束」的语义都不用改。
     */
    private fun conditions(rule: AutoCategoryRuleEntity): List<(Subject) -> Boolean> {
        val target = normalizedValue(rule)
        return listOf(
            { subject -> directionMatches(rule.transactionDirection, subject.direction) },
            { subject -> textMatches(rule.matchType, target, subject.valueOf(rule.matchField)) },
        )
    }

    private fun textMatches(type: MatchType, target: String, rawValue: String?): Boolean {
        if (target.isEmpty()) return false
        val actual = MatchTextNormalizer.normalize(rawValue)
        if (actual.isEmpty()) return false
        return when (type) {
            MatchType.CONTAINS -> actual.contains(target)
            MatchType.EXACT -> actual == target
            MatchType.STARTS_WITH -> actual.startsWith(target)
        }
    }

    /**
     * 方向闸。
     *
     * `EXPENSE` 规则**只**接支出：退款、转账、以及判不出方向的交易都命不中——
     * 否则用户写的「只有支出才归类」就是一句空话，一笔退款会被悄悄算成餐饮。
     */
    private fun directionMatches(rule: RuleDirection, direction: TransactionType?): Boolean =
        when (rule) {
            RuleDirection.ANY -> true
            RuleDirection.EXPENSE -> direction == TransactionType.EXPENSE
            RuleDirection.INCOME -> direction == TransactionType.INCOME
        }
}
