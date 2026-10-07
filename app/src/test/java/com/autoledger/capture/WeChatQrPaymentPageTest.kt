package com.autoledger.capture

import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 微信**个人扫码付款交易详情页**的回归用例。
 *
 * 真机证据：`samples/2026-10-02-wechat-qr-payment-detail.txt`（截图转录，隐私字段已替换）。
 * 这一页的真实文案里同时有「转账时间」与「转账单号」两个**字段标签**，
 * 而旧实现只要整页出现「转账」就整页拒绝——这一页因此从来没被认出来过。
 *
 * 依然**全部是合成文本树**：真实节点树没有样本，所以这里锁的是**规则语义**
 * （什么必须认、什么必须不认），不是某个 viewId 长什么样。
 */
class WeChatQrPaymentPageTest {

    private class Node(
        override val text: String? = null,
        override val contentDescription: String? = null,
        override val children: List<TextNode> = emptyList(),
    ) : TextNode

    /** 布局 A：每一行是一个平级文本节点（行内容原样）。 */
    private fun flatPage(vararg lines: String): TextNode = Node(
        text = lines.firstOrNull(),
        children = lines.drop(1).map { Node(text = it) },
    )

    /**
     * 布局 B：字段「标签」与「值」分处两个节点（值挂在标签的兄弟节点上）。
     * 真实页面上这两种布局都可能出现，测试两种都覆盖。
     */
    private fun rowPage(fields: List<Pair<String, String>>, extra: List<String> = emptyList()): TextNode =
        Node(
            text = extra.firstOrNull(),
            children = extra.drop(1).map { Node(text = it) } +
                fields.map { (label, value) ->
                    Node(children = listOf(Node(text = label), Node(text = value)))
                },
        )

    private val extractor = WeChatPaymentResultExtractor()

    private fun localTime(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute, second)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** 真机页面的逐行文案（隐私字段已替换）。 */
    private val qrPageLines = listOf(
        "收款人甲13900000000",
        "留言",
        "主页",
        "交易详情",
        "-12.00",
        "扫二维码付款-给收款人甲",
        "当前状态 支付成功",
        "收款方备注 二维码收款",
        "支付方式 零钱",
        "转账时间 2026年10月02日 21:00:43",
        "转账单号 10000000000000000000000000000000",
        "交易服务",
        "对订单有疑惑",
        "发起群收款",
        "本服务由财付通提供",
    )

    // ── 本轮要修的核心缺陷 ──────────────────────────────────────

    @Test
    fun readsTheRealQrPaymentDetailPageInsteadOfRejectingItForSayingZhuanZhang() {
        val result = extractor.extract(flatPage(*qrPageLines.toTypedArray()))

        assertNotNull("页面上有「转账时间 / 转账单号」两个字段标签，不代表这是一页转账", result)
        result!!
        assertEquals(BigDecimal("12.00"), result.amount)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
        assertEquals(PageStatus.COMPLETED, result.status)
        assertTrue("金额来自无货币符号的 -12.00", result.amountFromSignedDecimal)
    }

    @Test
    fun takesThePayeeFromThePaymentDescription() {
        val result = extractor.extract(flatPage(*qrPageLines.toTypedArray()))

        assertEquals("收款人甲", result!!.merchant)
    }

    @Test
    fun neverMistakesThePayeeRemarkTheChannelOrAFieldLabelForTheMerchant() {
        // 即使页面上**没有**「…-给某人」这一行，也不许把备注值 / 渠道 / 标签当商户。
        val withoutDescription = qrPageLines.filterNot { it.startsWith("扫二维码付款") }
        val result = extractor.extract(flatPage(*withoutDescription.toTypedArray()))

        assertNotNull(result)
        assertNull("「二维码收款」是收款方备注的值，不是商户", result!!.merchant)
    }

    @Test
    fun readsTheLabelledTransactionTimeAndOrderNumber() {
        val result = extractor.extract(flatPage(*qrPageLines.toTypedArray()))

        assertEquals(
            localTime(2026, 10, 2, 21, 0, 43),
            result!!.paymentTimeHint,
        )
        assertEquals("10000000000000000000000000000000", result.orderId)
    }

    @Test
    fun aSmallAmountWithALeadingZeroSurvives() {
        val lines = qrPageLines.map { if (it == "-12.00") "-0.10" else it }
        val result = extractor.extract(flatPage(*lines.toTypedArray()))

        assertEquals(BigDecimal("0.10"), result!!.amount)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
        assertEquals("收款人甲", result.merchant)
    }

