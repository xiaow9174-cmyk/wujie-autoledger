package com.autoledger.classify

import com.autoledger.data.local.AutoCategoryRuleEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.MatchField
import com.autoledger.data.model.MatchType
import com.autoledger.data.model.RuleDirection
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 商户分类**黑盒矩阵**。
 *
 * 直接调用生产分类入口 [TransactionClassifier.suggest]，不读关键词表、不复制匹配逻辑——
 * 断言的只是「给定 merchant，最终分到哪一类」，与真实调用方看到的结果一致。
 *
 * 条件固定为「全新用户」：没有自动归类规则、没有金额规则、没有学习证据，
 * 所以结果只可能来自关键词表或落空。
 *
 * 本类**打印完整矩阵**（`system-out`），便于逐条核对，而不只是看哪条断言挂了。
 */
class MerchantClassificationMatrixTest {

    private val noon = LocalDate.of(2026, 9, 27).atTime(12, 0)
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** 生产入口：无规则、无学习、支出方向。 */
    private fun classify(merchant: String?): TransactionClassifier.Suggestion? =
        TransactionClassifier.suggest(
            amount = BigDecimal("27.50"),
            occurredAt = noon,
            rules = emptyList(),
            merchant = merchant,
            direction = TransactionType.EXPENSE,
        )

    private fun row(merchant: String?, expected: Category?): String {
        val result = classify(merchant)
        val normalized = MerchantNormalizer.normalize(merchant)
        val actual = result?.category?.label ?: "未分类"
        val origin = result?.origin ?: "FALLBACK"
        val ok = result?.category == expected
        return listOf(
            merchant ?: "(null)",
            normalized ?: "null",
            actual,
            origin,
            if (ok) "OK" else "MISMATCH(期望=${expected?.label ?: "未分类"})",
        ).joinToString("\t")
    }

    private fun printMatrix(title: String, cases: List<Pair<String?, Category?>>) {
        println("### $title")
        println(listOf("merchant", "normalized", "分类", "来源", "结果").joinToString("\t"))
        cases.forEach { (merchant, expected) -> println(row(merchant, expected)) }
        println()
    }

    @Test
    fun printFoodAndTransportAndRest() {
        printMatrix(
            "餐饮",
            listOf(
                "瑞幸咖啡" to Category.FOOD,
                "瑞幸咖啡广州大学城店" to Category.FOOD,
                "江西小炒" to Category.FOOD,
                "江西小炒王" to Category.FOOD,
                "重庆小面" to Category.FOOD,
                "兰州拉面" to Category.FOOD,
                "沙县小吃" to Category.FOOD,
                "蜜雪冰城" to Category.FOOD,
                "霸王茶姬" to Category.FOOD,
                "麦当劳" to Category.FOOD,
                "肯德基" to Category.FOOD,
                "海底捞" to Category.FOOD,
                "遇见小面" to Category.FOOD,
                "冰糖葫芦" to Category.FOOD,
                "老长沙臭豆腐" to Category.FOOD,
                "某某饭店" to Category.FOOD,
                "某某餐厅" to Category.FOOD,
                "某某食堂" to Category.FOOD,
                "某某咖啡" to Category.FOOD,
                "某某奶茶" to Category.FOOD,
            ),
        )
        printMatrix(
            "交通",
            listOf(
                "滴滴出行" to Category.TRANSPORT,
                "滴滴快车" to Category.TRANSPORT,
                "高德打车" to Category.TRANSPORT,
                "曹操出行" to Category.TRANSPORT,
                "T3出行" to Category.TRANSPORT,
                "广州地铁" to Category.TRANSPORT,
                "广州公交" to Category.TRANSPORT,
                "中国铁路12306" to Category.TRANSPORT,
                "中石化加油站" to Category.TRANSPORT,
                "停车费" to Category.TRANSPORT,
            ),
        )
        printMatrix(
            "购物",
            listOf(
                "淘宝" to Category.SHOPPING,
                "京东" to Category.SHOPPING,
                "拼多多" to Category.SHOPPING,
                "美宜佳" to Category.SHOPPING,
                "全家便利店" to Category.SHOPPING,
                "711便利店" to Category.SHOPPING,
                "沃尔玛" to Category.SHOPPING,
                "山姆会员店" to Category.SHOPPING,
                // 这两家卖的是电子产品，归「数码」比归「购物」更准确；
                // 表里本来就有「华为」→ 数码，小米之家与之一致。
                "华为商城" to Category.DIGITAL,
                "小米之家" to Category.DIGITAL,
            ),
        )
        printMatrix(
            "娱乐 / 医疗 / 教育 / 通讯",
            listOf(
                "腾讯视频" to Category.ENTERTAINMENT,
                "爱奇艺" to Category.ENTERTAINMENT,
                "Steam" to Category.ENTERTAINMENT,
                "万达影城" to Category.ENTERTAINMENT,
                "猫眼电影" to Category.ENTERTAINMENT,
                "广东省人民医院" to Category.MEDICAL,
                "某某大药房" to Category.MEDICAL,
                "某某口腔" to Category.MEDICAL,
                "某某诊所" to Category.MEDICAL,
                "暨南大学" to Category.EDUCATION,
                "某某培训学校" to Category.EDUCATION,
                "某某书店" to Category.EDUCATION,
                "中国移动" to Category.UTILITIES,
                "中国联通" to Category.UTILITIES,
                "中国电信" to Category.UTILITIES,
            ),
        )
        printMatrix(
            "未知 / 不应乱猜",
            listOf(
                "张三" to null,
                "李四" to null,
                "广州某某有限公司" to null,
                "某某商贸有限公司" to null,
                "ABC科技" to null,
                "测试商户123" to null,
            ),
        )
    }

