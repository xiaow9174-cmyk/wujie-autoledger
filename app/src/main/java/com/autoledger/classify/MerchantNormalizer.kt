package com.autoledger.classify

/**
 * 商户名归一化。
 *
 * 学习键必须足够稳定：`瑞幸咖啡（望京店）` 和 `瑞幸咖啡(望京店)` 是同一家店，
 * `瑞幸 咖啡` 和 `瑞幸咖啡` 也应当命中同一条历史。所以把空白与常见分隔符、
 * 括号、点号统一去掉，并统一小写（英文品牌 `STARBUCKS` / `Starbucks` 要能对上）。
 *
 * **保留中文原字**：不做繁简转换、不做同音归并——那需要词库，猜错了会把两个不同的商户
 * 合成一个，比漏匹配更难发现。
 *
 * ## 支付渠道不是商户
 *
 * 微信支付通知的标题就是「微信支付」，解析器把它当 merchant 带了出来；支付宝账单里也常见
 * `支付宝-瑞幸咖啡` 这种写法。如果照单全收，用户对每一笔微信支出选的分类都会记到
 * 「微信支付」这一个键上——统计出来的不是任何一家店的习惯，而是一团噪声，
 * 还会以极高置信度自动套用到所有微信交易上。
 *
 * 处理分两种：
 *
 * - 渠道名后面**明确跟着分隔符**（`支付宝-瑞幸咖啡`）→ 剥掉渠道名，学真实商户。
 * - 整串**就是渠道名**（`微信支付`）→ 返回 null，没有可学的对象。
 *
 * 不做模糊猜测：`微信支付给暨南大学第二食堂` 这类没有分隔符的结构保持原样，
 * 宁可学不到，也不要剥错。
 */
object MerchantNormalizer {

    private val NOISE = Regex("""[\s\-_()（）\[\]【】{}.,，。:：;；·、/\\|"'“”‘’]+""")

    /** 渠道名 + 分隔符。有分隔符才说明后面跟的是真实交易对方。 */
    private val PLATFORM_PREFIX = Regex(
        """^(微信支付|微信|支付宝|alipay|wechat\s?pay|银联|云闪付|银行卡|云支付)\s*[-—–:：·]\s*""",
        RegexOption.IGNORE_CASE,
    )

    /** 整串就是渠道名，没有任何交易对方信息。 */
    private val PLATFORM_ONLY = Regex(
        """^(微信支付|微信|支付宝|alipay|wechat\s?pay|银联|云闪付|银行卡|云支付)$""",
        RegexOption.IGNORE_CASE,
    )

    fun normalize(merchant: String?): String? {
        val trimmed = merchant?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val withoutPlatform = trimmed.replace(PLATFORM_PREFIX, "").trim()
        if (PLATFORM_ONLY.matches(withoutPlatform)) return null
        val cleaned = withoutPlatform.replace(NOISE, "")
        return cleaned.lowercase().takeIf { it.isNotEmpty() }
    }
}
