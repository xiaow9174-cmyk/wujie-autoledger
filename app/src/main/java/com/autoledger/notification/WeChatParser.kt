package com.autoledger.notification

import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal

/**
 * 微信支付通知解析器。
 *
 * 只识别 2026-09-22 真机样本里确认的那一种格式（原文见
 * `samples/2026-09-22-wechat-pay-9.00.txt`）：
 *
 *     title = 微信支付
 *     text  = [11条]微信支付: 已支付¥9.00
 *
 * 两点必须记住：
 *
 * 1. `[N条]` 前缀的**语义尚未确认**——可能是「微信支付」会话的未读数，也可能是多笔交易被聚合
 *    的条数。这里只把它当可选的显示装饰剥掉（由 [NotificationNormalizer] 完成），
 *    **不据此推断有几笔交易**。
 * 2. **通知里没有商户名**，所以 `merchant` 恒为 null。这不是解析遗漏，是通知本身没有这个信息。
 *
 * ## 三条刻意的设计
 *
 * **识别不了不猜。** 格式不认识就返回 [ParseResult.Unknown]，绝不返回一个「大概对」的金额——
 * 一个能跑但解析错的账，比没有账更难排查。
 *
 * **方向不默认。** 参考项目 Seamless 在判不出收支方向时默认按支出处理，那会把一笔退款记成
 * 一笔新支出，双向错账。这里方向只有两种来源：已验证的格式，或者交给用户判断。
 *
 * **金额固定两位小数。** 千位逗号只在**严格三位分组**时接受（`¥1,234.56`），
 * 畸形写法（`¥1,23.45`）仍然落空——读错金额比读不出金额糟得多。
 */
class WeChatParser : PaymentParser {

    override val id: String = ID
    override val version: Int = VERSION

    override val packages: Set<String> = setOf(PACKAGE)

    override val displayName: String = "微信"

    override fun isEnabled(settings: com.autoledger.settings.AppSettings): Boolean =
        settings.wechatListeningEnabled

    override fun parse(notification: NormalizedNotification): ParseResult {
        val title = notification.title
        if (title != PAY_CHAT_TITLE) {
            // 2026-09-24 真机证据（samples/2026-09-24-wechat-transfer-no-amount.txt）：
            // 好友转账发生时，通知只有「[转账] 已被接收」，**没有金额**。
            // 这是一笔真实金融事件，直接 Ignore 等于漏账；但金额未知也不能入账，
            // 所以落 NeedsReview：类型已知是转账，对象取标题（联系人），金额交给用户或增强识别补全。
            if (TRANSFER_ACCEPTED.containsMatchIn(notification.body)) {
                return ParseResult.NeedsReview(
                    parserId = id,
                    parserVersion = version,
                    reason = "微信好友转账：系统通知未提供金额，需要补录或由增强识别补全",
                    amount = null,
                    transactionType = TransactionType.TRANSFER,
                    merchant = title?.trim()?.takeIf { it.isNotEmpty() },
                    occurredAt = notification.source.postTime,
                    confidence = ParseConfidence.LOW,
                )
            }
            if (TRANSFER_PREFIX.containsMatchIn(notification.body)) {
                // 有 [转账] 结构但状态文案没验证过（如「已被领取」）：保留原文供研究，不猜。
                return ParseResult.Unknown(
                    parserId = id,
                    parserVersion = version,
                    reason = "疑似转账通知，但正文不在已验证范围；已保留原文，可作为新样本",
                )
            }
            return ParseResult.Ignore(
                parserId = id,
                parserVersion = version,
                reason = "不是微信支付会话（标题为「${title ?: "空"}」），不是支付通知",
            )
        }

        val hit = PAYMENT.find(notification.body)
            ?: return ParseResult.Unknown(
                parserId = id,
                parserVersion = version,
                reason = "微信支付会话，但通知格式不在已验证范围内；已保留原文，可作为新样本",
            )

        return ParseResult.Success(
            parserId = id,
            parserVersion = version,
            reason = "标题为「微信支付」且正文匹配「已支付¥X.XX」",
            amount = BigDecimal(hit.groupValues[1].replace(",", "")),
            transactionType = TransactionType.EXPENSE,
            merchant = null,
            occurredAt = notification.source.postTime,
            confidence = ParseConfidence.HIGH,
        )
    }

    companion object {
        const val ID = "wechat"
        const val VERSION = 2
        const val PACKAGE = "com.tencent.mm"
        const val PAY_CHAT_TITLE = "微信支付"

        /**
         * 只匹配真机验证过的转账接收文案：「[转账] 已被接收」（2026-09-24 样本）。
         *
         * **刻意不做任何泛化**——其他转账状态（如「已被领取」「已收钱」）没有真实样本，
         * 让它们落 Unknown 保留原文，而不是进待确认：NeedsReview 的错误源是「把噪声当交易」，
         * Unknown 的错误源只是「少研究了一条样本」，后者代价小得多。
         * `^[转账]` 锚定开头：聊天正文里「转账」两个字到处都是，不能放开匹配。
         */
        private val TRANSFER_ACCEPTED = Regex("""^\[转账]\s*已被接收""")

        /** [转账] 结构前缀：有它说明这不是普通聊天，但状态文案是否可解析要再看。 */
        private val TRANSFER_PREFIX = Regex("""^\[转账]""")

        /**
         * 匹配支付文案。
         *
         * - `(?:\[\d+条])?` —— 可选的聚合前缀。归一化本该已经剥掉它，这里再容忍一次是防回归：
         *   万一归一化出问题，宁可少一次匹配失败，也不要静默丢掉一笔真实支付。
         * - `[:：]` —— 半角或全角冒号，归一化后应是半角，同样为容错保留。
         * - `(?<![\d,])(\d{1,3}(?:,\d{3})+\.\d{2}|\d+\.\d{2})(?![\d,])` —— 金额固定两位小数，
         *   两种写法都收：带千位逗号的（`1,234.56`，逗号**必须三位一组**）与不带的（`123456.78`）。
         *   两条分支都必要：只写逗号分支会漏掉 `¥123456.78` 这种没分隔符的大额，
         *   只写 `\d+` 又会让 `¥1,234.56` 匹配成 `234.56`——读错金额比读不出金额糟得多。
         *   两侧的 `(?<![\d,])` / `(?![\d,])` 保证不从一个更长数字里截一段。
         *   逗号分支要求至少一组 `,\d{3}`，所以 `¥1,23.45` 这类畸形写法直接落空。
         *
         * **不用 `^` 锚定**：归一化会把多个文本字段合并（`text` / `bigText` / `textLines` 等），
         * 合并顺序不保证支付短语一定在最前面。精度由标题闸门保证——只有「微信支付」这个
         * 服务号会话里的通知才可能走到这里。
         */
        private val PAYMENT = Regex(
            """(?:\[\d+条])?微信支付[:：]\s*已支付¥(?<![\d,])(\d{1,3}(?:,\d{3})+\.\d{2}|\d+\.\d{2})(?![\d,])"""
        )
    }
}