    @Test
    fun printStoreSuffixVariants() {
        printMatrix(
            "门店后缀与噪声",
            listOf(
                "瑞幸咖啡" to Category.FOOD,
                "瑞幸咖啡（广州大学城店）" to Category.FOOD,
                "瑞幸咖啡-番禺店" to Category.FOOD,
                "LUCKIN COFFEE 瑞幸咖啡" to Category.FOOD,
                "江西小炒" to Category.FOOD,
                "江西小炒·番禺店" to Category.FOOD,
                "江西小炒(大学城店)" to Category.FOOD,
                "江西小炒餐饮店" to Category.FOOD,
                "滴滴出行" to Category.TRANSPORT,
                "滴滴出行-网约车" to Category.TRANSPORT,
            ),
        )
    }

    /** 金额本身绝不能产生分类——这条曾经被 `2.00–3.00 → 交通` 违反过。 */
    @Test
    fun amountsAloneNeverProduceACategory() {
        println("### merchant = null，只有金额")
        listOf("3.00", "5.00", "14.80", "27.50", "100.00", "1000.00").forEach { amount ->
            val result = TransactionClassifier.suggest(
                amount = BigDecimal(amount), occurredAt = noon, rules = emptyList(),
                merchant = null, direction = TransactionType.EXPENSE,
            )
            println("¥$amount\t${result?.category?.label ?: "未分类"}\t${result?.origin ?: "FALLBACK"}")
            assertNull("¥$amount 没有商户时不许给出分类，实际得到 ${result?.category}", result)
        }
        println()
    }

    // ── 优先级：只验证，不改 ────────────────────────────────────

    private fun habit(category: Category, top: Int = 3) = MerchantCategoryPreference(
        merchantNormalized = "瑞幸咖啡", direction = TransactionType.EXPENSE,
        topCategory = category, topCount = top, secondCategory = null, secondCount = 0,
        totalEvidence = top,
    )

    private fun wechatAutoRule(target: Category) = AutoCategoryRuleEntity(
        0, "瑞幸到某类", MatchField.MERCHANT, MatchType.CONTAINS, "瑞幸",
        RuleDirection.EXPENSE, target, true, 100, 1, 2,
    )

