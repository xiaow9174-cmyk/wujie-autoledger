package com.autoledger.notification

import com.autoledger.data.model.NotificationData
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 支付宝链路追踪的价值全在「真机上能定位到具体 stage」；但它的前提是
 * **trace 里绝不含通知正文、商户或金额值**。这组测试锁的就是这条隐私边界，
 * 以及阶段/原因码映射本身。
 */
class AlipayTraceTest {

    private fun notification(text: String?) = NotificationData(
        packageName = AlipayParser.PACKAGE,
        notificationKey = "0|${AlipayParser.PACKAGE}|7|null|10001",
        notificationId = 7,
        postTime = 1_790_064_000_000L,
        flags = 0,
        group = null,
        groupKey = "0|${AlipayParser.PACKAGE}|-1|null|10002",
        channelId = null,
        title = "支付宝",
        text = text,
        subText = null,
        bigText = null,
        summaryText = null,
        infoText = null,
        template = null,
        textLines = emptyList(),
        extras = emptyMap(),
    )

    private fun success(reason: String) = ParseResult.Success(
        parserId = "alipay",
        parserVersion = 2,
        reason = reason,
        amount = BigDecimal("1.00"),
        transactionType = TransactionType.EXPENSE,
        merchant = null,
        occurredAt = 0L,
        confidence = ParseConfidence.HIGH,
    )

    private fun review(reason: String, amount: BigDecimal? = null) = ParseResult.NeedsReview(
        parserId = "alipay",
        parserVersion = 2,
        reason = reason,
        amount = amount,
        transactionType = null,
        merchant = null,
        occurredAt = 0L,
        confidence = ParseConfidence.LOW,
    )

    private fun ignore(reason: String) = ParseResult.Ignore(
        parserId = "alipay",
        parserVersion = 2,
        reason = reason,
    )

    @Test fun describeNeverCarriesNotificationContent() {
        val detail = AlipayTrace.describe(
            notification("你在湖南云数信息科技有限公司有一笔3.50元的免密/自动扣款支付"),
        )

        assertFalse(detail.contains("湖南云数"))
        assertFalse(detail.contains("3.50"))
        assertFalse(detail.contains("免密"))
        assertTrue(detail.contains("keyHash="))
        assertTrue(detail.contains("textLength="))
        assertTrue(detail.contains("isGroupSummary=false"))
        assertTrue(detail.contains("fields=title,text"))
    }

    @Test fun describeCountsAmountCandidatesWithoutTheirValues() {
        val single = AlipayTrace.describe(notification("付款成功 ¥12.30"))
        val multiple = AlipayTrace.describe(notification("付款成功 ¥12.30，退款 ¥2.00"))

        assertTrue(single.contains("amountCandidates=1"))
        assertTrue(multiple.contains("amountCandidates=2"))
        assertFalse(multiple.contains("12.30"))
    }

    @Test fun presentFieldsListsOnlyFieldNames() {
        val data = notification("正文").copy(
            bigText = "展开正文",
            ticker = "滚动正文",
        )

        assertEquals("title,text,bigText,ticker", AlipayTrace.presentFields(data))
    }

    @Test fun presentFieldsIsEmptyMarkerWhenNothingReadable() {
        // 标题也置空才真的是「什么都读不到」；helper 默认带「支付宝」标题。
        val blank = notification(null).copy(title = null)

        assertEquals("none", AlipayTrace.presentFields(blank))
    }

    @Test fun confirmedOutcomeDistinguishesTemplateFromFreeTextGates() {
        assertEquals(
            AlipayTrace.PARSE_CONFIRMED to AlipayTrace.TEMPLATE_MATCH,
            AlipayTrace.parseOutcome(success("支付宝免密/自动扣款完成模板命中（真机样本验证）"), "x"),
        )
        assertEquals(
            AlipayTrace.PARSE_CONFIRMED to AlipayTrace.GATES_PASS,
            AlipayTrace.parseOutcome(success("支付宝通知同时读到完成态交易短语、唯一金额与单一方向"), "x"),
        )
    }

    @Test fun reviewOutcomeRanksAmbiguityOverMissingAmount() {
        assertEquals(
            AlipayTrace.AMBIGUOUS_AMOUNT,
            AlipayTrace.parseOutcome(review("支付宝通知里有多个金额，无法判断哪一个是本笔交易金额"), "x").second,
        )
        assertEquals(
            AlipayTrace.NO_AMOUNT,
            AlipayTrace.parseOutcome(review("支付宝通知里没有读到金额"), "x").second,
        )
        assertEquals(
            AlipayTrace.NO_PAYMENT_SIGNAL,
            AlipayTrace.parseOutcome(review("金额前面没有完成态交易短语", amount = BigDecimal("3.50")), "x").second,
        )
    }

