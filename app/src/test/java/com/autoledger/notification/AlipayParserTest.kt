package com.autoledger.notification

import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.model.NotificationData
import com.autoledger.data.model.TransactionType
import com.autoledger.util.MoneyParser
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 支付宝解析器（v2）。
 *
 * 早期用例锁的是「闸」而不是「已验证句式」（当时没有真机样本）；
 * 2026-09-28 起有了第一条真实样本（samples/2026-09-28-alipay-350-mypay.txt），
 * 免密/自动扣款模板与未来态/失败态的拒绝从此也是**已验证行为**。
 */
class AlipayParserTest {

    private val sampleTime = 1_790_064_000_000L

    private fun normalized(
        title: String? = "支付宝",
        text: String? = null,
    ): NormalizedNotification = NotificationNormalizer.normalize(
        NotificationData(
            packageName = AlipayParser.PACKAGE,
            notificationKey = "0|${AlipayParser.PACKAGE}|1|null|10000",
            notificationId = 1,
            postTime = sampleTime,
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
        ),
    )

    private val parser = AlipayParser()

    /** 按字段位置构造通知：标题与正文可以放在 text / bigText / textLines 任一处。 */
    private fun at(
        text: String? = null,
        bigText: String? = null,
        textLines: List<String> = emptyList(),
        title: String? = "支付宝",
    ): NormalizedNotification = NotificationNormalizer.normalize(
        NotificationData(
            packageName = AlipayParser.PACKAGE,
            notificationKey = "0|${AlipayParser.PACKAGE}|1|null|10001",
            notificationId = 2,
            postTime = sampleTime,
            flags = 0,
            group = null,
            groupKey = null,
            channelId = null,
            title = title,
            text = text,
            subText = null,
            bigText = bigText,
            summaryText = null,
            infoText = null,
            template = null,
            textLines = textLines,
            extras = emptyMap(),
        ),
    )

    private fun success(result: ParseResult): ParseResult.Success {
        assertTrue("expected Success but was $result", result is ParseResult.Success)
        return result as ParseResult.Success
    }

    private fun needsReview(result: ParseResult): ParseResult.NeedsReview {
        assertTrue("expected NeedsReview but was $result", result is ParseResult.NeedsReview)
        return result as ParseResult.NeedsReview
    }

    @Test
    fun onlyHandlesTheAlipayPackage() {
        assertTrue(parser.handles("com.eg.android.AlipayGphone"))
        assertTrue(!parser.handles("com.tencent.mm"))
        assertTrue(!parser.handles("com.icbc"))
        assertTrue(parser.packages.contains("com.eg.android.AlipayGphone"))
    }

    @Test
    fun recordsAPaymentWithCompletionPhraseAndDirection() {
        val result = success(parser.parse(normalized(text = "付款成功 ¥12.30")))

        assertEquals(BigDecimal("12.30"), result.amount)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
        assertEquals(sampleTime, result.occurredAt)
        assertEquals(AlipayParser.ID, result.parserId)
        // 没有真机样本，所以只能是中档置信度，不能标成「已验证」。
        assertEquals(ParseConfidence.MEDIUM, result.confidence)
    }

    @Test
    fun recordsAnInboundPaymentAsIncomeNotExpense() {
        val result = success(parser.parse(normalized(text = "支付宝到账 ¥50.00")))
        assertEquals(BigDecimal("50.00"), result.amount)
        assertEquals(TransactionType.INCOME, result.transactionType)
    }

    @Test
    fun readsTheCounterpartyFromAnExplicitLabelOnly() {
        val result = success(parser.parse(normalized(text = "付款成功，付款给星巴克 ¥35.00")))
        assertEquals("星巴克", result.merchant)
    }

    @Test
    fun neverTakesTheTitleAsMerchant() {
        // 标题是栏目名，当商户写进历史学习会把之后的账全带偏。
        val result = success(parser.parse(normalized(title = "服务通知", text = "付款成功 ¥12.30")))
        assertNull(result.merchant)
    }

