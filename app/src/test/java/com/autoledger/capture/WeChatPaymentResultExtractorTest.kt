package com.autoledger.capture

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 微信普通支付结果页提取器。
 *
 * **全部用合成文本树**：真实微信 UI 树当前环境拿不到（见
 * `docs/development/AUTO_BOOKKEEPING_REDESIGN.md` §16）。所以这一组测试锁住的是**规则语义**
 * ——「什么情况下必须放弃」——而不是「某个 viewId 长什么样」。
 * 真机验证前不得对外声称已支持。
 */
class WeChatPaymentResultExtractorTest {

    private class Node(
        override val text: String? = null,
        override val contentDescription: String? = null,
        override val children: List<TextNode> = emptyList(),
    ) : TextNode

    private fun page(vararg lines: String): TextNode = Node(
        text = lines.firstOrNull(),
        children = lines.drop(1).map { Node(text = it) },
    )

    private val extractor = WeChatPaymentResultExtractor()

    @Test
    fun readsAmountAndMerchantFromAPaymentResultPage() {
        // 这是本轮要解决的场景：通知只有金额没有商户，结果页上有商户。
        val result = extractor.extract(page("支付成功", "¥27.50", "遇见小面", "零钱", "完成"))

        assertTrue(result != null)
        assertEquals(BigDecimal("27.50"), result!!.amount)
        assertEquals("遇见小面", result.merchant)
    }

    @Test
    fun readsTextFromContentDescriptionToo() {
        // 微信不少内容挂在 contentDescription 上，只读 text 会「读得到金额、读不到商户」。
        val root = Node(
            text = "支付成功",
            children = listOf(
                Node(text = "¥14.80"),
                Node(contentDescription = "滴滴出行"),
            ),
        )

        assertEquals("滴滴出行", extractor.extract(root)!!.merchant)
    }

    @Test
    fun chatPagesAreRejectedBecauseTheyHaveNoCompletionPhrase() {
        assertNull(extractor.extract(page("王俊", "晚上一起吃饭", "¥27.50")))
    }

    @Test
    fun promoAndRedPacketPagesAreRejected() {
        // 营销页：没有完成态短语。
        assertNull(extractor.extract(page("限时活动", "领券立减 ¥10.00", "点击领取")))
        // 红包页：有金额但没有支付完成短语，且属于转账/红包通道。
        assertNull(extractor.extract(page("微信红包", "¥6.66", "已存入零钱")))
        // 转账页交给 WeChatTransferExtractor，这里不重复处理。
        assertNull(extractor.extract(page("转账", "¥100.00", "已被接收")))
    }

    @Test
    fun twoAmountsMeansWeCannotTellWhichIsOurs() {
        assertNull(extractor.extract(page("支付成功", "¥27.50", "¥3.00", "遇见小面")))
    }

    @Test
    fun aBrandAndItsBranchNameAreJoinedInsteadOfBeingGivenUpOn() {
        // 真实店名经常被拆成两个文本节点（`遇见小面` + `天河分店`）。两段都在页面上，
        // 只因是两行就整条放弃，等于让一个本来补得上的商户永远补不上。
        val result = extractor.extract(page("支付成功", "¥27.50", "遇见小面", "天河分店"))

        assertEquals(BigDecimal("27.50"), result!!.amount)
        assertEquals("遇见小面天河分店", result.merchant)
    }

    @Test
    fun twoUnrelatedNamesStillMeanWeCannotTell() {
        // 合并不是「有第二行就拼」：两段之间没有门店后缀这类结构证据时依然放弃。
        val result = extractor.extract(page("支付成功", "¥27.50", "遇见小面", "瑞幸咖啡"))

        assertEquals(BigDecimal("27.50"), result!!.amount)
        assertNull("两个互相独立的候选就不猜", result.merchant)
    }

