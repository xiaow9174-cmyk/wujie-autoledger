package com.autoledger.notification

/**
 * 支付宝通知里「明确不是一笔已完成交易」的内容判定。
 *
 * ## 为什么单独一层
 *
 * 支付宝通知不只有支付回执：推广、优惠券、历史支出提醒、账单汇总都用同一个通道发出来。
 * 它们里有方向词（「银行卡有支出」）、有时间词（「昨日」），却没有金额——
 * 于是 v1/v2 会把它们送进「待确认」，让用户去补一个**根本不存在的金额**。
 *
 * 但反过来也不能一律当广告：真实支付通知可能被截断，金额读不出来而交易是真的。
 * 所以这里的每个判定都必须与「交易证据」对照，而不是单看有没有金额。
 *
 * ## 两条原则
 *
 * **一、只作用于支付宝来源。** 词表按支付宝推送的写法收集，不放进通用噪声表——
 * 「昨日」「账单」「明细」在微信与银行通知里都可能出现在真交易中（延迟送达、历史日期），
 * 全局屏蔽会把真账一起丢掉。
 *
 * **二、交易证据优先。** 出现完成态短语（已支付 / 付款成功 / 到账…）时一律不判噪声；
 * 金额若被交易动词绑定（「消费 ¥16」），也不按汇总丢弃——那更像一笔具体交易，
 * 宁可让用户多确认一次，也不能因为几个词把真账静默吞掉。
 */
internal object AlipayNoise {

    /** 判定结果。中文理由写给用户看，[code] 是机器可读的原因码（trace / 统计用）。 */
    enum class Kind(val reason: String, val code: String) {
        /** 推广、优惠、活动：不是交易。 */
        PROMOTION("支付宝推广内容，不是一笔交易", AlipayTrace.PROMOTION_FILTERED),

        /** 历史账单汇总 / 支出提醒 / 引导查看明细：不是一笔新交易。 */
        SUMMARY(
            "支付宝历史账单汇总或支出提醒，不是一笔新交易",
            AlipayTrace.SUMMARY_FILTERED,
        ),

        /**
         * 红包 / 券 / 积分等**权益提醒**：待领取、待使用、即将失效。
         *
         * 为什么单独一类而不是塞进推广：「红包」在本项目里同时是收入动词
         * （[PaymentVerbs]），`你有淘宝闪购5元红包今晚失效` 因此被判成收入 5.00 元进了待确认。
         * **「红包」本身不是收到钱的证据**——收到钱会有完成态（已到账/已收到），
         * 而待领取、即将失效只是权益提醒。
         */
        UNCLAIMED_BENEFIT(
            "支付宝红包/优惠权益提醒，不是一笔已发生的交易",
            AlipayTrace.BENEFIT_FILTERED,
        ),
    }

    /**
     * 判定顺序：**权益提醒在前**。
     *
     * 「红包 / 优惠券 / 积分」这几个词同时躺在通用噪声表与权益词表里，
     * 先判权益才能让诊断说出「这是没用的权益」而不是笼统的「这是广告」——
     * 两者的排查方向不同（前者要问「金额从哪来」，后者要问「为什么被当成交易」）。
     *
     * @param hasBoundAmount 通知里有没有**被交易动词绑定**的金额（如「消费 ¥16」）。
     *   有它就不按「提醒」丢弃；汇总之类的硬证据不受它影响，见 [isSummary]。
     */
    fun classify(text: String, hasBoundAmount: Boolean): Kind? = when {
        isUnclaimedBenefit(text) -> Kind.UNCLAIMED_BENEFIT
        isPromotion(text) -> Kind.PROMOTION
        isSummary(text, hasBoundAmount) -> Kind.SUMMARY
        else -> null
    }

