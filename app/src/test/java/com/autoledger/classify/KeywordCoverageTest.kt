package com.autoledger.classify

import com.autoledger.data.model.Category
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 关键词**覆盖率**测试集。
 *
 * 与 `MerchantClassificationMatrixTest` 的分工：那个关注「边界与误伤」（该不命中的别命中），
 * 这个关注「召回」（日常商户该命中的要命中）。两边都直接调用生产入口，不复制匹配逻辑。
 *
 * 用例全部是**期望明确**的商户：不收录分类归属本身有争议的（例如「苹果官方旗舰店」——
 * 苹果是数码、旗舰店是购物，谁赢都能自圆其说），那类留给歧义专项。
 */
class KeywordCoverageTest {

    private val noon = LocalDate.of(2026, 9, 27).atTime(12, 0)
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun classify(merchant: String): Category? =
        TransactionClassifier.suggest(
            amount = BigDecimal("27.50"),
            occurredAt = noon,
            rules = emptyList(),
            merchant = merchant,
            direction = TransactionType.EXPENSE,
        )?.category

    // ── 测试集 ────────────────────────────────────────────────

    private val food = listOf(
        // 连锁品牌
        "瑞幸咖啡", "星巴克", "麦当劳", "肯德基", "KFC", "塔斯汀", "汉堡王", "必胜客",
        "海底捞", "呷哺呷哺", "真功夫", "喜茶", "奈雪的茶", "蜜雪冰城", "霸王茶姬",
        "古茗", "茶百道", "沪上阿姨", "书亦烧仙草", "尊宝披萨", "华莱士", "蜜雪冰城",
        // 通用品类
        "江西小炒", "湖南小炒", "农家小炒", "重庆小面", "兰州拉面", "沙县小吃",
        "螺蛳粉", "麻辣烫", "烧腊饭", "糖水铺", "遇见小面", "冰糖葫芦", "老长沙臭豆腐",
        "某某面馆", "某某火锅店", "某某烧烤", "某某茶饮", "某某咖啡", "某某奶茶",
        "某某食堂", "某某餐厅", "某某饭店", "某某甜品店", "某某烘焙坊", "某某面包店",
        "某某快餐店", "某某米粉店", "某某烧腊店", "某某酒楼",
    )

    private val transport = listOf(
        "滴滴出行", "滴滴快车", "曹操出行", "T3出行", "高德打车", "花小猪",
        "哈啰单车", "青桔单车", "神州租车", "首汽约车", "广州地铁", "广州公交",
        "中国铁路12306", "12306火车票", "中石化加油站", "中国石油加油",
        "停车费", "某某停车场", "高速ETC", "过路费", "某某机场", "某某航空",
        "某某高铁", "某某火车票代售",
    )

    private val shopping = listOf(
        "淘宝", "天猫", "京东", "拼多多", "唯品会", "闲鱼", "得物",
        "山姆会员店", "沃尔玛", "盒马鲜生", "永辉超市", "大润发",
        "美宜佳", "罗森便利店", "全家便利店", "711便利店", "苏宁易购", "宜家家居",
        "某某超市", "某某便利店", "某某百货", "某某商城", "某某服饰店",
        "某某鞋业", "某某生鲜", "某某母婴店", "某某零食店", "某某家居",
    )

    private val entertainment = listOf(
        "Steam", "腾讯视频", "爱奇艺", "优酷", "哔哩哔哩", "B站",
        "网易云音乐", "QQ音乐", "猫眼电影", "淘票票", "万达影城",
        "某某KTV", "某某网吧", "某某乐园", "某某景区门票",
    )

    private val medical = listOf(
        "广东省人民医院", "老百姓大药房", "海王星辰", "益丰大药房", "大参林",
        "某某口腔", "某某牙科", "某某诊所", "某某门诊", "某某体检",
        "某某眼科", "某某中医院", "某某药店",
    )

    private val education = listOf(
        "暨南大学", "某某大学", "某某学院", "某某培训学校", "某某教育",
        "某某课程", "某某书店", "某某教材", "某某考试报名", "某某文具店",
    )

    private val utilities = listOf(
        "中国移动", "中国联通", "中国电信", "某某话费充值", "某某宽带", "某某流量充值",
    )

    private val digital = listOf(
        "华为商城", "小米之家", "Apple Store", "OPPO官方商城", "vivo官方商城",
        "荣耀商城", "某某数码", "某某手机店", "某某电脑城",
    )

    private val housing = listOf(
        "某某物业", "某某房租", "某某租金", "某某家政", "某某装修",
    )

    private val travel = listOf(
        "某某酒店", "携程旅行", "飞猪旅行", "某某民宿", "某某机票",
    )