    @Test
    fun aLabelledMerchantWinsOverOtherNameLikeLines() {
        // 标签是比「像不像名字」更强的证据：结果页上还有商品名、活动名时，标签指向的那一行才算。
        val result = extractor.extract(page("支付成功", "¥27.50", "商户：遇见小面", "招牌牛肉面", "限时活动"))

        assertEquals("遇见小面", result!!.merchant)
    }

    @Test
    fun aLabelOnItsOwnLineReadsTheValueFromTheNextLine() {
        val root = Node(
            text = "支付成功",
            children = listOf(
                Node(text = "¥27.50"),
                Node(text = "收款方"),
                Node(text = "遇见小面(天河城店)"),
            ),
        )

        assertEquals("遇见小面(天河城店)", extractor.extract(root)!!.merchant)
    }

    @Test
    fun conflictingLabelsAreTreatedAsAmbiguous() {
        // 两个显式标签指向不同的名字：这是矛盾，不是「挑一个」的机会。
        val result = extractor.extract(page("支付成功", "¥27.50", "商户：遇见小面", "收款方：瑞幸咖啡"))

        assertNull(result!!.merchant)
    }

    @Test
    fun storeNamesWithDigitsAndBracketsSurvive() {
        // 「不含数字」这条旧规则会把 7-11、肯德基(天河路店) 一起丢掉——那是真实店名。
        assertEquals("7-11便利店", extractor.extract(page("支付成功", "¥12.00", "7-11便利店"))!!.merchant)
        assertEquals("肯德基(天河路店)", extractor.extract(page("支付成功", "¥9.00", "肯德基(天河路店)"))!!.merchant)
        assertEquals("麦当劳-正佳广场店", extractor.extract(page("付款成功", "¥24.90", "麦当劳-正佳广场店"))!!.merchant)
    }

    @Test
    fun datesTimesAndOrderNumbersAreStillNotMerchantCandidates() {
        // 放松的是「带数字的店名」，不是「把页面上的数字当名字」。
        val result = extractor.extract(
            page("支付成功", "¥27.50", "2026-09-27 14:30", "订单号 2026092712345678"),
        )

        assertEquals(BigDecimal("27.50"), result!!.amount)
        assertNull(result.merchant)
    }

    @Test
    fun promoLinesAndButtonsAreNeverMerchants() {
        val result = extractor.extract(page("支付成功", "¥27.50", "优惠券", "查看账单详情", "更多好店"))

        assertNull(result!!.merchant)
    }

    @Test
    fun aLabelledPaymentTimeIsReadButAnUnlabelledClockIsNot() {
        // 页面上显式标注的交易时间可以用来判断「这是不是一个旧页面」；
        // 而没有标签的时间（状态栏、广告倒计时）绝不能当交易时间。
        val labelled = extractor.extract(page("支付成功", "¥27.50", "遇见小面", "付款时间 2026-09-27 14:30:05"))
        assertEquals(
            java.time.LocalDateTime.of(2026, 9, 27, 14, 30, 5)
                .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
            labelled!!.paymentTimeHint,
        )

        val unlabelled = extractor.extract(page("支付成功", "¥27.50", "遇见小面", "14:30"))
        assertNull(unlabelled!!.paymentTimeHint)
    }

    @Test
    fun interfaceLabelsAreNeverMistakenForAMerchant() {
        val result = extractor.extract(page("支付成功", "¥27.50", "查看账单详情", "零钱通", "完成"))

        assertEquals(BigDecimal("27.50"), result!!.amount)
        assertNull(result.merchant)
    }

    @Test
    fun datesAndNumbersAreNotMerchantCandidates() {
        // 「不含数字」这一条把日期、单号、时间一起挡在外面。
        val result = extractor.extract(page("支付成功", "¥27.50", "2026-09-27 14:30", "订单号"))

        assertEquals(BigDecimal("27.50"), result!!.amount)
        assertNull(result.merchant)
    }