    @Test
    fun aReceivedTransferIsRecordedAsTransferNotAsExpense() {
        // 「收到转账」既不是支出也不是收入类消费：记成支出会凭空多一笔花销。
        val result = success(parser.parse(normalized(text = "收到转账 ¥100.00")))
        assertEquals(BigDecimal("100.00"), result.amount)
        assertEquals(TransactionType.TRANSFER, result.transactionType)
    }

    @Test
    fun aTransferToSomeoneElseFillsInBothFieldsAndStillNeedsOneConfirmation() {
        // 「转账给张三」没有可验证的完成态短语（也可能只是发起页），所以不直接入账；
        // 但金额与方向都读出来了，用户确认时不必再填。
        val review = needsReview(parser.parse(normalized(text = "转账给张三 ¥88.00")))
        assertEquals(BigDecimal("88.00"), review.amount)
        assertEquals(TransactionType.TRANSFER, review.transactionType)
        assertEquals("张三", review.merchant)
    }

    @Test
    fun aMarketingPushIsNotEvenPendingItIsIgnored() {
        // 连交易动词都没有，落待确认只会给用户堆噪声。
        val result = parser.parse(normalized(text = "限时立减，精选好物等你来"))
        assertTrue("expected Ignore but was $result", result is ParseResult.Ignore)
    }

    @Test
    fun aDiscountOfferIsIgnoredInsteadOfBecomingPending() {
        // v3 改了这条的行为：优惠券 / 立减金额是广告，不是「等用户补金额的一笔账」。
        // 进待确认只会让用户去填一个根本不存在的交易（需求 C）。
        val result = parser.parse(normalized(text = "支付宝消费券立减 ¥10"))
        assertTrue("expected Ignore but was $result", result is ParseResult.Ignore)
    }

    @Test
    fun conflictingDirectionsGoToReviewInsteadOfDefaultingToExpense() {
        val review = needsReview(parser.parse(normalized(text = "付款成功 ¥12.30，退款 ¥2.00")))

        assertEquals("方向自相矛盾时不许猜", null, review.transactionType)
        assertTrue(review.reason.contains("收支"))
    }

    @Test
    fun ambiguousAmountsGoToReviewWithNoAmountChosen() {
        val review = needsReview(parser.parse(normalized(text = "消费 ¥12.30，消费 ¥5.00")))

        assertNull("两个金额分不出高下时，交给用户选，不返回其中一个", review.amount)
        assertTrue(review.reason.contains("多个金额"))
    }

    @Test
    fun aDirectionWithoutAnyAmountGoesToReviewWithNothingFilledIn() {
        val review = needsReview(parser.parse(normalized(text = "您的付款已完成")))

        assertNull(review.amount)
        assertEquals(TransactionType.EXPENSE, review.transactionType)
        assertTrue(review.reason.isNotBlank())
    }

    @Test
    fun titlesDoNotCreateASignalByThemselves() {
        // 「支付宝」三个字里就含「支付」——不剥掉的话每条通知都会被判成支出。
        val result = parser.parse(normalized(title = "支付宝", text = "今日推荐"))
        assertTrue("expected Ignore but was $result", result is ParseResult.Ignore)
    }

    // ── v2：真机样本验证的免密/自动扣款模板与非完成态拒绝 ──

    @Test
    fun theRealAutoPayTemplateBecomesAConfirmedExpenseWithMerchant() {
        // 真机样本（samples/2026-09-28-alipay-350-mypay.txt）：完成词「…的免密/自动扣款支付」
        // 在金额后面，v1 只看金额前文 → 误进待确认。模板命中 → 直接入账并带出商户。
        val result = success(
            parser.parse(
                normalized(text = "你在湖南云数信息科技有限公司有一笔3.50元的免密/自动扣款支付，点此查看详情。"),
            ),
        )
        assertEquals(BigDecimal("3.50"), result.amount)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
        assertEquals("湖南云数信息科技有限公司", result.merchant)
        assertEquals(ParseConfidence.HIGH, result.confidence)
    }

    @Test
    fun aSuccessfulDeductionIsConfirmed() {
        val result = success(parser.parse(normalized(text = "扣款成功50元")))
        assertEquals(BigDecimal("50.00"), result.amount)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
    }

