package com.autoledger.capture

import org.junit.Assert.*
import org.junit.Test

class MerchantFieldAdaptationTest {
    private data class Node(override val text: String? = null, override val children: List<TextNode> = emptyList()) : TextNode
    private fun page(vararg children: TextNode) = Node("支付成功", listOf(Node("¥12.00")) + children)
    private fun merchant(root: TextNode) = (AlipayPaymentPageExtractor().extract(root) as AlipayPaymentPageExtractor.Result.Recognized).page.merchant

    @Test fun receiverFullNameWithColonAndHelpNodeIsRead() {
        assertEquals("测试餐饮商户", merchant(page(Node(children = listOf(Node("收款方全称："), Node("帮助"), Node("测试餐饮商户"))))))
    }
    @Test fun valueNestedInsideTheSameFieldContainerIsRead() {
        val row = Node(children = listOf(Node("商户名称"), Node(children = listOf(Node("测试餐饮商户")))))
        assertEquals("测试餐饮商户", merchant(page(row)))
    }
    @Test fun separateEmptyContainersDoNotBecomeSiblings() {
        assertNull(merchant(page(Node(children = listOf(Node("商户"))), Node(children = listOf(Node("其他餐饮商户"))))))
    }
    @Test fun fieldBoundaryCannotBeCrossed() {
        assertNull(merchant(page(Node("商户"), Node("商品说明"), Node("测试商品"))))
    }
    @Test fun explicitLongCompanyNameSurvivesAndDisplayNameDoesNotConflict() {
        val company = "测试地区测试地区测试地区测试地区测试餐饮商户食品有限公司"
        assertEquals(company, merchant(page(Node("商户全称：$company"), Node("商户名称：测试餐饮商户"))))
    }
    @Test fun snapshotIsImmutableAndTruncationIsVisible() {
        var live = "商户：测试商户"
        val node = object : TextNode {
            override val text get() = live
            override val children = listOf(Node("孩子"))
        }
        val snapshot = PageSnapshot.capture(node)
        live = "已改变"
        assertEquals("商户：测试商户", snapshot.text)
        assertFalse(snapshot.truncated)
        assertTrue(PageSnapshot.capture(node, limit = 1).truncated)
    }
}