    @Test
    fun theSamePageLaidOutAsLabelAndValueNodesIsReadTheSameWay() {
        val result = extractor.extract(
            rowPage(
                fields = listOf(
                    "当前状态" to "支付成功",
                    "收款方备注" to "二维码收款",
                    "支付方式" to "零钱",
                    "转账时间" to "2026年10月02日 21:00:43",
                    "转账单号" to "10000000000000000000000000000000",
                ),
                extra = listOf("-12.00", "扫二维码付款-给收款人甲", "交易详情"),
            ),
        )

        assertEquals(BigDecimal("12.00"), result!!.amount)
        assertEquals("收款人甲", result.merchant)
        assertEquals(localTime(2026, 10, 2, 21, 0, 43), result.paymentTimeHint)
        assertEquals("10000000000000000000000000000000", result.orderId)
    }

    // ── 主金额与优惠 / 余额共存 ─────────────────────────────────

    @Test
    fun aDiscountOrBalanceNextToTheMainAmountNeverBecomesTheAmount() {
        val result = extractor.extract(
            flatPage(
                "交易详情", "-12.00", "扫二维码付款-给收款人甲", "当前状态 支付成功",
                "优惠 ¥2.00", "零钱余额 ¥1,234.56",
                "转账时间 2026年10月02日 21:00:43",
            ),
        )

        assertEquals(BigDecimal("12.00"), result!!.amount)
    }

    @Test
    fun aPhoneNumberOnThePageIsNeverTheAmount() {
        val result = extractor.extract(
            flatPage(
                "收款人甲13900000000", "交易详情", "-12.00", "当前状态 支付成功",
                "转账时间 2026年10月02日 21:00:43",
            ),
        )

        assertEquals(BigDecimal("12.00"), result!!.amount)
    }

    // ── 类型边界：不能因为放宽「转账」二字就全部变成购物支出 ──────

    @Test
    fun anOrdinaryTransferPageStillBelongsToTheTransferPath() {
        assertNull(extractor.extract(flatPage("转账给张三", "¥100.00", "已被接收")))
        assertNull(extractor.extract(flatPage("转账金额", "¥100.00", "已收款")))
        assertNull(extractor.extract(flatPage("微信转账", "¥100.00")))
    }

    @Test
    fun aRedPacketPageIsStillRejected() {
        assertNull(extractor.extract(flatPage("微信红包", "¥6.66", "已存入零钱")))
    }

    @Test
    fun aRefundPageIsNotTurnedIntoAnExpense() {
        // 「退款成功」在完成态词表里，旧实现会把它当成一笔已完成的**支出**页面。
        assertNull(extractor.extract(flatPage("退款成功", "¥12.00", "已退回零钱")))
        assertNull(extractor.extract(flatPage("微信支付", "退款到账", "¥12.00")))
    }

    @Test
    fun refundInstructionsOnASuccessfulPaymentDoNotChangeItsType() {
        val result = extractor.extract(
            flatPage(
                "交易详情", "-12.00", "扫码付款-给张三", "当前状态 支付成功",
                "转账时间 2026年10月02日 21:00:43", "可在支持的商户扫码退款", "申请退款",
            ),
        )

        assertEquals(BigDecimal("12.00"), result!!.amount)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
    }

    @Test
    fun aReceiptPageIsNotTurnedIntoAnExpense() {
        assertNull(extractor.extract(flatPage("收款成功", "¥12.00", "已存入零钱")))
    }

    @Test
    fun failedAndUnpaidPagesKeepTheirOwnStatus() {
        val failed = extractor.extract(flatPage("交易详情", "-12.00", "支付失败", "重新支付"))
        val pending = extractor.extract(flatPage("交易详情", "-12.00", "待支付", "继续支付"))

        assertEquals(PageStatus.FAILED, failed!!.status)
        assertEquals(PageStatus.PENDING, pending!!.status)
    }

    @Test
    fun anOrdinaryMerchantPaymentPageKeepsWorking() {
        val result = extractor.extract(
            flatPage("微信支付", "支付成功", "-12.00", "商户：遇见小面", "付款时间 2026-10-02 12:30:05"),
        )

        assertEquals(BigDecimal("12.00"), result!!.amount)
        assertEquals("遇见小面", result.merchant)
        assertEquals(TransactionType.EXPENSE, result.transactionType)
    }
}