    @Test
    fun aLabelWithoutASeparatorIsNotTakenVerbatimAsTheName() {
        // `商户 遇见小面` 这种写法没有冒号，值取不出来，但那也不该把整行（含标签）当商户名。
        val result = extractor.extract(page("支付成功", "¥27.50", "商户 遇见小面"))

        assertNull(result!!.merchant)
    }

    @Test
    fun emptyTreeIsNotAPaymentPage() {
        assertNull(extractor.extract(Node()))
    }

    @Test
    fun merchantIsOnlyFilledWhenThereIsNoStrongerSource() {
        // 这条是 Stage 4 关联层的规则，在这里先钉住提取器本身的输出语义：
        // 提取器只负责「读到什么」，不负责「要不要覆盖已有值」。
        val result = extractor.extract(page("付款成功", "¥9.00", "瑞幸咖啡"))
        assertEquals("瑞幸咖啡", result!!.merchant)
    }

    // ── 详情页的带符号金额、状态与单号 ──

    @Test
    fun anAmountWithoutCurrencySymbolIsReadOnAPaymentDetailPage() {
        // 详情页常常写 `-36.80`（没有 ¥）。它过了完成态闸门、且形态唯一，就该认。
        val result = extractor.extract(
            page("微信支付", "-36.80", "商户：麦当劳", "付款成功"),
        )

        assertEquals(BigDecimal("36.80"), result!!.amount)
        assertTrue(result.amountFromSignedDecimal)
        assertEquals("麦当劳", result.merchant)
    }

    @Test
    fun orderNumbersDatesAndBalancesAreNeverTheAmount() {
        // 无货币符号的数字最容易把单号、日期、余额认成钱——这些必须排除。
        assertNull(extractor.extract(page("支付成功", "订单号 20260928123456", "余额 -36.80")))
        assertNull(extractor.extract(page("支付成功", "2026-09-28", "支付成功")))
        // 两个不同数字 → 不猜，整页放弃
        assertNull(extractor.extract(page("支付成功", "-36.80", "-12.00")))
    }

    @Test
    fun duplicateDisplayOfTheSameAmountCountsAsOne() {
        // 同一个数字在 text 与 contentDescription 各出现一次是常见布局，不该因此判为歧义。
        val root = Node(
            text = "微信支付",
            children = listOf(
                Node(contentDescription = "-36.80"),
                Node(text = "-36.80"),
                Node(text = "付款成功"),
            ),
        )

        assertEquals(BigDecimal("36.80"), extractor.extract(root)!!.amount)
    }

    @Test
    fun aFailedOrUnpaidPageIsNotTreatedAsACompletedPayment() {
        val failed = extractor.extract(page("支付失败", "¥36.80", "重试"))
        val pending = extractor.extract(page("微信支付", "¥36.80", "待付款", "重新支付"))
        val done = extractor.extract(page("支付成功", "¥36.80"))

        assertEquals(PageStatus.FAILED, failed!!.status)
        assertEquals(PageStatus.PENDING, pending!!.status)
        assertEquals(PageStatus.COMPLETED, done!!.status)
    }

    @Test
    fun onlyAnExplicitlyLabelledOrderIdIsTaken() {
        val labelled = extractor.extract(page("支付成功", "¥36.80", "商户：麦当劳", "交易单号：20260928123456"))
        val unlabelled = extractor.extract(page("支付成功", "¥36.80", "商户：麦当劳", "20260928123456"))

        assertEquals("20260928123456", labelled!!.orderId)
        assertNull("没有标签就不假设它是单号", unlabelled!!.orderId)
    }

    @Test
    fun aLabelledPaymentTimeAndMerchantSurviveOnADetailPage() {
        val result = extractor.extract(
            page(
                "微信支付", "支付成功", "-36.80", "商户：麦当劳",
                "交易单号：20260928123456", "付款时间 2026-09-27 14:30:05",
            ),
        )

        assertNotNull(result!!.paymentTimeHint)
        assertEquals("麦当劳", result.merchant)
        assertEquals(BigDecimal("36.80"), result.amount)
    }
}