    @Test
    fun keywordClassifiesWhenThereIsNothingStronger() {
        val result = classify("瑞幸咖啡")
        println("优先级 0：仅关键词 → ${result?.category?.label} / ${result?.origin}")
        org.junit.Assert.assertEquals(Category.FOOD, result?.category)
        org.junit.Assert.assertEquals("KEYWORD", result?.origin)
    }

    @Test
    fun userLearningOutranksTheKeywordTable() {
        val result = TransactionClassifier.suggest(
            amount = BigDecimal("27.50"), occurredAt = noon, rules = emptyList(),
            merchant = "瑞幸咖啡", direction = TransactionType.EXPENSE,
            learnedPreferences = MerchantCategoryPreference.index(listOf(habit(Category.ENTERTAINMENT))),
        )
        println("优先级 3：高可信学习 → ${result?.category?.label} / ${result?.origin} / ${result?.reason}")
        org.junit.Assert.assertEquals("用户学到的是娱乐，不该被关键词的餐饮顶掉", Category.ENTERTAINMENT, result?.category)
        org.junit.Assert.assertEquals("LEARNED", result?.origin)
    }

    @Test
    fun userLearningBelowThresholdFallsBackToKeyword() {
        val result = TransactionClassifier.suggest(
            amount = BigDecimal("27.50"), occurredAt = noon, rules = emptyList(),
            merchant = "瑞幸咖啡", direction = TransactionType.EXPENSE,
            // 只有 2 条证据，未达 CategoryLearningPolicy 的阈值。
            learnedPreferences = MerchantCategoryPreference.index(listOf(habit(Category.ENTERTAINMENT, top = 2))),
        )
        println("优先级 3（未达阈值）：→ ${result?.category?.label} / ${result?.origin}")
        org.junit.Assert.assertEquals("KEYWORD", result?.origin)
    }

    @Test
    fun autoCategoryRuleStillOutranksEverything() {
        val result = TransactionClassifier.suggest(
            amount = BigDecimal("27.50"), occurredAt = noon, rules = emptyList(),
            merchant = "瑞幸咖啡",
            autoRules = listOf(wechatAutoRule(Category.SHOPPING)),
            subject = AutoCategoryRuleMatcher.Subject(
                source = "com.tencent.mm", merchant = "瑞幸咖啡", text = null,
                direction = TransactionType.EXPENSE,
            ),
            direction = TransactionType.EXPENSE,
            learnedPreferences = MerchantCategoryPreference.index(listOf(habit(Category.ENTERTAINMENT))),
        )
        println("优先级 1：用户显式规则 → ${result?.category?.label} / ${result?.origin}")
        org.junit.Assert.assertEquals("用户写死的规则必须赢过学习与关键词", Category.SHOPPING, result?.category)
        org.junit.Assert.assertEquals("AUTO_RULE", result?.origin)
    }

    // ── 误伤检查：新增词的边界必须写清楚，而不是假设它安全 ──────

    @Test
    fun theRiskOfAddingUniversityIsContainedByLongestMatchFirst() {
        // 「大学」是这批新增词里唯一有真实误伤面的：`瑞幸咖啡（广州大学城店）` 里就含它。
        // 拦住它的是「最长匹配优先」加「同长时餐饮排在教育之前」——
        // 下面三条就是把这个顺序钉死的证据。
        org.junit.Assert.assertEquals(
            "咖啡 与 大学 同为 2 字，餐饮先命中",
            Category.FOOD, classify("瑞幸咖啡（广州大学城店）")?.category,
        )
        org.junit.Assert.assertEquals(
            "奶茶 与 大学 同为 2 字，餐饮先命中",
            Category.FOOD, classify("大学城奶茶")?.category,
        )
        org.junit.Assert.assertEquals(
            "「便利店」3 字比「大学」长，购物先命中",
            Category.SHOPPING, classify("大学城便利店")?.category,
        )
    }

