package com.autoledger.notification

/**
 * 调试期的“疑似支付”提示词。
 *
 * 这不是支付解析器：不提取金额，也不提取商户。真正的解析在 WeChatParser 里。
 * 真实微信支付通知样本之后再写，避免凭空假设通知格式。
 *
 * 关键词有两个用途：在调试日志里高亮可能相关的通知；以及当
 * [com.autoledger.settings.AppSettings.logAllWeChatNotifications] 关闭时，作为是否记录的闸门。
 * 后一种情况下漏一个词就等于丢掉样本，所以除完整短语外也收录“支付”“付款”这类高精度短词。
 */
object PaymentHint {

    private val KEYWORDS = listOf(
        // 微信
        "微信支付",
        // 支付宝 / 银行卡（来源换了，词没换就没样本可研究）
        "支付宝",
        "付款成功",
        "到账",
        "入账",
        "人民币",
        "尾号",
        "账户",
        // 通用交易词
        "支付",
        "付款",
        "支付成功",
        "已支付",
        "收款",
        "消费",
        "支出",
        "扣款",
        "交易",
        "转账",
        "退款",
        "零钱",
    )

    fun match(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        return KEYWORDS.filter { text.contains(it) }
    }
}
