package com.autoledger.notification

/**
 * 支付宝 / 银行卡两类「无固定句式」通知共用的判定件。
 *
 * 这两类通知的共同点是：**没有微信那种「已支付¥9.00」的固定格式**，方向和金额都得从自由文本里读。
 * 而自由文本里同时躺着余额、满减、日期、卡号——直接取一个数就会记出错账。
 *
 * 所以这里只做两件事，两件都是「闸」而不是「猜」：
 *
 * - [completionBound]：金额前面必须出现一个**完成态交易短语**（付款成功 / 已支付 / 到账…）。
 *   「消费券立减 ¥10」这种营销文案过不了这道闸。
 * - [merchant]：只认显式标签（`商户：`、`付款给`），不拿标题当商户名——
 *   标题既可能是 App 名也可能是推送栏目名，猜错会污染历史商户分类学习。
 */
object TransactionPatterns {

    /**
     * 完成态短语：出现在金额紧前面，说明这个数确实是一笔已完成交易的金额。
     *
     * `internal` 而非 `private`：[PaymentSignal] 需要同一份定义。
     * **两处各写一份必然会漂移**，而漂移的表现是「某个渠道的信号判定和解析判定不一致」。
     */
    internal val COMPLETION = listOf(
        "付款成功", "支付成功", "成功付款", "已支付", "已付款", "交易成功",
        "扣款成功", "已扣款", "扣款", "支出人民币", "消费人民币", "支付人民币",
        "已到账", "到账", "入账", "收款成功", "退款成功", "已退款", "收到转账",
        "转出", "汇出", "工资入账",
    )

    private const val CONTEXT_BEFORE = 24

    /** 金额匹配位置之前的上下文窗口。 */
    fun contextBefore(text: String, start: Int): String =
        text.substring((start - CONTEXT_BEFORE).coerceAtLeast(0), start)

    /** 金额是否被完成态短语界定——不是的话，它可能只是页面上的一个标价。 */
    fun completionBound(text: String, start: Int): Boolean {
        val context = contextBefore(text, start)
        return COMPLETION.any { context.contains(it) }
    }

    /**
     * 商户 / 对方。**只认显式标签。**
     * 支付宝标题常常是「支付宝」「服务通知」，银行通知标题常常是银行名——
     * 把它们当商户会把一条假商户写进 [com.autoledger.data.local.MerchantCategoryEntity]，
     * 之后所有同名来源都会被这条假映射带偏。
     */
    fun merchant(text: String): String? =
        MERCHANT.firstNotNullOfOrNull { pattern ->
            pattern.find(text)
                ?.groupValues?.get(1)
                ?.trim()
                ?.takeIf { it.length in 2..16 }
        }

    private val MERCHANT = listOf(
        Regex("""(?:付款给|转账给|收款方|付款方|商户|对方|收款人)\s*[:：*]?\s*([^\s，。,、；;¥￥*.\d]{2,16})"""),
    )
}