    @Test
    fun futureDeductionsAreNeverConfirmed() {
        listOf(
            "将于自动扣款50元",
            "将在自动扣款50元",
            "预计自动扣款50元",
            "即将自动扣款50元",
            "待自动扣款50元",
        ).forEach { text ->
            val result = parser.parse(normalized(text = text))
            assertTrue("「$text」不得入账，but was $result", result is ParseResult.Ignore)
        }
    }

    @Test
    fun failedDeductionsAreNeverConfirmed() {
        listOf("自动扣款失败50元", "余额不足扣款失败50元").forEach { text ->
            val result = parser.parse(normalized(text = text))
            assertTrue("「$text」不得入账，but was $result", result is ParseResult.Ignore)
        }
    }

    @Test
    fun aSigningNoticeIsNeverConfirmed() {
        val result = parser.parse(normalized(text = "签约自动扣款，单笔限额500元"))
        assertTrue("expected Ignore but was $result", result is ParseResult.Ignore)
    }

    @Test
    fun anAmountWithoutAnyTransactionEvidenceIsNotPending() {
        // **v4 修正的错误测试**：这条文本既没有交易句式、没有完成态证据、
        // 也没有交易动词——它不是「一笔等用户补金额的交易」，只是出现了个数字。
        // 旧的「无交易动词但有唯一金额 → 待确认」兜底在这里会逼用户补一笔不存在的账。
        val result = parser.parse(normalized(text = "湖南云数信息科技有限公司 3.50元"))
        val ignored = ignored(result, "只有商户名加金额")

        assertEquals(AlipayTrace.UNSUPPORTED_TEXT, ignored.code)
    }

    @Test
    fun marketingWithAmountStillFallsToIgnore() {
        // 「不是所有含金额的支付宝通知都进待确认」：营销噪声表命中的照旧 Ignore。
        val result = parser.parse(normalized(text = "领取优惠券立减5元"))
        assertTrue("expected Ignore but was $result", result is ParseResult.Ignore)
    }

    // ── v3：真机截图样本与噪声边界 ──

    private fun ignored(result: ParseResult, because: String): ParseResult.Ignore {
        assertTrue("「$because」应当 Ignore，but was $result", result is ParseResult.Ignore)
        return result as ParseResult.Ignore
    }

    @Test
    fun theScreenshotPromoNotificationNeverBecomesPending() {
        // 真机截图样本 1（samples/2026-09-28-alipay-promo-and-reminder-noise.txt）：
        // 通知原文「点餐用上，还能省一笔」。
        //
        // 截图看不到 title，而解析器读的是 title + 正文，所以对 title 取四种可能值分别断言：
        // 判定不能依赖「标题碰巧没有方向词」——这正是它在 v1 下进了待确认的原因。
        listOf(null, "支付宝", "支付宝红包", "服务通知").forEach { title ->
            val result = parser.parse(normalized(title = title, text = "点餐用上，还能省一笔"))
            ignored(result, "标题=$title 的推广通知")
        }
    }

    @Test
    fun punctuationAndWhitespaceVariantsOfThePromoTextAreAlsoNoise() {
        listOf(
            "点餐用上,还能省一笔",
            "点餐用上，还能省一笔。",
            "点餐用上，还能省一笔！",
            "点餐用上，还能省一笔 最高立减￥20",
        ).forEach { text -> ignored(parser.parse(normalized(text = text)), text) }
    }

    @Test
    fun theScreenshotSpendingReminderNeverBecomesPending() {
        // 真机截图样本 2：通知原文「昨日银行卡有支出，点此去查明细」。
        // 它有方向词（支出）、有时间范围词（昨日），就是没有金额——
        // 旧逻辑把「没有读到金额」当成「有一笔账等用户补金额」，于是它进了待确认。
        listOf(
            "昨日银行卡有支出，点此去查明细",
            "昨日银行卡有支出,点此去查明细",
            "本周消费明细已生成，点击查看",
        ).forEach { text -> ignored(parser.parse(normalized(text = text)), text) }
    }

