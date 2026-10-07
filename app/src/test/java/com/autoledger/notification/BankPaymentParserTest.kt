package com.autoledger.notification

import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.model.NotificationData
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 银行卡通知解析器。
 *
 * 这里锁的是**通用机制**：不出现任何一家银行的专名，规则全靠 `消费 / 入账` + `人民币 X 元`
 * 这类通行词形——换一家银行、加一家银行都不该需要改 [BankPaymentParser] 的判定逻辑。
 */
class BankPaymentParserTest {

    private val sampleTime = 1_790_064_000_000L

    private fun normalized(
        title: String? = "中国工商银行",
        text: String? = null,
        packageName: String = "com.icbc",
    ): NormalizedNotification = NotificationNormalizer.normalize(
        NotificationData(
            packageName = packageName,
            notificationKey = "0|$packageName|2|null|10000",
            notificationId = 2,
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

    private val parser = BankPaymentParser()

    private fun success(result: ParseResult): ParseResult.Success {
        assertTrue("expected Success but was $result", result is ParseResult.Success)
        return result as ParseResult.Success
    }

    private fun needsReview(result: ParseResult): ParseResult.NeedsReview {
        assertTrue("expected NeedsReview but was $result", result is ParseResult.NeedsReview)
        return result as ParseResult.NeedsReview
    }

    @Test
    fun handlesTheConfiguredBankPackagesAndNothingElse() {
        assertTrue(parser.handles("com.icbc"))
        assertTrue(parser.handles("com.chinamworld.main"))
        assertTrue(!parser.handles("com.eg.android.AlipayGphone"))
        assertTrue(!parser.handles("com.tencent.mm"))
        // 白名单是可编辑常量，不是写死的判定逻辑——加银行改这一处。
        assertEquals(BankPaymentParser.PREAMBLE, parser.packages)
    }

    @Test
    fun parsesTheTextbookDebitExampleFromTheBrief() {
        val result = success(parser.parse(normalized(text = "您尾号1234账户消费人民币35.60元")))

        assertEquals(BigDecimal("35.60"), result.amount)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
        assertEquals(sampleTime, result.occurredAt)
        assertEquals(BankPaymentParser.ID, result.parserId)
    }

    @Test
    fun parsesACreditAsIncomeAndNeverAsExpense() {
        val result = success(parser.parse(normalized(text = "您尾号1234账户入账人民币100.00元")))
        assertEquals(BigDecimal("100.00"), result.amount)
        assertEquals(TransactionType.INCOME, result.transactionType)
    }

    @Test
    fun acceptsTheYuanFormWithoutRenminbi() {
        // 不少银行只写「消费35.60元」。仍按支出记，方向词在，金额形态也在。
        val result = success(parser.parse(normalized(text = "您尾号1234账户消费35.60元")))
        assertEquals(BigDecimal("35.60"), result.amount)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
    }

    @Test
    fun ignoresPromotionalPushesThatAreNotAccountActivity() {
        // 没有账户标识、也没有人民币——银行 App 的活动推送不该进待确认堆噪声。
        val result = parser.parse(normalized(text = "消费立减 ¥10，立即领取"))
        assertTrue("expected Ignore but was $result", result is ParseResult.Ignore)
    }

    @Test
    fun ignoresAnAccountNoticeWithoutAnyTransactionVerb() {
        val result = parser.parse(normalized(text = "您尾号1234账户可用余额已更新"))
        assertTrue("expected Ignore but was $result", result is ParseResult.Ignore)
    }

    @Test
    fun keepsTheBalanceFromBecomingTheTransactionAmount() {
        // 余额紧贴在数字前面 → 排除；真正带「消费」的那个才是本笔金额。
        val result = success(
            parser.parse(normalized(text = "您尾号1234账户消费人民币35.60元，可用余额5000.00元")),
        )
        assertEquals(BigDecimal("35.60"), result.amount)
    }

    @Test
    fun conflictingDirectionsGoToReviewWithNoTypeChosen() {
        val review = needsReview(
            parser.parse(normalized(text = "您尾号1234账户消费人民币35.60元，另一笔入账人民币10.00元")),
        )
        assertNull("方向矛盾时绝不默认成支出", review.transactionType)
        assertTrue(review.reason.contains("收支"))
    }

    @Test
    fun aDirectionWithoutAnAmountGoesToReviewWithNothingGuessed() {
        val review = needsReview(parser.parse(normalized(text = "您尾号1234账户已发生一笔消费")))
        assertNull(review.amount)
        assertEquals(TransactionType.EXPENSE, review.transactionType)
        assertTrue(review.reason.contains("没有读到金额"))
    }

    @Test
    fun aCardTailNumberIsNeverReadAsTheAmount() {
        val review = needsReview(parser.parse(normalized(text = "尾号1234账户消费提醒")))
        assertNull(review.amount)
    }

    @Test
    fun neverReadsTheMerchantFromTheTitle() {
        // 标题是银行名，当商户写进历史学习会让之后所有来自该行的账都被这条假映射带偏。
        val result = success(parser.parse(normalized(text = "您尾号1234账户消费人民币35.60元")))
        assertNull(result.merchant)
    }
}
