package com.autoledger.classify

import com.autoledger.data.model.Category
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * **独立商户语料**（corpus）。
 *
 * 与 `KeywordCoverageTest` 的区别是**来源独立**：那一套是用词表里的词造的，
 * 天然容易 100%——写了什么就测什么。这一套按「真实账单里长什么样」来写：
 * 连锁品牌、姓氏小商户、地区前缀、门店后缀、路线/广场/大学城店、括号横杠、
 * 中英混排、以及一批**本该落未分类**的名字。
 *
 * 目的是测泛化：陌生的、没见过的小店能不能靠行业词分对。
 *
 * 三个指标分别统计，**不合并成一个通过率**：
 * - 正确率（recall）：该分对的有没有分对
 * - 未分类率：落空的比例——本轮主要要压的就是它
 * - 错分率：分到了**别的**分类的比例——这一项比未分类严重得多，
 *   因为它不会给用户「这里有笔账要补」的信号
 */
class IndependentMerchantCorpusTest {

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

    private fun food(vararg names: String) = names.map { it to Category.FOOD }
    private fun transport(vararg names: String) = names.map { it to Category.TRANSPORT }
    private fun shopping(vararg names: String) = names.map { it to Category.SHOPPING }
    private fun fun_(vararg names: String) = names.map { it to Category.ENTERTAINMENT }
    private fun medical(vararg names: String) = names.map { it to Category.MEDICAL }
    private fun education(vararg names: String) = names.map { it to Category.EDUCATION }
    private fun utilities(vararg names: String) = names.map { it to Category.UTILITIES }
    private fun digital(vararg names: String) = names.map { it to Category.DIGITAL }
    private fun housing(vararg names: String) = names.map { it to Category.HOUSING }
    private fun travel(vararg names: String) = names.map { it to Category.TRAVEL }

    /** 不该被任何词命中的名字：只含主体类型与泛指词，没有任何消费品类信息。 */
    private fun unknown(vararg names: String) = names.map { it to null }