    @Test
    fun aDatedAggregateIsIgnoredEvenWhenItCarriesAnAmount() {
        // 「日 / 周 / 月累计支出」不是一笔新交易，即使带着金额也不能入账。
        listOf(
            "你本月累计支出 ¥1,234.56",
            "本周合计消费 88.00 元",
            "上月总额 520.00 元",
            "本月消费汇总 1,000.00 元",
        ).forEach { text -> ignored(parser.parse(normalized(text = text)), text) }
    }

    @Test
    fun aHistoricalDatedSingleTransactionIsStillKeptForReview() {
        // 保护面：提及历史日期、但明确描述**一笔**具体交易的通知不能被当成汇总丢掉。
        // 金额与交易动词绑在一起，就不按「提醒」处理。
        val review = needsReview(parser.parse(normalized(text = "你昨日有一笔24.90元的支付，点击查看账单")))
        assertEquals(BigDecimal("24.90"), review.amount)
        assertEquals(TransactionType.EXPENSE, review.transactionType)
    }

    @Test
    fun aRealReceiptWithAPromoTailKeepsItsTransactionPart() {
        // 「真实交易＋广告尾文」：出现优惠词不能整条丢掉。
        // 交易金额与优惠金额能按语义区分时，取实际交易金额。
        val result = success(parser.parse(normalized(text = "付款成功 ¥24.90，已优惠 ¥5.00，还能省一笔")))
        assertEquals(BigDecimal("24.90"), result.amount)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
    }

    @Test
    fun twoAmountsWeCannotTellApartStillGoToReviewInsteadOfBeingDroppedAsAnAd() {
        // 两个金额分不出高下时：既不猜第一个，也不因为出现优惠词就整条丢掉。
        val review = needsReview(parser.parse(normalized(text = "支付成功 ¥24.90，消费 ¥5.00，还能省一笔")))
        assertNull("分不出就是分不出", review.amount)
        assertTrue(review.reason.contains("多个金额"))
    }

    @Test
    fun aTruncatedRealPaymentWithoutAnAmountStillGoesToReview() {
        // 反过来也要成立：有完成态证据、只是金额读不出来 → 仍然进待确认，不能一律当广告。
        val review = needsReview(parser.parse(normalized(text = "您的付款已完成，请稍后在账单中查看")))
        assertNull(review.amount)
        assertEquals(TransactionType.EXPENSE, review.transactionType)
    }

    @Test
    fun aNotificationWithoutAmountOrCompletionEvidenceIsNotATransaction() {
        // 保护面的另一半：没有金额、也没有完成态证据，就不再生成待确认。
        // 这条是样本 2 的通用形式，与「支付宝」这三个字无关。
        listOf(
            "你的账户安全提醒，请及时查看",
            "服务升级通知，点此了解详情",
        ).forEach { text -> ignored(parser.parse(normalized(text = text)), text) }
    }

    @Test
    fun theParentAlipayTitleNeverBecomesATransactionSignal() {
        // 标题里的「支付」被剥掉之后，一条普通推送不能因为标题就变成支出。
        ignored(parser.parse(normalized(title = "支付宝", text = "点餐用上，还能省一笔")), "标题含支付宝的推广")
    }

    // ── v4：已验证交易句式白名单（截图转录样本 12.70 元） ──

    @Test
    fun realExpenseClaimWithPromotionAmountsRecordsOnlyTheTransaction() {
        // 截图转录样本（samples/2026-09-29-alipay-expense-claim-1270.txt）：
        // 三个金额（12.70 / 2.7 / 5），只有句式内部的 12.70 是交易金额。
        listOf("支付宝", "服务通知", null, "银行卡").forEach { title ->
            listOf(
                at(text = "你有一笔12.70元的支出，领最高2.7元满5元提现", title = title),
                at(bigText = "你有一笔12.70元的支出，领最高2.7元满5元提现", title = title),
                at(textLines = listOf("你有一笔12.70元的支出，领最高2.7元满5元提现"), title = title),
            ).forEach { n ->
                val result = success(parser.parse(n))
                assertEquals(BigDecimal("12.70"), result.amount)
                assertEquals(TransactionType.EXPENSE, result.transactionType)
                assertEquals(ParseConfidence.HIGH, result.confidence)
                assertEquals(sampleTime, result.occurredAt)
            }
        }
    }

