package com.autoledger.capture

import java.math.BigDecimal

/**
 * 页面上的**无货币符号金额**（`-12.00`、`36.80`）。
 *
 * 微信的交易详情页把金额写成带符号的裸小数，没有 `¥`、也没有 `元`，
 * 所以 [com.autoledger.util.MoneyParser] 的货币形态路径一个都收不到它。
 * 补金额的**两条**路（支付详情页、转账详情页）都需要读它，判定必须同源——
 * 各写一份的后果是「同一个页面在一条路上读得出金额，在另一条路上读不出」。
 *
 * 排除规则比货币金额更保守：
 * - 紧前面是单号 / 尾号 / 卡号 / 余额 / 日期 / 编号 / 时间 → 不是这笔交易的钱；
 * - 前后还有别的数字（日期 `26.09.28`、时间 `14:30.50`）→ 不认；
 * - 整数没有小数点的不算——页面上到处是这样的数字（单号、页码、日期、手机号）。
 *
 * **只有恰好一个候选时返回**，多个就放弃：不知道哪一个是本笔金额时补上去就是错账。
 */
internal object PageAmounts {

    fun bareSigned(text: String): BigDecimal? {
        val found = BARE_AMOUNT.findAll(text).mapNotNull { match ->
            val before = text.substring((match.range.first - BEFORE_LABEL_WINDOW).coerceAtLeast(0), match.range.first)
            if (LABEL_BEFORE.containsMatchIn(before)) return@mapNotNull null
            runCatching { BigDecimal(match.value.replace(",", "").replace("−", "-")) }.getOrNull()
        }.toList()
        // 同一个数字在 text 与 contentDescription 上各出现一次是常见的，按**去重后**的数量算唯一。
        return found.distinct().singleOrNull()
    }

    /**
     * 带符号的小数金额。整数部分限 1–3 位，后面不能再跟小数点或冒号——
     * 这样 `26.09.28`（日期）与 `14:30.50`（时间）都不会被认成钱。
     */
    private val BARE_AMOUNT = Regex("""(?<![\d:.,])[-−]?(\d{1,3}(?:,\d{3})+|\d+)\.\d{2}(?![\d:.])""")

    /** 紧邻金额之前出现这些标签 → 那是单号/余额/优惠/日期，不是这笔交易的钱。 */
    private val LABEL_BEFORE = Regex(
        """订单号|交易单号|商户单号|支付单号|转账单号|单号|流水号|编号|尾号|卡号|账号|余额|剩余|可用|日期|时间|生效|到期|优惠|立减|折扣|满减|原价|手续费|服务费""",
    )

    private const val BEFORE_LABEL_WINDOW = 14
}