    /**
     * 权益提醒。**两部分判据，缺一不可。**
     *
     * ### 一、权益词出现了，但没有任何「钱动了」的证据
     *
     * 判据刻意不是「今晚失效」这类状态词的黑名单——那样只会挡掉见过的那一条，
     * 换个说法（即将过期、快去使用、恭喜获得）又会漏回来。这里要的是
     * **权益词 + 没有完成态 = 权益提醒**。
     *
     * ### 二、完成态词是真的出现了，但它的**宾语是权益而不是资金**
     *
     * 「已到账」「已领取」在 v4 里被当成「钱已经进账」的证据，于是
     * `已到账5元优惠券` 被判成 INCOME 5.00 直接入账、`你已领取5元红包` 进了待确认。
     * 两者都不对：**动作＋对象＋金额**才是证据，「到账」的对象是券不是钱。
     *
     * 宾语靠**位置**判，不靠词表全局命中：[BENEFIT_ACTION] 前后各留一个小窗口，
     * 窗口里出现权益词、且没有 [CASH_WORDS] 说明这是资金，才算「权益到账」。
     * 于是：
     *
     * - `已到账5元优惠券` / `5元代金券已到账` / `你已领取5元红包` → 权益提醒；
     * - `支付宝到账 ¥50.00` / `你的账户到账 50.00元` → 没有权益词，走正常收款路径；
     * - `红包已到账，余额增加50.00元` → 有 [CASH_WORDS] 的资金证据，不按权益丢弃。
     *
     * 本函数自带完成态检查，不依赖调用方先判一次——它是「什么算权益提醒」的唯一定义处，
     * 单条通知、聚合子通知与旧待确认重判走的都是它。
     */
    private fun isUnclaimedBenefit(text: String): Boolean {
        if (benefitArrival(text)) return true
        if (hasCompletedTransaction(text)) return false
        return hasBenefitWord(text)
    }

    /**
     * 完成态动词的**宾语是权益**：动词旁边挨着权益词，且整段没有资金证据。
     *
     * 窗口取「前 4 后 6」：中文回执里宾语紧跟在动词后面（`已到账5元优惠券`，
     * 「到账」后第 3 个字就是「优惠券」），前置定语则在动词之前
     * （`5元代金券已到账`，前 3 个字是「代金券」）。窗口再放宽会把**另一句**
     * 里提到的权益算到这笔钱头上。
     */
    private fun benefitArrival(text: String): Boolean {
        if (CASH_WORDS.any { text.contains(it) }) return false
        return BENEFIT_ACTION.findAll(text).any { match ->
            val before = text.substring((match.range.first - ACTION_BEFORE).coerceAtLeast(0), match.range.first)
            val after = text.substring(match.range.last + 1, (match.range.last + 1 + ACTION_AFTER).coerceAtMost(text.length))
            HARD_BENEFIT_WORDS.any { before.contains(it) || after.contains(it) }
        }
    }

    private fun hasBenefitWord(text: String): Boolean = BENEFIT_WORDS.any { text.contains(it) }

    /**
     * 完成态动词：说明「某样东西已经到手」。
     *
     * **不带 `红包`**：`红包` 本身是宾语而不是动作，把它写进来会让
     * `红包到账50元` 这种真收款被这条规则接走（它应该由 [benefitArrival] 按宾语判）。
     */
    private val BENEFIT_ACTION = Regex("""已?到账|已领取|领取成功|已收到|已入账|入账成功|已发放""")

    private const val ACTION_BEFORE = 4
    private const val ACTION_AFTER = 6

    /**
     * 权益词。**只收「带金额也仍然可能是权益」的词**：
     * 「优惠」「立减」这类会出现在真回执里的词不在这里（它们由完成态与金额绑定兜底）。
     */
    private val BENEFIT_WORDS = listOf(
        "红包", "优惠券", "代金券", "立减金", "满减券", "新人券", "专享券", "消费券",
        "礼品卡", "积分", "权益", "体验金", "免费领", "返红包",
        "优惠码", "兑换券", "折扣券", "免单券", "卡券", "券包", "体验券", "加油券",
    )

    /**
     * 「已经是钱」的词：出现它就不再按权益提醒丢弃。
     *
     * `余额` / `账户` / `现金` / `银行卡` 说明这条通知在说资金本身，
     * 而不是「你有一张券」。宁可让真收款进待确认由用户确认，也不能静默丢掉。
     */
    private val CASH_WORDS = listOf("余额", "现金", "银行卡", "零钱", "账户", "已入银行卡")

    /**
     * 「到账 / 领取」的宾语是这些词时，即便没带「券」字也是权益。
     * 与 [BENEFIT_WORDS] 分开，是因为 `会员`、`额度` 出现在**真交易**文案里的概率明显更高，
     * 只在宾语位置才承认它们。
     */
    private val HARD_BENEFIT_WORDS = BENEFIT_WORDS + listOf("会员", "额度", "奖品", "权益卡")