    @Test
    fun thePromotionTailIsNeverTheMerchantAndNeverAmbiguous() {
        val result = success(
            parser.parse(normalized(text = "你有一笔12.70元的支出，领最高2.7元满5元提现")),
        )

        assertNull("推广尾文不是商户", result.merchant)
        assertEquals(BigDecimal("12.70"), result.amount)
        assertTrue("不应再报「多个金额」：${result.reason}", !result.reason.contains("多个金额"))
    }

    @Test
    fun theSameSentenceInTwoFieldsIsOneBillNotTwo() {
        // 同一句在 title 与 text 都出现 → 只算一笔，不能因此产生「多条交易」歧义。
        val result = success(
            parser.parse(
                at(
                    title = "你有一笔12.70元的支出",
                    text = "你有一笔12.70元的支出，领最高2.7元满5元提现",
                ),
            ),
        )

        assertEquals(BigDecimal("12.70"), result.amount)
    }

    @Test
    fun twoDifferentTransactionSentencesAreNotPickedArbitrarily() {
        // 两条句式、两个金额 → 保留歧义（有独立身份的子通知交给聚合层逐条处理）。
        val review = needsReview(
            parser.parse(normalized(text = "你有一笔12.70元的支出；你有一笔8.00元的支出")),
        )

        assertNull(review.amount)
        assertEquals(AlipayTrace.AMBIGUOUS_TRANSACTION, review.code)
        assertTrue(review.reason.contains("交易句式"))
    }

    @Test
    fun conditionalExampleFutureAndFailedSentencesAreNeverBooked() {
        listOf(
            "如果你有一笔5.00元的支出",
            "举例：你有一笔5.00元的支出",
            "你有一笔50.00元的支出，扣款失败",
            "你有一笔50.00元的支出，将于下月自动扣款",
        ).forEach { text ->
            val result = parser.parse(normalized(text = text))
            val ignored = ignored(result, text)
            assertEquals("「$text」应记为非完成语境", AlipayTrace.NON_COMPLETED_CONTEXT, ignored.code)
        }
    }

    @Test
    fun aPriceQuoteIsUnsupportedTextAndNotClaimedToBeAnAd() {
        // 59 元报价：不是一笔交易，但也没有证据说它是**已确认的广告**。
        // 未支持文本与已确认广告必须用不同原因码，不能把所有未知都叫广告。
        val ignored = ignored(
            parser.parse(normalized(text = "59元/年起，保意外、医疗、重疾，全方位守护")),
            "59 元报价",
        )

        assertEquals(AlipayTrace.UNSUPPORTED_TEXT, ignored.code)
        assertTrue(!ignored.reason.contains("推广") && !ignored.reason.contains("广告"))
    }

    @Test
    fun aSentenceStitchedTogetherFromTwoFieldsIsNotACompletedTransaction() {
        // 「你有一笔」在 title、金额在 text：拼接结果像句式，但没有一个字段里有这句。
        val result = parser.parse(at(title = "你有一笔", text = "12.70元的支出"))

        assertTrue("跨字段拼句不得入账，but was $result", result !is ParseResult.Success)
    }

    @Test
    fun theTemplateWhitelistAndTheSupportedFormsAreLocked() {
        // 支持能力的回归基线：新增句式要先加样本，这条测试会提醒同步说明。
        assertEquals(5, AlipayParser.VERSION)
        assertEquals(
            listOf(AlipayRules.TEMPLATE_AUTO_PAY, AlipayRules.TEMPLATE_EXPENSE_CLAIM),
            AlipayRules.templateIds,
        )
        // 既有能力（不依赖新句式）必须继续可用。
        assertEquals(
            ParseConfidence.MEDIUM,
            success(parser.parse(normalized(text = "付款成功 ¥12.30"))).confidence,
        )
        assertEquals(
            BigDecimal("50.00"),
            success(parser.parse(normalized(text = "支付宝到账 ¥50.00"))).amount,
        )
        assertEquals(
            BigDecimal("50.00"),
            success(parser.parse(normalized(text = "扣款成功50元"))).amount,
        )
        assertEquals(
            BigDecimal("100.00"),
            success(parser.parse(normalized(text = "收到转账 ¥100.00"))).amount,
        )
    }

