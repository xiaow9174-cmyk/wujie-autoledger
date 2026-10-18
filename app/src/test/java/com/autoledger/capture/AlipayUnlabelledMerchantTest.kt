package com.autoledger.capture

import org.junit.Assert.*
import org.junit.Test

/** 脱敏复现真实文本顺序和容器关系，名称为合成，不打包原日志。 */
class AlipayUnlabelledMerchantTest {
    private data class Node(override val text: String? = null, override val children: List<TextNode> = emptyList()) : TextNode
    private fun result(name: String = "测试批发超市", amount: String = "1.90") = Node(children = listOf(
        Node(children = listOf(Node("支付成功"), Node("回首页"), Node(children = listOf(Node("￥"), Node(amount))))),
        Node(name), Node("￥$amount"), Node(children = listOf(Node("付款方式"), Node("测试银行储蓄卡"))), Node("完成"),
    ))
    @Test fun successReadsUnlabelledTitleBesideRepeatedAmount() {
        val r = AlipayPaymentPageExtractor().extract(result()) as AlipayPaymentPageExtractor.Result.Recognized
        assertEquals("测试批发超市", r.page.merchant)
        assertTrue(r.page.merchantDiagnostic.orEmpty().contains("alipay_success_title"))
    }
    @Test fun confirmationKeepsUnlabelledMerchantAsFlowEvidenceOnly() {
        val tree = Node(children = listOf(Node("更改付款方式"), Node("测试餐饮商户"), Node("¥"), Node("15.87"),
            Node("¥16.00"), Node("立减优惠0.13元"), Node("极速付款")))
        val parser = AlipayPaymentPageExtractor()
        assertEquals("测试餐饮商户", parser.merchantOf(tree))
        assertTrue(parser.extract(tree) is AlipayPaymentPageExtractor.Result.Unrecognized)
    }
    @Test fun promotionsAreNotMerchantTitles() {
        val r = AlipayPaymentPageExtractor().extract(result("领取优惠券")) as AlipayPaymentPageExtractor.Result.Recognized
        assertNull(r.page.merchant)
    }
    @Test fun explicitConflictIsNotOverriddenByTitleFallback() {
        val tree = Node(children = listOf(result(), Node("商户：测试商户甲"), Node("收款方：测试商户乙")))
        val r = AlipayPaymentPageExtractor().extract(tree) as AlipayPaymentPageExtractor.Result.Recognized
        assertNull(r.page.merchant)
    }
}