    /** 门店后缀 / 地区前缀 / 括号 / 横杠 / 中英文混排都要能命中，否则覆盖率是假的。 */
    private val variants = listOf(
        "瑞幸咖啡（广州大学城店）" to Category.FOOD,
        "瑞幸咖啡-番禺店" to Category.FOOD,
        "LUCKIN COFFEE 瑞幸咖啡" to Category.FOOD,
        "广州瑞幸咖啡" to Category.FOOD,
        "江西小炒·番禺店" to Category.FOOD,
        "江西小炒(大学城店)" to Category.FOOD,
        "滴滴出行-网约车" to Category.TRANSPORT,
        "某某便利店（天河店）" to Category.SHOPPING,
        "某某大药房·连锁" to Category.MEDICAL,
        "广州某某口腔门诊" to Category.MEDICAL,
        "某某超市-增城店" to Category.SHOPPING,
        "某某影城（番禺店）" to Category.ENTERTAINMENT,
    )

    private fun allCases(): List<Triple<String, Category, String>> = buildList {
        fun add(group: String, list: List<String>, category: Category) {
            list.forEach { add(Triple(it, category, group)) }
        }
        add("餐饮", food, Category.FOOD)
        add("交通", transport, Category.TRANSPORT)
        add("购物", shopping, Category.SHOPPING)
        add("娱乐", entertainment, Category.ENTERTAINMENT)
        add("医疗", medical, Category.MEDICAL)
        add("教育", education, Category.EDUCATION)
        add("通讯", utilities, Category.UTILITIES)
        add("数码", digital, Category.DIGITAL)
        add("住房", housing, Category.HOUSING)
        add("旅行", travel, Category.TRAVEL)
        variants.forEach { (merchant, category) -> add(Triple(merchant, category, "门店变体")) }
    }

    @Test
    fun coverageReportAndAssertions() {
        val cases = allCases()
        var correct = 0
        val uncategorized = mutableListOf<String>()
        val wrong = mutableListOf<String>()
        val byGroup = linkedMapOf<String, IntArray>()  // [总, 正确]

        cases.forEach { (merchant, expected, group) ->
            val actual = classify(merchant)
            val bucket = byGroup.getOrPut(group) { intArrayOf(0, 0) }
            bucket[0]++
            when {
                actual == expected -> { correct++; bucket[1]++ }
                actual == null -> uncategorized += "$merchant（期望 ${expected.label}）"
                else -> wrong += "$merchant（期望 ${expected.label}，实得 ${actual.label}）"
            }
        }

        println("### 词表规模：共 ${KeywordCategoryTable.size} 条")
        KeywordCategoryTable.countsByCategory().forEach { (category, count) -> println("${category.label}	$count") }
        println()
        println("### 覆盖率报告")
        println("总用例\t${cases.size}\t正确\t$correct\t未分类\t${uncategorized.size}\t错分\t${wrong.size}")
        byGroup.forEach { (group, counts) ->
            println("$group\t${counts[1]}/${counts[0]}")
        }
        if (uncategorized.isNotEmpty()) {
            println("--- 未分类 ---")
            uncategorized.forEach { println(it) }
        }
        if (wrong.isNotEmpty()) {
            println("--- 错分 ---")
            wrong.forEach { println(it) }
        }

        assertEquals("未分类的商户：$uncategorized", 0, uncategorized.size)
        assertEquals("错分的商户：$wrong", 0, wrong.size)
    }

    /**
     * 同一个词不能出现在两个分类里。
     *
     * 这不是洁癖：重复词的结果由 [KeywordCategoryTable] 里分类的**声明顺序**静默决定，
     * 于是 `文具` 归购物还是教育、`机票` 归交通还是旅行，取决于谁写在前面——
     * 读代码的人看不出，改顺序的人也不知道自己改了什么。
     * 扩词时这两个词真的同时进了两类，就是这条测试要防住的那类错误。
     */
    @Test
    fun noKeywordAppearsInTwoCategories() {
        val duplicates = KeywordCategoryTable.wordOwners
            .filterValues { it.size > 1 }
            .map { (word, owners) -> "$word → ${owners.joinToString("/") { it.label }}" }
        assertEquals("同一个词不能同时属于两个分类：$duplicates", 0, duplicates.size)
    }

    /** 词库规模：本轮目标是把覆盖率做上去，规模本身也要有个下限盯着。 */
    @Test
    fun theTableIsBigEnoughToCoverDailyMerchants() {
        assertEquals("总词条数应达到覆盖日常商户的量级", true, KeywordCategoryTable.size >= 600)
        val thin = KeywordCategoryTable.countsByCategory().filterValues { it < 10 }
        assertEquals("每个核心分类都应有足够词条：$thin", 0, thin.size)
    }
}