    @Test fun autoPayFamilyNeedsReviewIsMarkedUnsupportedTemplate() {
        // 家族文案（免密/自动扣款）但模板没覆盖、又进不了账 → trace 必须给出
        // UNSUPPORTED_TEMPLATE，真机上一眼看出「还有哪种句式没被模板接住」。
        assertEquals(
            AlipayTrace.UNSUPPORTED_TEMPLATE,
            AlipayTrace.parseOutcome(
                review("金额前面没有完成态交易短语", amount = BigDecimal("16.00")),
                "你在某服务商户有一笔16元的免密/自动扣款相关提醒",
            ).second,
        )
    }

    @Test fun negativeRejectionAndPlainIgnoreMapDifferently() {
        assertEquals(
            AlipayTrace.PARSE_REJECTED to AlipayTrace.NEGATIVE_STATE,
            AlipayTrace.parseOutcome(ignore("支付宝通知的金额处于签约/授权/未来扣款/扣款失败等非完成语境，不入账"), "x"),
        )
        assertEquals(
            AlipayTrace.PARSE_IGNORED to AlipayTrace.NO_USABLE_TEXT,
            AlipayTrace.parseOutcome(ignore("支付宝通知里没有交易动词，不是一笔交易（如营销推送或系统消息）"), "  "),
        )
        assertEquals(
            AlipayTrace.PARSE_IGNORED to AlipayTrace.NO_PAYMENT_SIGNAL,
            AlipayTrace.parseOutcome(ignore("支付宝通知里没有交易动词，不是一笔交易（如营销推送或系统消息）"), "限时立减"),
        )
    }

    @Test fun unknownOutcomeMarksMissingParser() {
        val unknown = ParseResult.Unknown(
            parserId = "registry",
            parserVersion = 1,
            reason = "来源 com.example 还没有解析器；原文已保留，接入该渠道后可用于写规则",
        )

        assertEquals(
            AlipayTrace.PARSE_REJECTED to AlipayTrace.PARSER_NOT_SELECTED,
            AlipayTrace.parseOutcome(unknown, "x"),
        )
    }

    @Test fun v3NoiseRejectionsAreDistinguishableInTheTrace() {
        // 「通知没记账」必须能回答「被当成推广、被当成汇总，还是根本没有交易证据」——
        // 这三种判断要修的地方完全不同，混成一个 NO_PAYMENT_SIGNAL 等于没记。
        assertEquals(
            AlipayTrace.PARSE_IGNORED to AlipayTrace.PROMOTION_FILTERED,
            AlipayTrace.parseOutcome(ignore(AlipayNoise.Kind.PROMOTION.reason), "点餐用上，还能省一笔"),
        )
        assertEquals(
            AlipayTrace.PARSE_IGNORED to AlipayTrace.SUMMARY_FILTERED,
            AlipayTrace.parseOutcome(ignore(AlipayNoise.Kind.SUMMARY.reason), "昨日银行卡有支出，点此去查明细"),
        )
        assertEquals(
            AlipayTrace.PARSE_IGNORED to AlipayTrace.NO_COMPLETION_EVIDENCE,
            AlipayTrace.parseOutcome(ignore("支付宝通知里没有金额，也没有完成态证据，不是一笔交易"), "x"),
        )
    }

    @Test fun theRealParserReachesThoseReasonCodes() {
        // 上面那条用的是手写理由串；这里让真解析器跑一遍，保证理由串与映射没有脱节。
        val parser = AlipayParser()
        val promo = parser.parse(NotificationNormalizer.normalize(notification("点餐用上，还能省一笔")))
        val reminder = parser.parse(NotificationNormalizer.normalize(notification("昨日银行卡有支出，点此去查明细")))

        assertEquals(
            AlipayTrace.PROMOTION_FILTERED,
            AlipayTrace.parseOutcome(promo, "点餐用上，还能省一笔").second,
        )
        assertEquals(
            AlipayTrace.SUMMARY_FILTERED,
            AlipayTrace.parseOutcome(reminder, "昨日银行卡有支出，点此去查明细").second,
        )
    }
}
