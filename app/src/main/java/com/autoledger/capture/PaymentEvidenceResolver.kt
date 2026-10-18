package com.autoledger.capture

/** 仅消费已经唯一关联的实时流程；本页明确字段始终优先。 */
object PaymentEvidenceResolver {
    fun withFlowMerchant(page: PaymentPageEvidence, flowMerchant: String?): PaymentPageEvidence =
        if (page.status == PageStatus.COMPLETED && page.merchant == null && !flowMerchant.isNullOrBlank()) {
            page.copy(merchant = flowMerchant)
        } else page
}
