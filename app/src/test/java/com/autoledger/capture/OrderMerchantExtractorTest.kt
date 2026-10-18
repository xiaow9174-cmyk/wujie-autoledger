package com.autoledger.capture

import org.junit.Assert.*
import org.junit.Test

class OrderMerchantExtractorTest {
    private data class Node(override val text: String? = null, override val children: List<TextNode> = emptyList()) : TextNode
    private fun page(channel: String = "在线支付", state: String = "") = Node(children = listOf(
        Node("订单详情"), Node("桌号：1"), Node("感谢光临，服务员将会为您送餐"), Node("去评价"),
        Node("测试餐饮商户"), Node("测试菜品"), Node("¥18"), Node("订单信息"), Node("支付方式"),
        Node("$channel ¥18"), Node("下单时间"), Node("2026-10-15 11:50:06"), Node(state),
    ))
    @Test fun orderProvidesMerchantButNotACompletedPayment() {
        val hint = OrderMerchantExtractor.extract(page())!!
        assertEquals("测试餐饮商户", hint.merchant)
        assertEquals("18.00", hint.amount.toPlainString())
        assertNull(hint.paymentPackage)
        assertNull(WeChatPaymentResultExtractor().extract(page()))
    }
    @Test fun explicitPaymentChannelIsPreserved() {
        assertEquals("com.eg.android.AlipayGphone", OrderMerchantExtractor.extract(page("支付宝支付"))!!.paymentPackage)
    }
    @Test fun unpaidOrCancelledOrdersDoNotProvideHints() {
        listOf("待支付", "已取消", "支付失败", "退款成功").forEach { assertNull(OrderMerchantExtractor.extract(page(state = it))) }
    }
    @Test fun missingOrderTimeIsNotReplacedByNow() {
        val original = page()
        val tree = original.copy(children = original.children.filterNot { it.text == "下单时间" || it.text == "2026-10-15 11:50:06" })
        assertNull(OrderMerchantExtractor.extract(tree))
    }
    @Test fun aHomepageIsNotAnOrder() {
        assertNull(OrderMerchantExtractor.extract(Node("测试餐饮商户", listOf(Node("首页"), Node("¥18")))))
    }
}
