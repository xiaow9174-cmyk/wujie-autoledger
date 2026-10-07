package com.autoledger.classify

import com.autoledger.data.local.CategoryRuleEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.TimeBucket
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionClassifierTest {

    @Test
    fun doesNotGuessTransportFromASmallAmountAlone() {
        // ¥2.50 曾经被自动判成交通。金额本身不携带「这是什么消费」的信息：
        // ¥3 可能是公交、冰糖葫芦、矿泉水、一次打印、停车费、手续费。
        // 没有商户、没有关键词时必须落未分类——那是可行动的信号，猜错则会固化成一个假事实。
        assertNull(TransactionClassifier.suggest(BigDecimal("2.50"), EVENING, emptyList()))
    }

    @Test
    fun doesNotGuessFoodFromANoonAmountAlone() {
        // 中午买一本书、一件衣服、打一次车，都曾经被算成餐饮。
        assertNull(TransactionClassifier.suggest(BigDecimal("22.00"), NOON, emptyList()))
    }

    @Test
    fun keywordStillClassifiesOnceThereIsAMerchant() {
        // 收紧的是「只凭金额就猜」，不是把分类能力一起删掉。
        // 商户名里出现确定的品类词时照常给建议——只是这条建议的来源是商户，不是金额。
        val suggestion = requireNotNull(
            TransactionClassifier.suggest(BigDecimal("3.00"), EVENING, emptyList(), merchant = "老王面馆")
        )
        assertEquals(Category.FOOD, suggestion.category)
        assertEquals("KEYWORD", suggestion.origin)
        assertFalse("推测必须与用户确认过的分类区分开", suggestion.confirmed)
    }

    @Test
    fun didiBecomesTransportOnceTheMerchantIsKnown() {
        // 案例 3：商户补上之后「滴滴出行」应当命中交通。
        val suggestion = requireNotNull(
            TransactionClassifier.suggest(BigDecimal("14.80"), EVENING, emptyList(), merchant = "滴滴出行")
        )
        assertEquals(Category.TRANSPORT, suggestion.category)
        assertEquals("KEYWORD", suggestion.origin)
    }

    @Test
    fun staysSilentWithoutAHighConfidenceSignal() {
        // 晚上 50 元，可能是餐饮也可能是购物。猜错会污染统计，所以宁可不给建议
        assertNull(TransactionClassifier.suggest(BigDecimal("50.00"), EVENING, emptyList()))
    }

    @Test
    fun staysSilentForLargeNoonAmounts() {
        assertNull(TransactionClassifier.suggest(BigDecimal("500.00"), NOON, emptyList()))
    }

    @Test
    fun amountRuleWinsButStillNeedsConfirmation() {
        val rules = listOf(rule("22.00", TimeBucket.NOON, Category.SHOPPING))

        val suggestion = requireNotNull(
            TransactionClassifier.suggest(BigDecimal("22.00"), NOON, rules)
        )

        assertEquals("规则由用户教出，是最强的一层", Category.SHOPPING, suggestion.category)
        assertFalse("规则匹配不能代替逐笔确认", suggestion.confirmed)
        assertEquals("RULE", suggestion.origin)
    }

    @Test
    fun ruleOnlyMatchesWithinItsTimeBucket() {
        val rules = listOf(rule("9.00", TimeBucket.NOON, Category.FOOD))

        // 金额一样但时段不同，规则不该命中
        assertNull(TransactionClassifier.suggest(BigDecimal("9.00"), EVENING, rules))
    }

    /** 锁住时段边界——它们决定规则能不能命中，改错会让学习静默失效。 */
    @Test
    fun timeBucketBoundaries() {
        assertEquals(TimeBucket.MORNING, TimeBucket.of(at(5)))
        assertEquals(TimeBucket.MORNING, TimeBucket.of(at(10)))
        assertEquals(TimeBucket.NOON, TimeBucket.of(at(11)))
        assertEquals(TimeBucket.NOON, TimeBucket.of(at(13)))
        assertEquals(TimeBucket.AFTERNOON, TimeBucket.of(at(14)))
        assertEquals(TimeBucket.AFTERNOON, TimeBucket.of(at(17)))
        assertEquals(TimeBucket.EVENING, TimeBucket.of(at(18)))
        assertEquals(TimeBucket.EVENING, TimeBucket.of(at(4)))
    }

    private fun rule(amount: String, bucket: TimeBucket, category: Category) = CategoryRuleEntity(
        amountText = amount,
        timeBucket = bucket,
        category = category,
        createdAt = 0L,
    )

    // ── 学习到的用户习惯与关键词表 ──

    /** 造一条已达自动套用标准的习惯：默认 3 次一致、无第二分类。 */
    private fun habit(
        merchant: String,
        category: Category,
        top: Int = CategoryLearningPolicy.MIN_TOP_COUNT,
        second: Category? = null,
        secondCount: Int = 0,
        direction: TransactionType = TransactionType.EXPENSE,
    ) = MerchantCategoryPreference(
        merchantNormalized = merchant,
        direction = direction,
        topCategory = category,
        topCount = top,
        secondCategory = second,
        secondCount = secondCount,
        totalEvidence = top + secondCount,
    )

    private fun learned(vararg preferences: MerchantCategoryPreference) =
        MerchantCategoryPreference.index(preferences.toList())

    private fun suggestWith(
        amount: String,
        at: Long,
        merchant: String? = null,
        rules: List<CategoryRuleEntity> = emptyList(),
        habits: Map<Pair<String, TransactionType>, MerchantCategoryPreference> = emptyMap(),
    ) = TransactionClassifier.suggest(
        amount = BigDecimal(amount),
        occurredAt = at,
        rules = rules,
        merchant = merchant,
        direction = TransactionType.EXPENSE,
        learnedPreferences = habits,
    )

    @Test
    fun aStableHabitBeatsTheKeywordTable() {
        // 用户反复把「美团」归到医疗，内置关键词说它是餐饮——用户的实际选择优先。
        val suggestion = requireNotNull(
            suggestWith("30.00", NOON, merchant = "美团", habits = learned(habit("美团", Category.MEDICAL))),
        )
        assertEquals(Category.MEDICAL, suggestion.category)
        assertEquals("LEARNED", suggestion.origin)
        assertEquals(1.0, suggestion.confidence!!, 0.001)
        assertTrue("依据要说清是哪几次选择", suggestion.reason!!.contains("美团"))
    }

    @Test
    fun anUnstableHabitDoesNotAutoApply() {
        // 餐饮 5 次、交通 4 次——用户自己都在摇摆，系统替他决定就是错账。
        val suggestion = requireNotNull(
            suggestWith(
                "30.00", NOON, merchant = "美团",
                habits = learned(habit("美团", Category.FOOD, top = 5, second = Category.TRANSPORT, secondCount = 4)),
            ),
        )
        assertEquals("退回关键词层，而不是假装这是用户习惯", "KEYWORD", suggestion.origin)
        assertEquals(Category.FOOD, suggestion.category)
    }

    @Test
    fun tooLittleEvidenceDoesNotAutoApply() {
        // 2 次全部一致，比例是 1.0，但只见过两次——可能只是随手点的。
        val suggestion = requireNotNull(
            suggestWith("30.00", NOON, merchant = "美团", habits = learned(habit("美团", Category.MEDICAL, top = 2))),
        )
        assertEquals("KEYWORD", suggestion.origin)
    }

    @Test
    fun habitIsScopedToItsDirection() {
        // 支出方向学到的习惯，不该套到收入上。
        val habits = learned(habit("张三", Category.ENTERTAINMENT))
        assertNull(
            TransactionClassifier.suggest(
                amount = BigDecimal("3000.00"), occurredAt = EVENING, rules = emptyList(),
                merchant = "张三", direction = TransactionType.INCOME, learnedPreferences = habits,
            ),
        )
    }

    @Test
    fun userRuleBeatsLearnedHabit() {
        // 用户规则排第一：它是本机最明确的指令，学到的习惯再稳也轮不到它前面。
        val suggestion = requireNotNull(
            suggestWith(
                amount = "22.00",
                at = NOON,
                merchant = "瑞幸咖啡",
                rules = listOf(rule("22.00", TimeBucket.NOON, Category.SHOPPING)),
                habits = learned(habit("瑞幸咖啡", Category.FOOD)),
            ),
        )
        assertEquals(Category.SHOPPING, suggestion.category)
        assertEquals("RULE", suggestion.origin)
    }

    @Test
    fun keywordTableClassifiesWhenNothingWasEverLearnedForThatMerchant() {
        val suggestion = requireNotNull(
            suggestWith("26.00", EVENING, merchant = "滴滴出行"),
        )
        assertEquals(Category.TRANSPORT, suggestion.category)
        assertEquals("KEYWORD", suggestion.origin)
        assertFalse(suggestion.confirmed)
    }

    @Test
    fun merchantKeyIsNormalizedSoPunctuationAndBranchNamesDoNotBreakMatching() {
        // 「瑞幸咖啡（望京店）」和「瑞幸咖啡 望京店」必须落到同一条习惯上，否则学了等于没学。
        val habits = learned(habit("瑞幸咖啡望京店", Category.FOOD))
        listOf("瑞幸咖啡（望京店）", "瑞幸咖啡 望京店", "瑞幸咖啡-望京店").forEach { written ->
            val suggestion = requireNotNull(suggestWith("19.90", NOON, merchant = written, habits = habits))
            assertEquals(written, Category.FOOD, suggestion.category)
            assertEquals(written, "LEARNED", suggestion.origin)
        }
    }

    @Test
    fun amountHeuristicNeverOverridesAnUnknownMerchant() {
        // 有商户却判不出来 → 未分类。2.50 元的金额特征不能盖过「商户明明存在」这件事。
        assertNull(suggestWith("2.50", EVENING, merchant = "某某商行"))
    }

    @Test
    fun keywordTableStillAppliesWhenThereIsNoMerchant() {
        // 微信通知没有商户，但备注/文案里若有品类词，仍可据以判断。
        val suggestion = requireNotNull(
            TransactionClassifier.suggest(
                amount = BigDecimal("26.00"),
                occurredAt = EVENING,
                rules = emptyList(),
                merchant = null,
                keywordText = "美团外卖",
            ),
        )
        assertEquals(Category.FOOD, suggestion.category)
        assertEquals("KEYWORD", suggestion.origin)
    }

    @Test
    fun staysUnclassifiedRatherThanForcingACategory() {
        // 有商户、无历史、无关键词 → 未分类。不为了分类而强行猜。
        assertNull(suggestWith("26.00", EVENING, merchant = "个体经营"))
    }

    // ── 自动归类规则：最高优先级 ──

    private fun autoRule(
        value: String,
        category: Category,
        field: com.autoledger.data.model.MatchField = com.autoledger.data.model.MatchField.MERCHANT,
        type: com.autoledger.data.model.MatchType = com.autoledger.data.model.MatchType.CONTAINS,
        direction: com.autoledger.data.model.RuleDirection = com.autoledger.data.model.RuleDirection.ANY,
        enabled: Boolean = true,
        priority: Int = com.autoledger.data.local.AutoCategoryRuleEntity.DEFAULT_PRIORITY,
    ) = com.autoledger.data.local.AutoCategoryRuleEntity(
        id = 1L,
        name = "$value → ${category.label}",
        matchField = field,
        matchType = type,
        matchValue = value,
        transactionDirection = direction,
        targetCategory = category,
        enabled = enabled,
        priority = priority,
        createdAt = 0L,
        updatedAt = 0L,
    )

    private fun subject(merchant: String? = null, source: String? = null, direction: com.autoledger.data.model.TransactionType? = com.autoledger.data.model.TransactionType.EXPENSE) =
        AutoCategoryRuleMatcher.Subject(source = source, merchant = merchant, text = null, direction = direction)

    @Test
    fun autoCategoryRuleWinsOverEveryLowerLayer() {
        // 四个下层全部指向别的分类，看最上层是不是真的不被覆盖：
        // 金额规则 → 住房，学到的习惯 → 旅行，关键词「瑞幸」→ 餐饮，2.50 元启发式 → 交通。
        val suggestion = requireNotNull(
            TransactionClassifier.suggest(
                amount = BigDecimal("2.50"),
                occurredAt = EVENING,
                rules = listOf(rule("2.50", TimeBucket.EVENING, Category.HOUSING)),
                merchant = "瑞幸咖啡",
                autoRules = listOf(autoRule("瑞幸", Category.UTILITIES)),
                subject = subject(merchant = "瑞幸咖啡"),
                direction = TransactionType.EXPENSE,
                learnedPreferences = learned(habit("瑞幸咖啡", Category.TRAVEL)),
            ),
        )

        assertEquals(Category.UTILITIES, suggestion.category)
        assertEquals("AUTO_RULE", suggestion.origin)
        assertFalse("规则命中仍是系统给出的分类，需要用户确认后才算已确认", suggestion.confirmed)
    }

    @Test
    fun autoCategoryRuleStillAppliesWhenLowerLayersAreTurnedOff() {
        // 收入 / 退款只跑自动归类这一层——但这一层必须生效，否则方向字段就是摆设。
        val suggestion = requireNotNull(
            TransactionClassifier.suggest(
                amount = BigDecimal("3000.00"),
                occurredAt = EVENING,
                rules = emptyList(),
                merchant = "某某公司",
                autoRules = listOf(
                    autoRule("某某公司", Category.UTILITIES, direction = com.autoledger.data.model.RuleDirection.INCOME),
                ),
                subject = subject(merchant = "某某公司", direction = TransactionType.INCOME),
                lowerLayers = false,
                direction = TransactionType.INCOME,
                learnedPreferences = learned(habit("某某公司", Category.HOUSING, direction = TransactionType.INCOME)),
            ),
        )
        assertEquals(Category.UTILITIES, suggestion.category)

        // 没有规则命中时，关掉下层就该什么都不给，而不是回落到习惯或启发式。
        assertNull(
            TransactionClassifier.suggest(
                amount = BigDecimal("2.50"),
                occurredAt = EVENING,
                rules = emptyList(),
                merchant = "某某公司",
                autoRules = emptyList(),
                subject = subject(merchant = "某某公司"),
                lowerLayers = false,
                direction = TransactionType.INCOME,
                learnedPreferences = learned(habit("某某公司", Category.HOUSING, direction = TransactionType.INCOME)),
            ),
        )
    }

    @Test
    fun autoCategoryRuleNeedsASubjectToBeEvaluated() {
        // 没有交易切面就无从匹配来源/商户/文本——不能凭规则内容反推，只能退到下一层。
        val suggestion = requireNotNull(
            TransactionClassifier.suggest(
                amount = BigDecimal("26.00"),
                occurredAt = EVENING,
                rules = emptyList(),
                merchant = "瑞幸咖啡",
                autoRules = listOf(autoRule("瑞幸", Category.UTILITIES)),
                subject = null,
                direction = TransactionType.EXPENSE,
                learnedPreferences = learned(habit("瑞幸咖啡", Category.HOUSING)),
            ),
        )
        assertEquals("没有 subject 时退回下一层", Category.HOUSING, suggestion.category)
        assertEquals("LEARNED", suggestion.origin)
    }

    private companion object {
        fun at(hour: Int): Long = LocalDate.of(2026, 9, 22)
            .atTime(hour, 30)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

        val NOON = at(12)
        val EVENING = at(20)
    }
}
