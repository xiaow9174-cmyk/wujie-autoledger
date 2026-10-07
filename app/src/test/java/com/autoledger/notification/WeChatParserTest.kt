package com.autoledger.notification

import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.model.NotificationData
import com.autoledger.data.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class WeChatParserTest {

    private val sampleTimestamp = 1_790_064_000_000L

    /**
     * 默认值就是 2026-09-22 的真机样本（`samples/2026-09-22-wechat-pay-9.00.txt`），
     * 其余用例只改需要变化的那一两个字段。
     */
    private fun normalized(
        title: String? = "微信支付",
        text: String? = "[11条]微信支付: 已支付¥9.00",
        postTime: Long = sampleTimestamp,
    ): NormalizedNotification = NotificationNormalizer.normalize(
        NotificationData(
            packageName = "com.tencent.mm",
            notificationKey = "0|com.tencent.mm|-656511598|null|10310",
            notificationId = -656511598,
            postTime = postTime,
            flags = 0,
            group = null,
            groupKey = null,
            channelId = null,
            title = title,
            text = text,
            subText = null,
            bigText = null,
            summaryText = null,
            infoText = null,
            template = null,
            textLines = emptyList(),
            extras = emptyMap(),
        )
    )

    private val parser = WeChatParser()

    private fun successOf(result: ParseResult): ParseResult.Success {
        assertTrue("expected Success but was $result", result is ParseResult.Success)
        return result as ParseResult.Success
    }

    @Test
    fun parsesTheRealDeviceSample() {
        val success = successOf(parser.parse(normalized()))

        assertEquals(BigDecimal("9.00"), success.amount)
        assertEquals(TransactionType.EXPENSE, success.transactionType)
        assertEquals(sampleTimestamp, success.occurredAt)
        assertEquals(ParseConfidence.HIGH, success.confidence)
        assertEquals(WeChatParser.ID, success.parserId)
        assertEquals(WeChatParser.VERSION, success.parserVersion)
    }

    @Test
    fun merchantStaysNullBecauseTheNotificationHasNone() {
        assertNull(successOf(parser.parse(normalized())).merchant)
    }

    @Test
    fun toleratesEveryAggregationPrefixForm() {
        val amounts = mapOf(
            "[11条]微信支付: 已支付¥9.00" to "9.00",
            "［3条］微信支付: 已支付¥12.30" to "12.30",
            "【7条】微信支付: 已支付¥1.00" to "1.00",
            "(2条)微信支付: 已支付¥0.01" to "0.01",
            "微信支付: 已支付¥100.00" to "100.00",
        )
        for ((raw, expected) in amounts) {
            val success = successOf(parser.parse(normalized(text = raw)))
            assertEquals(raw, BigDecimal(expected), success.amount)
        }
    }

    @Test
    fun readsAmountsWithLeadingZerosAndLargeValues() {
        assertEquals(
            BigDecimal("0.01"),
            successOf(parser.parse(normalized(text = "微信支付: 已支付¥0.01"))).amount,
        )
        assertEquals(
            BigDecimal("0.10"),
            successOf(parser.parse(normalized(text = "微信支付: 已支付¥0.10"))).amount,
        )
        assertEquals(
            BigDecimal("123456.78"),
            successOf(parser.parse(normalized(text = "微信支付: 已支付¥123456.78"))).amount,
        )
    }

    @Test
    fun acceptsTheFullWidthFormsThatNormalizationProduces() {
        // 原始通知可能是全角冒号和全角￥，归一化之后必须仍能匹配。
        val success = successOf(parser.parse(normalized(text = "微信支付：已支付￥16.00")))
        assertEquals(BigDecimal("16.00"), success.amount)
    }

    @Test
    fun findsThePhraseEvenWhenOtherFieldsWereMergedInFront() {
        val merged = NotificationNormalizer.normalize(
            NotificationData(
                packageName = "com.tencent.mm",
                notificationKey = "key",
                notificationId = 1,
                postTime = sampleTimestamp,
                flags = 0,
                group = null,
                groupKey = null,
                channelId = null,
                title = "微信支付",
                text = "点击查看详情",
                subText = null,
                bigText = "微信支付: 已支付¥9.00",
                summaryText = null,
                infoText = null,
                template = null,
                textLines = emptyList(),
                extras = emptyMap(),
            )
        )
        assertEquals(BigDecimal("9.00"), successOf(parser.parse(merged)).amount)
    }

    @Test
    fun aDifferentChatIsIgnoredRatherThanGuessedAt() {
        val result = parser.parse(normalized(title = "张三", text = "明天见"))
        assertTrue(result is ParseResult.Ignore)
        assertTrue((result as ParseResult.Ignore).reason.contains("不是微信支付会话"))
    }

    @Test
    fun aMissingTitleIsIgnored() {
        assertTrue(parser.parse(normalized(title = null)) is ParseResult.Ignore)
    }

    @Test
    fun anUnrecognisedFormatInThePaymentChatIsUnknownNotGuessed() {
        // 这是「值得研究但当前判不了」——微信支付会话说明确实是支付通知，
        // 只是格式没验证过。不能猜金额，也不能当成「不是交易」丢掉。
        val result = parser.parse(normalized(text = "微信支付: 你已成功付款"))
        assertTrue("expected Unknown but was $result", result is ParseResult.Unknown)
        assertTrue((result as ParseResult.Unknown).reason.contains("不在已验证范围内"))
    }

    @Test
    fun acceptsThousandsSeparatorsButOnlyWithStrictGrouping() {
        // 千位逗号**只在三位分组时**接受。`¥1,234.56` 是一笔真实金额，落空等于漏账；
        // 而 `¥1,23.45` 是畸形写法，必须落空——**关键是绝不能把 `¥1,234.56` 截成 `234.56`**，
        // 读错金额比读不出金额糟得多。
        assertEquals(
            BigDecimal("1234.56"),
            successOf(parser.parse(normalized(text = "微信支付: 已支付¥1,234.56"))).amount,
        )
        assertEquals(
            BigDecimal("1234567.89"),
            successOf(parser.parse(normalized(text = "微信支付: 已支付¥1,234,567.89"))).amount,
        )
        // 分组不对的一律落空，而不是读成 `1,23.45` 或 `23.45`。
        listOf("¥1,23.45", "¥12,34.56", "¥1,2345.67", "¥,123.45").forEach { malformed ->
            assertTrue(
                "「$malformed」是畸形写法，必须落空",
                parser.parse(normalized(text = "微信支付: 已支付$malformed")) is ParseResult.Unknown,
            )
        }
    }

    @Test
    fun requiresExactlyTwoDecimals() {
        assertTrue(parser.parse(normalized(text = "微信支付: 已支付¥9")) is ParseResult.Unknown)
        assertTrue(parser.parse(normalized(text = "微信支付: 已支付¥9.0")) is ParseResult.Unknown)
        assertTrue(parser.parse(normalized(text = "微信支付: 已支付¥9.000")) is ParseResult.Unknown)
    }

    @Test
    fun neverDefaultsTheDirectionToExpense() {
        // 参考项目 Seamless 在判不出方向时默认按支出处理，那会把退款记成新支出。
        // 这里方向只有两个来源：已验证的格式，或者交给用户。
        val unknown = parser.parse(normalized(text = "微信支付: 收到退款"))
        assertTrue(unknown !is ParseResult.Success)
    }

    @Test
    fun reasonExplainsTheDecisionInPlainLanguage() {
        assertTrue(successOf(parser.parse(normalized())).reason.contains("已支付"))
        assertTrue((parser.parse(normalized(title = "张三")) as ParseResult.Ignore).reason.isNotBlank())
        assertTrue((parser.parse(normalized(text = "微信支付: 未知")) as ParseResult.Unknown).reason.isNotBlank())
    }

    @Test
    fun onlyHandlesWeChat() {
        assertTrue(parser.handles("com.tencent.mm"))
        assertTrue(!parser.handles("com.eg.android.AlipayGphone"))
        assertTrue(!parser.handles("com.android.shell"))
    }

    @Test
    fun keepsTheOriginalTextForLaterReference() {
        // 解析结果不带原文，原文由调用方持有——确认它确实还完整留在归一化结果里。
        assertEquals("[11条]微信支付: 已支付¥9.00", normalized().rawBody)
    }

    // ── 2026-09-24 真机样本：好友转账通知不带金额（samples/2026-09-24-wechat-transfer-no-amount.txt）──

    private fun needsReviewOf(result: ParseResult): ParseResult.NeedsReview {
        assertTrue("expected NeedsReview but was $result", result is ParseResult.NeedsReview)
        return result as ParseResult.NeedsReview
    }

    @Test
    fun realTransferNotificationGoesToNeedsReviewInsteadOfIgnore() {
        val review = needsReviewOf(parser.parse(normalized(title = "王俊", text = "[转账] 已被接收")))

        assertNull("通知里没有金额，绝不能猜一个", review.amount)
        assertEquals(TransactionType.TRANSFER, review.transactionType)
        assertEquals("王俊", review.merchant)
        assertEquals(sampleTimestamp, review.occurredAt)
        assertEquals(ParseConfidence.LOW, review.confidence)
        assertTrue(review.reason.contains("金额"))
    }

    @Test
    fun transferPatternIsAnchoredToTheBracketPrefix() {
        // 聊天里说「转账」两个字不能触发：正文必须以 [转账] 开头。
        val ignored = parser.parse(normalized(title = "张三", text = "明天转账给你 [转账] 已被接收"))
        assertTrue("body 中段的转账字样不该命中", ignored is ParseResult.Ignore)
    }

    @Test
    fun unverifiedTransferStatusesStayUnknownRatherThanReviewed() {
        // 「已被领取」没有真实样本：进 Unknown 保留原文供研究，不进待确认——不猜格式。
        val unknown = parser.parse(normalized(title = "李四", text = "[转账] 已被领取"))
        assertTrue(unknown is ParseResult.Unknown)
    }

    @Test
    fun transferSampleWithAggregationPrefixStillMatches() {
        // [N条] 与 [转账] 前缀并存时，归一化剥掉 [N条]，正则仍锚定 [转账] 命中。
        val review = needsReviewOf(parser.parse(normalized(title = "王俊", text = "[2条][转账] 已被接收")))
        assertEquals(TransactionType.TRANSFER, review.transactionType)
    }
}