    private val corpus: List<Pair<String, Category?>> = buildList {
        // ── 餐饮：连锁 + 姓氏小店 + 地区 + 后缀 ──
        addAll(food(
            "瑞幸咖啡", "星巴克(天河城店)", "麦当劳-正佳广场店", "肯德基 KFC",
            "喜茶（珠江新城店）", "蜜雪冰城·大学城店", "古茗奶茶", "茶百道",
            "塔斯汀中国汉堡", "老乡鸡(岗顶店)", "遇见小面-体育西路店",
            "太二酸菜鱼", "费大厨辣椒炒肉", "海底捞火锅", "西贝莜面村",
            "老王小炒", "阿强饭店", "刘记面馆", "张记拉面",
            "天天烧烤", "幸福茶饮", "春风咖啡", "陈记烧腊",
            "广州酒家", "陶陶居酒家", "点都德(北京路店)", "广式早茶",
            "兰州拉面（石牌店）", "沙县小吃-棠下店", "桂林米粉", "螺蛳粉研究所",
            "重庆小面(大学城店)", "江西小炒·番禺店", "湖南小炒王", "农家小炒肉",
            "杨国福麻辣烫", "张亮麻辣烫", "正新鸡排", "夸父炸串",
            "幸福西饼", "鲍师傅糕点", "好利来", "85度C",
            "华辉拉肠", "银记肠粉店", "文和友小龙虾", "木屋烧烤(岗顶店)",
            "猪脚饭快餐", "黄焖鸡米饭", "煲仔饭专门店", "现炒快餐",
            "真功夫(广州东站店)", "和府捞面", "陈香贵兰州牛肉面", "蒙自源米线",
            "喜姐炸串", "沪上阿姨鲜果茶", "柠季手打柠檬茶", "书亦烧仙草",
            "库迪咖啡", "Manner Coffee", "Tims咖啡", "益禾堂",
        ))
        // ── 交通：铁路/地铁/公交/客运/网约车/停车/加油/航空 ──
        addAll(transport(
            "中国铁路12306", "铁路12306购票", "12306火车票", "广州南站高铁票",
            "广州地铁", "深圳地铁乘车码", "北京地铁-10号线", "上海地铁",
            "武汉地铁", "南京地铁", "杭州地铁", "成都地铁", "佛山地铁",
            "广州公交", "深圳巴士集团", "样样巴士", "某某巴士", "新城公交集团",
            "宏达客运站", "天河客运站", "长途汽车票", "广州东站汽车客运",
            "羊城通充值", "岭南通", "深圳通", "北京市政交通一卡通",
            "滴滴出行", "滴滴快车-番禺", "花小猪打车", "高德打车",
            "曹操出行", "T3出行", "如祺出行", "享道出行", "阳光出行",
            "首汽约车", "嘀嗒出行顺风车", "哈啰单车", "青桔单车", "美团单车",
            "某某停车场", "停车缴费-天河", "中石化加油站", "中国石油加油",
            "壳牌加油站", "高速ETC通行费", "南方航空", "中国国航",
            "白云机场停车", "广州地铁乘车码",
        ))
        // ── 购物：商超/电商/服饰/家居/美妆 ──
        addAll(shopping(
            "华兴便利店", "新城超市", "永辉超市(天河店)", "沃尔玛-白云店",
            "山姆会员商店", "盒马鲜生", "大润发", "华润万家",
            "美宜佳(棠下店)", "全家便利店", "罗森便利店", "711便利店",
            "便利蜂", "钱大妈生鲜", "百果园", "朴朴超市",
            "淘宝", "天猫超市", "京东商城", "拼多多", "唯品会",
            "闲鱼", "得物App", "苏宁易购", "抖音商城", "快手小店",
            "优衣库(正佳店)", "ZARA", "耐克旗舰店", "安踏体育", "李宁专卖店",
            "迪卡侬", "名创优品", "宜家家居", "屈臣氏", "丝芙兰",
            "某某百货", "天河城购物中心", "某某服饰店", "某某鞋业", "某某箱包店",
            "某某母婴店", "某某零食店", "某某五金店", "某某水果店", "某某化妆品店",
        ))
        // ── 娱乐 ──
        addAll(fun_(
            "星光影城", "万达影城(白云店)", "CGV影城", "博纳国际影城",
            "猫眼电影", "淘票票", "某某KTV", "纯K歌友会",
            "某某网吧", "某某电竞馆", "剧本杀推理社", "密室逃脱体验馆",
            "欢乐谷乐园", "长隆景区门票", "广州塔门票", "某某健身房",
            "某某瑜伽馆", "某某游泳馆", "羽毛球馆", "台球俱乐部",
            "Steam", "腾讯视频会员", "爱奇艺VIP", "优酷视频", "芒果TV",
            "哔哩哔哩大会员", "网易云音乐", "QQ音乐", "Xbox", "任天堂Switch",
        ))
        // ── 医疗 ──
        addAll(medical(
            "广东省人民医院", "中山大学附属第一医院", "广州市中医院",
            "天河区妇幼保健院", "某某社区卫生服务中心", "石牌街社区卫生服务",
            "仁爱口腔", "广州某某口腔门诊部", "某某牙科诊所", "某某眼科医院",
            "某某耳鼻喉科", "某某皮肤科门诊", "某某针灸推拿", "某某理疗馆",
            "某某体检中心", "美年大健康体检", "阳光大药房", "大参林药房",
            "海王星辰健康药房", "老百姓大药房", "益丰大药房", "叮当快药",
            "某某医务室", "某某门诊部", "某某中医馆",
        ))
        // ── 教育 ──
        addAll(education(
            "暨南大学", "某某大学", "广州某某学院", "某某中学", "某某小学",
            "某某幼儿园", "未来培训学校", "某某培训机构", "新东方教育",
            "学而思培优", "猿辅导网课", "作业帮直播课", "新华书店",
            "某某书店", "某某教材专营", "某某文具店", "考研报名费",
            "雅思考试报名", "某某驾校", "中国大学MOOC",
        ))
        // ── 生活缴费 ──
        addAll(utilities(
            "国家电网电费", "南方电网", "广州供电局", "自来水公司缴费",
            "广州燃气集团", "某某物业费", "手机话费充值", "中国移动话费",
            "中国联通宽带", "中国电信宽带费", "某某有线电视费", "暖气费",
            "某某流量充值", "电费代缴", "水费缴纳",
        ))
        // ── 数码 ──
        addAll(digital(
            "新时代数码", "华为商城", "小米之家(天河店)", "Apple Store",
            "苹果官方商城", "OPPO官方商城", "vivo体验店", "荣耀商城",
            "某某手机店", "某某电脑城", "某某数码城", "某某手机维修",
            "某某电脑维修", "某某手机配件", "某某键盘专卖", "三星体验店",
            "联想专卖店", "戴尔官方店", "某某电子城", "顺电",
        ))
        // ── 住房 ──
        addAll(housing(
            "某某房租", "某某公寓租金", "链家地产", "贝壳找房", "自如租房",
            "某某物业", "某某家政服务", "某某保洁", "某某搬家", "某某装修",
            "某某家装设计", "某某开锁", "某某家具城", "某某建材市场", "某某门窗",
        ))
        // ── 旅行 ──
        addAll(travel(
            "某某酒店", "汉庭酒店", "全季酒店(天河店)", "如家酒店", "亚朵酒店",
            "希尔顿酒店", "万豪酒店", "维也纳酒店", "某某民宿", "某某青年旅舍",
            "携程旅行", "飞猪旅行", "去哪儿网", "途牛旅游", "马蜂窝",
            "Airbnb", "Booking.com", "某某旅行社", "某某跟团游", "长隆度假区",
        ))
        // ── 回归：这些词曾经在整体重写词表时被静默丢掉，且当时没有任何测试发现 ──
        // 现在把它们放进语料，任何一次删词都会在这里变红。
        addAll(food("老王食堂", "街角早点", "早起早餐店", "塔可钟"))
        addAll(transport("神州租车行"))
        addAll(shopping("某某食品店"))
        addAll(fun_("横店影城", "大地影院"))
        addAll(education("晨光文具"))
        addAll(travel("某某青年旅舍", "航旅纵横"))
        addAll(digital("苹果", "Apple", "一加手机", "魅族专卖店"))

        // ── 未知：没有任何品类信息，必须落未分类 ──
        addAll(unknown(
            "张三", "李四", "王五", "广州某某有限公司", "某某商贸有限公司",
            "ABC科技", "测试商户123", "XXXX", "个体经营", "某某工作室",
            "某某服务中心", "某某集团有限公司", "财付通", "个人收款",
            "某某网络科技", "某某文化传播", "某某咨询", "微粒贷还款",
        ))
    }

