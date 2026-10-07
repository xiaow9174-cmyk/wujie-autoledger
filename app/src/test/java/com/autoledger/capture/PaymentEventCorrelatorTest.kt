package com.autoledger.capture

import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 通知账单 ↔ 无障碍事件的关联。
 *
 * 这一层每一次误匹配都会把**别的商户写到一笔账上**，而商户会参与分类、还会被学习成习惯，
 * 所以「宁可什么都不做」是刻意的：候选不唯一就不补。
 */
class PaymentEventCorrelatorTest {

    private val now = 1_700_000_000_000L

    private fun tx(
        id: Long,
        amount: String = "27.50",
        merchant: String? = null,
        source: String = "com.tencent.mm",
        occurredAt: Long = now,
    ) = TransactionEntity(
        id = id,
        amount = BigDecimal(amount),
        transactionType = TransactionType.EXPENSE,
        merchant = merchant,
        occurredAt = occurredAt,
        sourcePackage = source,
        sourceNotificationKey = "k-$id",
        sourceNotificationId = id.toInt(),
        rawNotificationText = "raw",
        category = null,
        userConfirmed = false,
        fingerprint = "fp-$id",
        createdAt = now,
    )

    private fun event(
        amount: String? = "27.50",
        merchant: String? = "遇见小面",
        source: String = "com.tencent.mm",
        occurredAt: Long = now,
    ) = CapturedFinancialEvent(
        sourcePackage = source,
        captureMethod = CaptureMethod.ACCESSIBILITY,
        eventType = "PAYMENT",
        amount = amount?.let(::BigDecimal),
        counterparty = merchant,
        occurredAt = occurredAt,
        rawText = "支付成功 ¥27.50 遇见小面",
    )

    @Test
    fun fillsTheMerchantOnTheMatchingBill() {
        val match = PaymentEventCorrelator.match(event(), listOf(tx(1)))

        assertEquals(1L, match!!.transactionId)
        assertEquals("遇见小面", match.merchant)
    }

    @Test
    fun amountComparisonIgnoresScale() {
        // 27.50 与 27.5 是同一笔钱。用 BigDecimal.equals 会判不相等，那是 SQL 字符串比较的坑。
        val match = PaymentEventCorrelator.match(event(amount = "27.5"), listOf(tx(1, amount = "27.50")))
        assertEquals(1L, match!!.transactionId)
    }

    @Test
    fun neverOverwritesAnExistingMerchant() {
        // 用户手填的、导入带来的商户都比从界面上读来的可靠，覆盖它等于用弱证据推翻强证据。
        assertNull(PaymentEventCorrelator.match(event(), listOf(tx(1, merchant = "我自己填的"))))
    }

    @Test
    fun aMerchantTheUserTouchedIsNotFilledInEither() {
        // 用户主动清空过商户（`merchantEditedByUser`）之后字段是空的，
        // 但它不是「还没人补过」——那是用户要它空着。
        assertNull(PaymentEventCorrelator.match(event(), listOf(tx(1).copy(merchantEditedByUser = true))))
    }

    @Test
    fun aBillOfADifferentDirectionIsNotTheSameTransaction() {
        // 支付结果页读到的是支出。补到一笔同额收入上就是把两笔账搅在一起。
        assertNull(
            "同额但方向不同",
            PaymentEventCorrelator.match(event(), listOf(tx(1).copy(transactionType = TransactionType.INCOME))),
        )
        val transfer = event().copy(transactionType = TransactionType.TRANSFER)
        assertNull(
            "事件方向与账单方向必须一致",
            PaymentEventCorrelator.match(transfer, listOf(tx(1))),
        )
    }

    @Test
    fun differentAmountOrSourceOrWindowDoesNotMatch() {
        assertNull("金额不同不是同一笔", PaymentEventCorrelator.match(event(), listOf(tx(1, amount = "14.80"))))
        assertNull("来源不同不是同一笔", PaymentEventCorrelator.match(event(), listOf(tx(1, source = "com.eg.android.AlipayGphone"))))
        assertNull(
            "超出窗口不是同一笔",
            PaymentEventCorrelator.match(event(), listOf(tx(1, occurredAt = now - 10 * 60_000L))),
        )
    }

    @Test
    fun twoAmbiguousCandidatesMeansDoNothing() {
        // 两笔同额交易都没有商户时，页面上的商户属于哪一笔无从判断。
        // 挑最近的一条会有一半概率写错，而错商户会一路影响到分类与学习。
        val candidates = listOf(tx(1, occurredAt = now - 1_000), tx(2, occurredAt = now + 1_000))
        assertNull(PaymentEventCorrelator.match(event(), candidates))
    }

    @Test
    fun onlyTheMerchantlessCandidateCounts() {
        // 一笔已填过商户、一笔没有 → 只有后者是候选，不构成歧义。
        val candidates = listOf(tx(1, merchant = "已有商户"), tx(2, occurredAt = now + 1_000))
        assertEquals(2L, PaymentEventCorrelator.match(event(), candidates)!!.transactionId)
    }

    @Test
    fun eventWithoutMerchantOrAmountMatchesNothing() {
        assertNull("页面没读到商户就没有可补的东西", PaymentEventCorrelator.match(event(merchant = null), listOf(tx(1))))
        assertNull("页面没读到金额就无法确认是哪一笔", PaymentEventCorrelator.match(event(amount = null), listOf(tx(1))))
    }

    @Test
    fun blankMerchantIsTreatedAsAbsent() {
        assertNull(PaymentEventCorrelator.match(event(merchant = "   "), listOf(tx(1))))
    }

    @Test
    fun aBillThatIsNotACategoryBearingExpenseStillGetsTheMerchant() {
        // 补商户不关心分类：这一层只补一个缺失字段，不动金额、类型与分类。
        val match = PaymentEventCorrelator.match(event(), listOf(tx(1).copy(category = Category.FOOD, userConfirmed = true)))
        assertEquals(1L, match!!.transactionId)
    }
}