    @Test
    fun anAdWithAnAmountIsIgnoredRatherThanPending() {
        // 报价 / 权益类消息带金额也不进待确认——这是「无交易证据」分支的正面样本。
        listOf(
            "59元/年起，保意外、医疗、重疾，全方位守护",
            "会员99元/年，送全年包邮",
        ).forEach { text ->
            val result = parser.parse(normalized(text = text))
            assertTrue("「$text」不得进待确认，but was $result", result !is ParseResult.NeedsReview)
        }
    }

    // ── 本轮回归：火车票类支出 + 红包权益 ──

    @Test
    fun trainTicketClaimsAreBookedWithTheAmountInsideTheSentence() {
        // 截图转录样本 1/2：句式内部只有一个金额，尾部只有「点此查看详情」。
        listOf("43.00", "50.95").forEach { amount ->
            listOf(
                at(text = "你有一笔${amount}元的支出，点此查看详情。"),
                at(bigText = "你有一笔${amount}元的支出，点此查看详情。"),
                at(textLines = listOf("你有一笔${amount}元的支出，点此查看详情。")),
            ).forEach { n ->
                val result = success(parser.parse(n))
                assertEquals(BigDecimal(amount), result.amount)
                assertEquals(TransactionType.EXPENSE, result.transactionType)
                assertNull("通知里没有商户就留空，不猜", result.merchant)
            }
        }
    }

    @Test
    fun theSameClaimWithoutAMerchantIsStillABillNotAPendingItem() {
        // 「分类没确认」与「交易是否成立」是两件事：金额与方向都明确的交易直接入账，
        // 商户为空只是少一个字段，不是「等用户补金额」。
        val result = success(parser.parse(normalized(text = "你有一笔43.00元的支出，点此查看详情。")))
        assertEquals(ParseConfidence.HIGH, result.confidence)
        assertTrue("必须有商户才敢入账就不是自动记账了", result.merchant == null)
    }

    @Test
    fun anExpiringRedPacketBenefitIsIgnoredNotBooked() {
        // 「红包」不是收到钱的证据，方向也不该被它判成收入；
        // 待领取 / 即将失效的红包是权益提醒，既不入账也不进待确认。
        listOf(
            "你有淘宝闪购5元红包今晚失效",
            "你有5元红包即将过期，记得使用",
            "恭喜获得5.00元红包，快去使用",
            "5元优惠券今晚失效",
        ).forEach { text ->
            val result = parser.parse(normalized(text = text))
            val ignored = ignored(result, text)
            assertEquals("「$text」应记为权益提醒", AlipayTrace.BENEFIT_FILTERED, ignored.code)
        }
    }

    @Test
    fun aBenefitWordAttachedToAnArrivalVerbIsStillABenefitNotCash() {
        // **v5 修改的错误契约**：本测试原先叫
        // `aReceivedRedPacketStillNeedsConfirmationInsteadOfBeingDropped`，断言
        // `你收到一笔5.00元红包，已收到` 不能被权益规则吃掉。旧契约把「已收到」当成
        // 「钱已经进账」的证据，但那条通知的宾语**就是红包本体**——它不是现金收款，
        // 而是权益提醒。新契约改为 Ignore：
        //
        // 1. 它没有现金证据（余额 / 账户 / 现金）；
        // 2. 「已收到 / 已到账」旁边紧挨着权益词「红包」。
        //
        // 真实现金收款仍然照旧（见 `realCashArrivalStillBooksEvenThoughItSharesThoseVerbs`）。
        listOf(
            "你收到一笔5.00元红包，已收到",
            "你已领取5元红包",
        ).forEach { text ->
            val ignored = ignored(parser.parse(normalized(text = text)), text)
            assertEquals("「$text」是权益到账，不是现金收款", AlipayTrace.BENEFIT_FILTERED, ignored.code)
        }
    }

