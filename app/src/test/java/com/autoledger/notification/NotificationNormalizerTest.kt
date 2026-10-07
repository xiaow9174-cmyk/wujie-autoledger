package com.autoledger.notification

import com.autoledger.data.model.NotificationData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationNormalizerTest {

    private fun notification(
        title: String? = "微信支付",
        text: String? = null,
        bigText: String? = null,
        subText: String? = null,
        summaryText: String? = null,
        infoText: String? = null,
        textLines: List<String> = emptyList(),
        ticker: String? = null,
        messages: List<String> = emptyList(),
    ) = NotificationData(
        packageName = "com.tencent.mm",
        notificationKey = "0|com.tencent.mm|-656511598|null|10310",
        notificationId = -656511598,
        postTime = 1_790_064_000_000,
        flags = 0,
        group = null,
        groupKey = null,
        channelId = null,
        title = title,
        text = text,
        subText = subText,
        bigText = bigText,
        summaryText = summaryText,
        infoText = infoText,
        template = null,
        textLines = textLines,
        ticker = ticker,
        messages = messages,
        extras = emptyMap(),
    )

    @Test
    fun `keeps the real sample intact apart from the aggregation prefix`() {
        val result = NotificationNormalizer.normalize(
            notification(text = "[11条]微信支付: 已支付¥9.00")
        )
        assertEquals("微信支付: 已支付¥9.00", result.body)
        assertEquals(11, result.aggregatedCount)
        assertEquals("[11条]微信支付: 已支付¥9.00", result.rawBody)
    }

    @Test
    fun `strips every bracket form of the prefix and records the count`() {
        val forms = mapOf(
            "[2条]微信支付: 已支付¥1.00" to 2,
            "［10条］微信支付: 已支付¥1.00" to 10,
            "【3条】微信支付: 已支付¥1.00" to 3,
            "(4条)微信支付: 已支付¥1.00" to 4,
            "（5条）微信支付: 已支付¥1.00" to 5,
        )
        for ((raw, expected) in forms) {
            val result = NotificationNormalizer.normalize(notification(text = raw))
            assertEquals(raw, expected, result.aggregatedCount)
            assertEquals(raw, "微信支付: 已支付¥1.00", result.body)
        }
    }

    @Test
    fun `strips the bare prefix only in front of a pay phrase`() {
        val stripped = NotificationNormalizer.normalize(
            notification(text = "11条微信支付: 已支付¥9.00")
        )
        assertEquals("微信支付: 已支付¥9.00", stripped.body)
        assertEquals(11, stripped.aggregatedCount)

        // 「今天买了3条鱼」不该被当成聚合前缀。
        val untouched = NotificationNormalizer.normalize(
            notification(text = "今天买了3条鱼花了20.00元")
        )
        assertEquals("今天买了3条鱼花了20.00元", untouched.body)
        assertNull(untouched.aggregatedCount)
    }

    @Test
    fun `converts full width digits and colon`() {
        val result = NotificationNormalizer.normalize(notification(text = "微信支付：已支付¥１６.００"))
        assertEquals("微信支付:已支付¥16.00", result.body)
    }

    @Test
    fun `unifies the full width yen sign`() {
        val result = NotificationNormalizer.normalize(notification(text = "已支付￥9.00"))
        assertEquals("已支付¥9.00", result.body)
    }

    @Test
    fun `keeps the full width dollar sign so a usd amount cannot become cny`() {
        val result = NotificationNormalizer.normalize(notification(text = "已支付＄9.00"))
        assertEquals("已支付＄9.00", result.body)
    }

    @Test
    fun `keeps bank card brackets because they carry the card type`() {
        val result = NotificationNormalizer.normalize(
            notification(text = "使用【工商银行储蓄卡(7619)】支付16.90元")
        )
        assertEquals("使用【工商银行储蓄卡(7619)】支付16.90元", result.body)
        assertNull(result.aggregatedCount)
    }

    @Test
    fun `prefers the longer of two contained bodies`() {
        val result = NotificationNormalizer.normalize(
            notification(
                text = "已支付¥9.00",
                bigText = "[11条]微信支付: 已支付¥9.00",
            )
        )
        assertEquals("微信支付: 已支付¥9.00", result.body)
        assertEquals(11, result.aggregatedCount)
    }

    @Test
    fun `collapses whitespace including full width spaces and newlines`() {
        val result = NotificationNormalizer.normalize(
            notification(text = "已支付¥9.00　\n  微信支付")
        )
        assertEquals("已支付¥9.00 微信支付", result.body)
    }

    @Test
    fun `joins text lines and drops the ones already contained elsewhere`() {
        val result = NotificationNormalizer.normalize(
            notification(text = "已支付¥9.00", textLines = listOf("已支付¥9.00", "商户：测试"))
        )
        assertEquals("已支付¥9.00 商户:测试", result.body)
    }

    @Test
    fun `returns an empty body when the notification carries no text`() {
        val result = NotificationNormalizer.normalize(notification(title = null))
        assertEquals("", result.body)
        assertNull(result.aggregatedCount)
        assertNull(result.title)
    }

    @Test
    fun `keeps the title separate from the body`() {
        val result = NotificationNormalizer.normalize(
            notification(text = "[11条]微信支付: 已支付¥9.00")
        )
        assertEquals("微信支付", result.title)
        assertEquals("微信支付 微信支付: 已支付¥9.00", result.searchableText)
    }

    @Test
    fun `ticker contributes when extras carry no body`() {
        // 少数机型把正文只放在 ticker 上（通知栏滚动那一条）。只读 extras 会整条漏掉。
        val result = NotificationNormalizer.normalize(
            notification(text = null, bigText = null, ticker = "微信支付: 已支付¥9.00"),
        )
        assertEquals("微信支付: 已支付¥9.00", result.body)
    }

    @Test
    fun `messaging style messages join the body`() {
        // 部分 ROM 用 MessagingStyle 下发，正文既不在 EXTRA_TEXT 也不在 EXTRA_BIG_TEXT。
        val result = NotificationNormalizer.normalize(
            notification(text = null, messages = listOf("微信支付: 已支付¥27.50")),
        )
        assertEquals("微信支付: 已支付¥27.50", result.body)
    }

    @Test
    fun `containment dedup still keeps the longer text with ticker and messages present`() {
        // 互含去重必须对新增的两路来源同样生效，否则同一句话会被拼两遍，
        // 正则虽然仍能命中，但诊断日志会变得没法读。
        val result = NotificationNormalizer.normalize(
            notification(
                text = "微信支付: 已支付¥9.00",
                ticker = "已支付¥9.00",
                messages = listOf("微信支付: 已支付¥9.00"),
            ),
        )
        assertEquals("微信支付: 已支付¥9.00", result.body)
    }
}