    /**
     * 这条通知在说「一笔交易已经完成」。
     *
     * 比 [PaymentSignal.hasStrongSignal] 宽一点：`您的付款已完成` 这种被截断的真实回执
     * 没有「付款成功」这样的固定短语，但它确实在宣告完成。**没有这条证据、又完全没有金额**
     * 的通知才判定为不是交易。
     *
     * **只管字面证据，不做宾语判断。** [isUnclaimedBenefit] 会先用 [benefitArrival]
     * 把「到账 / 领取的是一张券」这类情形接走，所以这里保留字面语义是安全的：
     * 调用方要问的是「文本里有没有宣告完成的词」，不是「钱是不是真的到了」。
     */
    fun hasCompletedTransaction(text: String): Boolean =
        PaymentSignal.hasStrongSignal(text) || COMPLETED.any { text.contains(it) }

    /** 推广内容。营销噪声表（[PaymentSignal.looksLikeNoise]）之外，补上支付宝特有的广告语。 */
    private fun isPromotion(text: String): Boolean =
        PaymentSignal.looksLikeNoise(text) || PROMOTION.any { text.contains(it) }

    /**
     * 汇总 / 提醒。
     *
     * 两类分开处理，因为它们对金额的敏感度不同：
     *
     * 1. **合计词**（累计 / 合计 / 汇总 / 总额）描述的必然是**多笔的合计**，
     *    一笔具体交易不会这么写，所以即使带金额也不能入账。
     * 2. **入口词**（账单 / 明细 / 去查 / 点此查看）只是「点这里看更多」的说法，
     *    真实支付回执里也会有（`点此查看详情` 就在已验证的真机样本里）。
     *    所以它必须与时间范围词同时出现，**并且**没有交易动词绑定的金额，才算提醒。
     */
    private fun isSummary(text: String, hasBoundAmount: Boolean): Boolean = when {
        AGGREGATE.any { text.contains(it) } -> true
        !hasBoundAmount -> SCOPE.any { text.contains(it) } && ENTRY.any { text.contains(it) }
        else -> false
    }

    /**
     * 完成态补充词。
     *
     * `已收到` / `已领取` 是为红包类收款加的：真机语义里「红包已收到」与
     * 「红包待领取」是两件事，前者是钱已经进账，后者只是提醒。没有这两个词，
     * 真实收款会落进权益提醒被忽略。
     *
     * **v5 补充**：这两个词在 v4 被当成「钱已经进账」的证据，于是
     * `你已领取5元红包` 一路走到待确认。现在 [isUnclaimedBenefit] 会先看这两个动词的
     * **宾语**——宾语是券 / 红包本体时按权益提醒处理，宾语是余额 / 账户时仍然照上面这条走。
     */
    private val COMPLETED = listOf(
        "已完成", "已成功", "付款完成", "支付完成", "扣款完成", "交易完成",
        "转账成功", "已转账", "已转出", "已收款", "已扣费", "支付成功",
        "已收到", "已领取", "已入账",
    )

    /**
     * 支付宝推广语。**只收交易回执里不会出现的词**：
     * 「优惠」「立减」这类会出现在真回执里的词不在这里，它们由完成态与金额绑定来兜底。
     */
    private val PROMOTION = listOf(
        "省一笔", "还能省", "更省", "省钱", "省下", "划算",
        "领券", "限时", "抽奖", "中奖", "签到", "开通会员", "问卷", "邀请好友",
        "特价", "秒杀", "折扣", "抽好礼", "瓜分",
    )

    /** 合计词：只可能描述多笔的合计。 */
    private val AGGREGATE = listOf(
        "累计", "合计", "汇总", "总额", "共支出", "共消费", "总支出", "总收入",
        "年度报告", "消费报告", "收支报告", "账单汇总",
    )

    /** 时间范围词。单独出现不算证据——真实交易也会提到「昨日」。 */
    private val SCOPE = listOf(
        "昨日", "昨天", "上周", "本周", "上月", "本月", "上个月", "今年", "去年",
        "近7天", "近30天", "近一周", "近一月", "近半年", "当日",
    )

    /** 入口词：引导去看明细，本身不是交易。 */
    private val ENTRY = listOf(
        "明细", "账单", "去查", "查看", "点此", "点击",
    )
}
