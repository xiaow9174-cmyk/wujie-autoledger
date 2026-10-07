package com.autoledger.classify

import com.autoledger.data.local.AutoCategoryRuleEntity
import com.autoledger.data.local.CategoryRuleEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.TimeBucket
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal

/**
 * 分类建议。
 *
 * 每一条来源都是**推断，不是事实**——所以结果一律 `confirmed = false`，界面上必须和用户
 * 确认过的分类长得不一样。一个看着对但实际错的分类会连带污染统计，而用户不会知道哪几笔是猜的。
 *
 * [confidence] 与 [reason] 不是给用户看的装饰：不知道分类从哪来，就无法回答「为什么这笔是餐饮」，
 * 也无法判断该不该信。自动学习那一层尤其需要——「你过去 5 次把瑞幸咖啡分为餐饮」和
 * 「关键词里有个『咖啡』」是两种完全不同强度的依据。
 *
 * ## 优先级，从高到低
 *
 * 1. **自动归类规则**（[AutoCategoryRuleMatcher]）。用户在「自动归类」页显式写下的指令，
 *    命中就直接采用，**后面的层一律不再参与**——用户明确说过的话不能被系统覆盖。
 * 2. **用户金额规则**（精确金额 + 时段）。只有用户显式勾选学习才会产生。
 * 3. **学习到的分类习惯**（[MerchantCategoryPreference]）。用户过去反复亲手把这个交易对方
 *    分成某一类，且证据足够稳定（阈值见 [CategoryLearningPolicy]）。**个人习惯排在系统
 *    通用猜测之前**：用户长期把 Apple Music 归到娱乐，就不该被关键词表的「苹果 → 数码」顶掉。
 * 4. **关键词表**。商户名 / 文案里出现确定的品类词（`滴滴`、`电费`、`瑞幸`）。
 *
 * 全部落空 → **未分类**。不设兜底分类：把判不出来的账塞进 `其他` 会让「未分类」这个
 * 信号失效，用户再也看不出哪些账需要自己补。
 *
 * ## 为什么删掉了「金额 + 时段」启发式
 *
 * 曾经有一层：`2.00–3.00 元 → 交通`、`中午 ≤100 元 → 餐饮`。它现在被彻底移除，因为它
 * **只凭金额就给出一个看起来确定的分类**，而金额的信息量根本不足以支撑这个结论：
 *
 * - `¥3.00` 可能是公交、冰糖葫芦、矿泉水、一次打印、停车费、手续费；
 * - 中午买的任何东西（一本书、一件衣服、一次打车）都会被算成餐饮。
 *
 * 更糟的是错的分类不会自己暴露：它会进统计、会被用户顺手确认成规则、
 * 还会成为分类学习的证据，于是一个猜测被固化成了「事实」。
 * 正确做法是落「未分类」——那是一个**可行动的**信号，用户补一次就再也不会错第二次。
 */
object TransactionClassifier {

    /**
     * 建议命中的分类与来源。[origin] 是给界面看的标签，见 `CategoryChip`。
     *
     * [origin] 也会写进账单的 `categoryOrigin` 列，取值必须与历史数据兼容
     * （`AUTO_RULE` / `RULE` / `KEYWORD` / `LEARNED`；`MERCHANT` 与 `HEURISTIC` 是历史值，
     * 现在不再产生，但老账单里还有，界面上仍要能显示）。
     */
    data class Suggestion(
        val category: Category,
        val origin: String,
        val confidence: Double? = null,
        val reason: String? = null,
    ) {
        val confirmed: Boolean get() = false
    }

    fun suggest(
        amount: BigDecimal,
        occurredAt: Long,
        rules: List<CategoryRuleEntity>,
        merchant: String? = null,
        keywordText: String? = merchant,
        autoRules: List<AutoCategoryRuleEntity> = emptyList(),
        subject: AutoCategoryRuleMatcher.Subject? = null,
        /**
         * 是否继续走自动归类规则**之后**的层。
         *
         * 收入 / 退款 / 转账传 false：金额启发式与金额规则都是从支出场景总结出来的，
         * 套到收入上就是瞎猜。但**自动归类规则仍然生效**——用户写的「收入 + 来源 X → 工资」
         * 必须命中，否则规则里的方向字段就是摆设。
         */
        lowerLayers: Boolean = true,
        /** 本笔的收支方向。学习按方向分开统计，方向不明时学不到东西。 */
        direction: TransactionType? = null,
        /** 已学习的用户习惯，键是 (归一商户, 方向)。为空表示没有可用学习结果。 */
        learnedPreferences: Map<Pair<String, TransactionType>, MerchantCategoryPreference> = emptyMap(),
    ): Suggestion? {
        // 第 0 层：用户写死的规则命中即采用，不给后面的层任何覆盖机会。
        if (subject != null) {
            AutoCategoryRuleMatcher.match(autoRules, subject)?.let {
                return Suggestion(it, origin = "AUTO_RULE", reason = "你创建的自动归类规则")
            }
        }
        if (!lowerLayers) return null

        val normalizedMerchant = MerchantNormalizer.normalize(merchant)
        val bucket = TimeBucket.of(occurredAt)

        rules.firstOrNull {
            it.amountText.toBigDecimal().compareTo(amount) == 0 && it.timeBucket == bucket
        }?.let { return Suggestion(it.category, origin = "RULE", reason = "你确认过的同金额同时段账单") }

        // 没有商户时的最后一层只有关键词表。**不再用金额猜分类**——
        // 金额本身的信息量太低：¥3 可能是公交、冰糖葫芦、矿泉水、打印、停车费、手续费，
        // 挑一个填上去，错的概率远高于对的。宁可落「未分类」让用户补一次。
        if (normalizedMerchant == null) {
            return KeywordCategoryTable.match(keywordText)?.let { Suggestion(it, origin = "KEYWORD") }
        }

        // 学到的习惯排在用户显式规则之后、系统通用猜测之前：个人习惯比关键词表更懂这个人，
        // 但绝对不能盖过用户亲手写下的规则。
        val learned = direction?.let { learnedPreferences[normalizedMerchant to it] }
        if (learned != null && learned.autoApplicable) {
            return Suggestion(
                category = learned.topCategory,
                origin = "LEARNED",
                confidence = learned.confidence,
                reason = learned.reason(),
            )
        }

        // 有商户却判不出来就停在这里：金额启发式不该盖过商户这条更强的信号。
        return KeywordCategoryTable.match(keywordText)?.let { Suggestion(it, origin = "KEYWORD") }
    }

}