    @Test
    fun corpusReportAndAssertions() {
        var correct = 0
        val uncategorized = mutableListOf<String>()
        val wrong = mutableListOf<String>()
        val wrongUnknown = mutableListOf<String>()

        corpus.forEach { (merchant, expected) ->
            val actual = classify(merchant)
            when {
                actual == expected -> correct++
                expected == null -> wrongUnknown += "$merchant → ${actual?.label}"
                actual == null -> uncategorized += "$merchant（期望 ${expected.label}）"
                else -> wrong += "$merchant（期望 ${expected.label}，实得 ${actual.label}）"
            }
        }

        val total = corpus.size
        println("### 独立语料报告")
        println("总样本\t$total")
        println("正确\t$correct\t${"%.1f".format(correct * 100.0 / total)}%")
        println("未分类\t${uncategorized.size}\t${"%.1f".format(uncategorized.size * 100.0 / total)}%")
        println("错分\t${wrong.size}\t${"%.1f".format(wrong.size * 100.0 / total)}%")
        println("未知样本被误分类\t${wrongUnknown.size}")
        if (uncategorized.isNotEmpty()) {
            println("--- 未分类 ---"); uncategorized.forEach { println(it) }
        }
        if (wrong.isNotEmpty()) {
            println("--- 错分 ---"); wrong.forEach { println(it) }
        }
        if (wrongUnknown.isNotEmpty()) {
            println("--- 未知样本被误分类 ---"); wrongUnknown.forEach { println(it) }
        }

        assertEquals("错分的商户：$wrong", 0, wrong.size)
        assertEquals("未知样本被误分类：$wrongUnknown", 0, wrongUnknown.size)
        assertEquals("未分类的商户：$uncategorized", 0, uncategorized.size)
    }
}
