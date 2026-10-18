package com.autoledger.capture

import java.math.BigDecimal
import org.junit.Assert.*
import org.junit.Test

class PaymentEvidenceResolverTest {
    private fun page(merchant: String? = null, status: PageStatus = PageStatus.COMPLETED) =
        PaymentPageEvidence(BigDecimal("12.00"), merchant, "", paymentTimeHint = 10_000L, status = status)

    @Test fun completionKeepsMerchantAndExplicitTime() {
        val resolved = PaymentEvidenceResolver.withFlowMerchant(page(), "测试餐饮商户")
        assertEquals("测试餐饮商户", resolved.merchant)
        assertEquals(10_000L, resolved.paymentTimeHint)
    }

    @Test fun pageMerchantWinsAndUncompletedPageNeverEnriches() {
        assertEquals("本页商户", PaymentEvidenceResolver.withFlowMerchant(page("本页商户"), "其他商户").merchant)
        assertNull(PaymentEvidenceResolver.withFlowMerchant(page(status = PageStatus.PENDING), "测试商户").merchant)
    }

    @Test fun historicalPageCannotClaimLiveMerchant() {
        val tracker = AlipayPaymentFlowTracker(now = { 100_000L })
        tracker.observePrePayment("alipay", BigDecimal("12"), "测试商户", com.autoledger.data.model.TransactionType.EXPENSE)
        assertEquals(AlipayPaymentFlowTracker.Resolution.None, tracker.observeCompletion(
            "alipay", BigDecimal("12"), null, com.autoledger.data.model.TransactionType.EXPENSE, pageTimeHint = 10_000L,
        ))
    }
}