    @Test
    fun knownBoundariesOfTheNewKeywords() {
        // 这几条是**已知边界**，写出来而不是假装不存在：
        // 新词按子串匹配，「出行用品」「视频监控」这类复合词会被拉进交通 / 娱乐。
        // 判断为可接受：这类店名罕见，错了用户改一次即可，而学习会记住他的选择；
        // 反过来（不加这些词）则是每天都能遇到的漏分类。
        org.junit.Assert.assertEquals(Category.TRANSPORT, classify("出行用品")?.category)
        // 「视频」这条过宽的词已经删掉：它会把「视频监控安装」拉进娱乐。
        // 娱乐的召回改由「腾讯视频」「爱奇艺」「优酷」这些完整品牌词承担，各得其所。
        org.junit.Assert.assertNull(
            "视频监控安装不是娱乐消费，宁可未分类",
            classify("视频监控安装"),
        )
    }

    /**
     * 本轮新增的品牌词（三星/苹果/小米/一加/魅族）本身没有误伤面，
     * 有误伤面的是它们和通用词相遇的时候：「三星级酒店」里有「三星」，
     * 「苹果官方商城」里有「商城」，「魅族专卖店」里有「专卖店」。
     *
     * 拦住它们的是两条既有规则，这里把交叉点钉死，避免以后调词序时悄悄失守：
     * 一是最长匹配优先；二是同长时按 `ENTRIES` 里分类的**声明顺序**，
     * 旅行排在数码之前、餐饮排在教育之前。
     */
    @Test
    fun ambiguousBrandWordsAreContainedByLongestMatchAndDeclarationOrder() {
        // 三星 与 酒店 同为 2 字，旅行先声明 → 旅行
        org.junit.Assert.assertEquals(
            "「三星级酒店」不是数码产品",
            Category.TRAVEL, classify("三星级酒店")?.category,
        )
        // 三星 与 手机 同为 2 字，两者都在数码 → 数码
        org.junit.Assert.assertEquals(Category.DIGITAL, classify("三星手机专卖")?.category)
        // 商城 / 专卖店 5 字的组合词压过 3 字的「专卖店」
        org.junit.Assert.assertEquals(Category.DIGITAL, classify("苹果官方商城")?.category)
        org.junit.Assert.assertEquals(Category.DIGITAL, classify("魅族专卖店")?.category)
        // 没有品牌时，通用词仍归通用分类
        org.junit.Assert.assertEquals(Category.SHOPPING, classify("某某专卖店")?.category)
        org.junit.Assert.assertEquals(Category.TRAVEL, classify("某某酒店")?.category)
    }

    /**
     * 「机票」只能有一个归属：它属于旅行，不属于交通。重复归属会让排序决定结果。
     *
     * 但带航司前缀时不成立——「南方航空」4 字长于「机票」2 字，最长匹配先命中交通。
     * 这是上一轮就把「南方航空 → 交通」定下来的结果，本轮不改它，
     * 而是把这个交叉点如实写出来。两种读法都能自圆其说（机票是出行、也是交通），
     * 真正的风险是它没被写下来。
     */
    @Test
    fun airTicketsBelongToTravelOnly() {
        org.junit.Assert.assertEquals(Category.TRAVEL, classify("机票")?.category)
        org.junit.Assert.assertEquals(1, KeywordCategoryTable.wordOwners["机票"]?.size)
        org.junit.Assert.assertEquals(
            "航司名比「机票」长，先命中交通——已知的归属交叉点",
            Category.TRANSPORT, classify("南方航空机票")?.category,
        )
    }

    @Test
    fun broadWordsThatMustNeverBeKeywordsStayUnknown() {        // 「店」「公司」「服务」「生活」这类词一旦进表，几乎所有商户都会被误分类。
        // 这条测试不是验证它们「碰巧没被加」，而是把这条红线写成断言：
        // 真有人加了，这里会立刻红。
        listOf("XX公司", "服务中心", "生活馆", "某某店", "综合服务部").forEach { merchant ->
            org.junit.Assert.assertNull(
                "「$merchant」不该被任何关键词命中",
                classify(merchant),
            )
        }
    }
}