    @Test
    fun theSamplesFromTheHandoverSnapshotAreStillHandledTheSameWay() {
        // 交接快照里点名要保住的三条：保险报价、历史支出提醒、点餐推广。
        listOf(
            "59元/年起，保意外、医疗、重疾，全方位守护",
            "昨日银行卡有支出，点此去查明细",
            "点餐用上，还能省一笔",
        ).forEach { text -> ignored(parser.parse(normalized(text = text)), text) }
    }

    // ── v5：合成边界用例——「到账 / 已领取」的对象是权益而不是钱 ──

    @Test
    fun aCouponThatHasArrivedIsNotCashIncome() {
        // 合成边界用例（不是真实通知样本）：「已到账」在这里的宾语是**优惠券**，
        // 不是资金。旧规则只看完成态词，于是这条被判成 INCOME 5.00 并直接入账。
        listOf(
            "已到账5元优惠券，今晚失效",
            "已到账5元优惠券，即将失效",
            "5元代金券已到账，记得使用",
            "代金券领取成功，5元",
        ).forEach { text ->
            val result = parser.parse(normalized(text = text))
            val ignored = ignored(result, text)
            assertEquals("「$text」应记为权益提醒", AlipayTrace.BENEFIT_FILTERED, ignored.code)
        }
    }

    @Test
    fun aClaimedRedPacketIsStillABenefitReminder() {
        // 合成边界用例：「已领取」的对象是红包（权益），不是现金入账。
        // 旧规则把 COMPLETED 里的「已领取」当成完成态证据，于是这条进了待确认。
        listOf(
            "你已领取5元红包，今晚失效",
            "你已领取5元红包，即将过期",
            "恭喜你领取成功5元消费券，请尽快使用",
        ).forEach { text ->
            val result = parser.parse(normalized(text = text))
            val ignored = ignored(result, text)
            assertEquals("「$text」应记为权益提醒", AlipayTrace.BENEFIT_FILTERED, ignored.code)
        }
    }

    @Test
    fun realCashArrivalStillBooksEvenThoughItSharesThoseVerbs() {
        // 保护面：真实现金到账的宾语是资金（金额 / 余额 / 账户 / 银行卡），不是券与红包本体。
        // 权益规则不得因为「到账」「领取」这两个词而把真钱一起挡掉：
        // 一旦出现资金证据（CASH_WORDS），权益判定整条让路。
        listOf(
            "支付宝到账 ¥50.00",
            "你的账户到账 50.00元",
            "红包到账，余额增加50.00元",
            "已收到转账 ¥50.00，入账到银行卡",
        ).forEach { text ->
            val result = success(parser.parse(normalized(text = text)))
            assertEquals("「$text」是现金到账，不是权益提醒", BigDecimal("50.00"), result.amount)
            assertTrue(
                "「$text」必须有收支方向，but was ${result.transactionType}",
                result.transactionType != null,
            )
        }
    }

    @Test
    fun aPaymentWithAPromoBenefitTailKeepsOnlyTheTransactionAmount() {
        // 保护面：真实交易句段与权益提醒句段共存时，金额仍取交易句段里的那一个。
        val result = success(parser.parse(normalized(text = "你有一笔12.70元的支出，领最高2.7元满5元提现")))

        assertEquals(BigDecimal("12.70"), result.amount)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
    }

    @Test
    fun theRedPacketIsFilteredByTheBenefitRuleNotByADirectionHack() {
        // 根因记录：这条通知的**方向确实被判成收入**（「红包」在收入动词表里），
        // 金额也确实唯一（5.00），因此它一路走到待确认。
        //
        // 修的不是这两件事——「红包到账 = 收入」本身没有错，把「红包」从收入动词里删掉
        // 会把真实的现金红包收款一起弄坏。修的是**权益提醒的准入条件**：
        // 权益词 + 没有完成态 = 提醒，不是交易。
        val text = "你有淘宝闪购5元红包今晚失效"

        assertEquals(PaymentVerbs.Signal.INCOME, PaymentVerbs.detect(text))
        assertEquals(BigDecimal("5.00"), MoneyParser.uniqueAmount(text))
        assertFalse(AlipayNoise.hasCompletedTransaction(text))
        assertEquals(AlipayNoise.Kind.UNCLAIMED_BENEFIT, AlipayNoise.classify(text, hasBoundAmount = false))
    }
}
