package com.autoledger.capture

import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 支付宝页面提取器。
 *
 * **全部用合成文本树**：当前环境拿不到真实支付宝页面的节点样本（也刻意不编造 viewId）。
 * 这一组锁住的是**规则语义**——「什么情况下必须放弃」——而不是「某个控件长什么样」。
 * 真机验证前不得对外声称已支持。
 */
class AlipayPaymentPageExtractorTest {

    private class Node(
        override val text: String? = null,
        override val contentDescription: String? = null,
        override val children: List<TextNode> = emptyList(),
    ) : TextNode

    /** 结果页常见的「竖排文字」布局：第一行是根，其余是它的子节点（互为兄弟）。 */
    private fun page(vararg lines: String): TextNode = Node(
        text = lines.firstOrNull(),
        children = lines.drop(1).map { Node(text = it) },
    )

    private val extractor = AlipayPaymentPageExtractor()

    /** 取出证据，顺带断言「这一页认得出来」，让断言聚焦在字段而不是结果类型上。 */
    private fun recognised(vararg lines: String): PaymentPageEvidence {
        val result = extractor.extract(page(*lines))
        assertTrue("期望认得出来，实际=$result", result is AlipayPaymentPageExtractor.Result.Recognized)
        return (result as AlipayPaymentPageExtractor.Result.Recognized).page
    }

    private fun reasonOf(vararg lines: String): AlipayPaymentPageExtractor.Reason {
        val result = extractor.extract(page(*lines))
        assertTrue("期望认不出，实际=$result", result is AlipayPaymentPageExtractor.Result.Unrecognized)
        return (result as AlipayPaymentPageExtractor.Result.Unrecognized).reason
    }

    @Test
    fun readsAmountDirectionMerchantTimeAndOrderFromAPaymentSuccessPage() {
        val page = recognised(
            "付款成功", "¥36.80", "商户：麦当劳",
            "付款时间 2026-09-27 14:30:05", "交易单号：20260928123456",
        )

        assertEquals(BigDecimal("36.80"), page.amount)
        assertEquals(TransactionType.EXPENSE, page.transactionType)
        assertEquals("麦当劳", page.merchant)
        assertEquals(
            java.time.LocalDateTime.of(2026, 9, 27, 14, 30, 5)
                .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
            page.paymentTimeHint,
        )
        assertEquals("20260928123456", page.orderId)
        assertEquals(PageStatus.COMPLETED, page.status)
    }

    @Test
    fun readsABareSignedAmountOnABillDetailPage() {
        // 详情页常把金额写成 `-36.80`（没有 ¥）。它过了详情页闸门、且形态唯一，就该认。
        val page = recognised("账单详情", "-36.80", "商户：麦当劳", "交易时间 2026-09-27 14:30:05")

        assertEquals(BigDecimal("36.80"), page.amount)
        assertTrue("金额来自没有货币符号的带符号数字", page.amountFromSignedDecimal)
        assertEquals(TransactionType.EXPENSE, page.transactionType)
        assertEquals("麦当劳", page.merchant)
        assertEquals(
            java.time.LocalDateTime.of(2026, 9, 27, 14, 30, 5)
                .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
            page.paymentTimeHint,
        )
    }

    @Test
    fun aPositiveBareAmountMeansIncome() {
        val page = recognised("账单详情", "+100.00", "收款方：张三")

        assertEquals(BigDecimal("100.00"), page.amount)
        assertEquals(TransactionType.INCOME, page.transactionType)
        assertEquals("张三", page.merchant)
    }

    @Test
    fun originalPriceAndPaidPriceDoNotConfuseEachOther() {
        val page = recognised("付款成功", "实付金额 ¥36.80", "原价 ¥55.00", "商户：麦当劳")

        assertEquals("取实付而不是原价", BigDecimal("36.80"), page.amount)
        assertEquals("麦当劳", page.merchant)
    }

    @Test
    fun theWordIncomeInAProductNameDoesNotFlipTheDirection() {
        // 「收入」只是商品名里的一个词，不是一个字段。方向由带符号金额给出的支出定死。
        val page = recognised("账单详情", "-36.80", "商户：收入证明打印服务")

        assertEquals(TransactionType.EXPENSE, page.transactionType)
        assertEquals("收入证明打印服务", page.merchant)
    }

    @Test
    fun alipayAndItsPaymentMethodsAreNeverAMerchant() {
        // 「支付宝」「余额宝」「花呗」说明的是「通过什么付」，不是「付给了谁」。
        assertNull(recognised("付款成功", "¥36.80", "付款方式 余额宝", "支付宝").merchant)
        assertNull(recognised("付款成功", "¥36.80", "商户：花呗").merchant)
        assertNull(recognised("付款成功", "¥36.80", "查看账单详情", "完成").merchant)
    }

    @Test
    fun noMerchantCandidateStaysNullInsteadOfGuessing() {
        // 只认显式标签，或标签与值的结构关系；两者都不是就留空，不拿「唯一一个像名字的行」凑数。
        val page = recognised("付款成功", "¥36.80", "当前状态 交易成功")

        assertEquals(BigDecimal("36.80"), page.amount)
        assertNull(page.merchant)
    }

    @Test
    fun twoConflictingMerchantCandidatesAreGivenUp() {
        val page = recognised("付款成功", "¥36.80", "商户：麦当劳", "收款方：瑞幸咖啡")

        assertNull("两个互相矛盾的候选就不猜", page.merchant)
    }

    @Test
    fun aFailedOrUnpaidPageIsRecognisedButNotCompleted() {
        // 认得出「不是完成状态」，服务据此记一条诊断并不补不补记；提取器不为此编造完成状态。
        val failed = extractor.extract(page("账单详情", "支付失败", "¥36.80", "商户：麦当劳"))
        val pending = extractor.extract(page("待付款", "¥36.80"))

        assertEquals(PageStatus.FAILED, (failed as AlipayPaymentPageExtractor.Result.Recognized).page.status)
        assertEquals(PageStatus.PENDING, (pending as AlipayPaymentPageExtractor.Result.Recognized).page.status)
    }

    @Test
    fun orderNumbersAndBalancesAreNeverTheAmount() {
        // 无货币符号的小数最容易把单号、余额认成钱——这些必须排除。
        assertEquals(
            AlipayPaymentPageExtractor.Reason.AMOUNT_NOT_FOUND,
            reasonOf("账单详情", "订单号 20260928123456", "余额 -36.80"),
        )
    }

    @Test
    fun twoCurrencyAmountsWithNoWinnerMeansGiveUp() {
        assertEquals(
            AlipayPaymentPageExtractor.Reason.AMOUNT_AMBIGUOUS,
            reasonOf("账单详情", "¥36.80", "¥55.00"),
        )
    }

    @Test
    fun directionUnknownDoesNotGuess() {
        // 认得出是支付页，但没有任何方向证据 → 不补，也不猜一个方向。
        assertEquals(
            AlipayPaymentPageExtractor.Reason.DIRECTION_UNKNOWN,
            reasonOf("账单详情", "¥36.80", "商户：麦当劳"),
        )
    }

    @Test
    fun theDiscountOnTheReceiptIsNotThePaidAmount() {
        // 合成页面节点（不是真机样本）：付款成功页上主金额没有货币符号，
        // 优惠金额反而带 `¥`。旧逻辑先跑 MoneyParser.scan，凡「带货币符号且唯一」就直接采用，
        // 于是 5.00 被当成实付金额，方向也一起丢了。
        val page = recognised(
            "付款成功",
            "-43.00",
            "商户：铁路售票测试商户",
            "优惠 ¥5.00",
            "交易时间 2026-09-29 17:47:17",
        )

        assertEquals("实付金额是 43.00，优惠 5.00 不是交易金额", BigDecimal("43.00"), page.amount)
        assertEquals(TransactionType.EXPENSE, page.transactionType)
        assertEquals("铁路售票测试商户", page.merchant)
    }

    // ── 金额字段关系：六种组合都必须挑到「实际付款」 ──────────────

    /** 把每一行包成一个节点，用作**兄弟**节点：验证「标签与值同层」的树形。 */
    private fun siblings(vararg lines: String): TextNode = Node(
        text = lines.firstOrNull(),
        children = lines.drop(1).map { Node(text = it) },
    )

    @Test
    fun theAmountWinsOnMeaningNotOnHavingACurrencySign() {
        // 反过来的形态：主金额带符号，优惠金额是「优惠 + 无符号数字」的字段式写法。
        val page = recognised("付款成功", "-43.00", "优惠 5.00")

        assertEquals(BigDecimal("43.00"), page.amount)
        assertEquals(TransactionType.EXPENSE, page.transactionType)
    }

    @Test
    fun aCurrencySignOnTheDiscountIsStillJustADiscount() {
        // 两个方向都试一遍：优惠带 `¥`（上一条）、优惠不带 `¥`（这一条），结论必须一样。
        val page = recognised("付款成功", "-43.00", "优惠 ¥5.00")

        assertEquals(BigDecimal("43.00"), page.amount)
        assertEquals(TransactionType.EXPENSE, page.transactionType)
    }

    @Test
    fun whenEveryAmountCarriesACurrencySignTheDiscountStillLoses() {
        // 主金额、优惠、余额**都带货币符号**：这是旧逻辑最容易挑错的一档。
        val page = recognised("付款成功", "¥43.00", "优惠 ¥5.00", "余额 ¥1,200.00")

        assertEquals(BigDecimal("43.00"), page.amount)
        assertEquals(TransactionType.EXPENSE, page.transactionType)
    }

    @Test
    fun aLabelInItsOwnNodeAndTheValueInTheNextSiblingArePaired() {
        // 标签与数值**分成不同节点**：`优惠` 独占一个节点，`¥5.00` 是它的下一个兄弟。
        val result = extractor.extract(
            siblings("付款成功", "-43.00", "优惠", "¥5.00", "商户：铁路售票测试商户"),
        )
        val page = (result as AlipayPaymentPageExtractor.Result.Recognized).page

        assertEquals("优惠节点的值不是交易金额", BigDecimal("43.00"), page.amount)
    }

    @Test
    fun aLabelInItsOwnNodeAboveTheValueIsPairedToo() {
        // 父子结构：`实付金额` 是父节点，值挂在它的子节点上。
        val tree = Node(
            text = "付款成功",
            children = listOf(
                Node(text = "-43.00"),
                Node(text = "实付金额", children = listOf(Node(text = "¥43.00"))),
                Node(text = "商户：铁路售票测试商户"),
            ),
        )
        val page = (extractor.extract(tree) as AlipayPaymentPageExtractor.Result.Recognized).page

        assertEquals(BigDecimal("43.00"), page.amount)
    }

    @Test
    fun duplicatedTextAndContentDescriptionCountAsOneAmount() {
        // 同一个数在 `text` 与 `contentDescription` 各说一遍是常态，不能因此变成「两个金额」。
        val tree = Node(
            text = "付款成功",
            children = listOf(
                Node(text = "-43.00", contentDescription = "-43.00"),
                Node(text = "优惠 ¥5.00"),
            ),
        )
        val page = (extractor.extract(tree) as AlipayPaymentPageExtractor.Result.Recognized).page

        assertEquals(BigDecimal("43.00"), page.amount)
    }

    @Test
    fun severalAmountsWithNoIdentifiableRelationAreGivenUp() {
        // 三个金额都没有字段标签、也都说不清是什么：不许取第一个，也不许按「谁带符号」挑。
        val result = extractor.extract(siblings("付款成功", "¥43.00", "¥5.00", "¥12.70"))

        assertTrue(
            "三个无法确定关系的候选金额必须放弃，实际=$result",
            result is AlipayPaymentPageExtractor.Result.Unrecognized,
        )
        assertEquals(
            AlipayPaymentPageExtractor.Reason.AMOUNT_AMBIGUOUS,
            (result as AlipayPaymentPageExtractor.Result.Unrecognized).reason,
        )
    }

    @Test
    fun aConflictBetweenNamedFieldsIsReportedAsAmbiguityNotAsAMissingAmount() {
        // 页面同时写了两个**都叫实付**的金额：这是页面自相矛盾，认不出是**金额冲突**，
        // 不是「没有金额」。两者的排查方向完全不同，原因码必须分开。
        val result = extractor.extract(siblings("付款成功", "实付金额 ¥43.00", "实际支付 ¥55.00"))

        assertTrue("两个互相矛盾的实付字段必须放弃，实际=$result", result is AlipayPaymentPageExtractor.Result.Unrecognized)
        assertEquals(
            AlipayPaymentPageExtractor.Reason.AMOUNT_AMBIGUOUS,
            (result as AlipayPaymentPageExtractor.Result.Unrecognized).reason,
        )
    }

    @Test
    fun aDiscountAndAnOriginalPriceWithoutAnyPaymentAmountAreNotGuessedEither() {
        // 页面只写了优惠与原价、没有写实付：正确的动作是「认不出」，而不是拿原价当实付。
        val result = extractor.extract(siblings("付款成功", "原价 ¥55.00", "优惠 ¥5.00"))

        assertTrue("只有原价与优惠时不得猜金额，实际=$result", result is AlipayPaymentPageExtractor.Result.Unrecognized)
    }

    @Test
    fun theAmountPayableIsAcceptedWhenItIsTheOnlyPaymentField() {
        // 保护面：`应付金额` 是**实际要付的钱**，页面上只有它时不能因为名字里有「应付」就放弃。
        val page = recognised("付款成功", "应付金额 ¥55.00", "商户：铁路售票测试商户")

        assertEquals(BigDecimal("55.00"), page.amount)
    }

    @Test
    fun theFakeFieldLabelsInsideTheDescriptionDoNotBeatTheSignedMainAmount() {
        // 商品描述里出现「优惠」这类词不是字段。真正的语义来自**紧邻**数值的标签，
        // 而不是句子中间的一个词。
        val page = recognised("付款成功", "-43.00", "商户：铁路售票测试商户", "本单享优惠，明细见账单")

        assertEquals(BigDecimal("43.00"), page.amount)
        assertEquals(TransactionType.EXPENSE, page.transactionType)
    }

    @Test
    fun anEmptyOrOrdinaryPageIsNotRecognised() {
        assertEquals(AlipayPaymentPageExtractor.Reason.NOT_A_PAYMENT_PAGE, reasonOf("消息", "晚上一起吃个饭"))
        assertTrue(extractor.extract(Node()) is AlipayPaymentPageExtractor.Result.Unrecognized)
    }

    // ── 真机形态（脱敏后）：支付宝点餐付款的「付款前 → 付款完成」三步 ──
    //
    // 逐行文案来自 2026-10-09 的真机节点转储，**商户已替换为「测试餐饮商户」**，
    // 银行卡尾号、订单号、真实商户名都没有进入测试仓库。节点结构按真机那样拆开：
    // 金额被拆成 `¥`（`text=¥`）与数字两个节点、`¥16.00` 与优惠文案同处一行。

    /** 付款确认页：真机上这一页有实付金额、原价、优惠，以及「极速付款」。 */
    private fun alipayConfirmPage(): TextNode = page(
        "更改付款方式",
        "测试餐饮商户",
        "¥",
        "15.87",
        "¥16.00",
        "碰友日立减优惠0.13元",
        "测试银行",
        "储蓄卡(0000)",
        "优先使用此方式，按支付顺序完成付款",
        "极速付款",
    )

    /** 付款前订单页（小程序 WebView）：`¥` 与整数金额分成两个节点，动作是「去支付」。 */
    private fun alipayOrderPage(): TextNode = page(
        "下单",
        "桌号：00",
        "测试餐饮商户",
        "测试商品（粉）",
        "¥",
        "16",
        "x1份",
        "去支付",
    )

    @Test
    fun aPaymentConfirmationPageIsRecognisedAsPrePaymentAndNeverBooked() {
        // 这一页上有完整金额，就是没有完成态——**它是付款前页面，绝不能记账**。
        val result = extractor.extract(alipayConfirmPage())

        assertTrue("付款前页面不能被当成完成页：$result", result is AlipayPaymentPageExtractor.Result.Unrecognized)
        assertEquals(
            AlipayPaymentPageExtractor.Reason.PRE_PAYMENT_PAGE,
            (result as AlipayPaymentPageExtractor.Result.Unrecognized).reason,
        )
        assertEquals(AlipayPaymentPageExtractor.PageKind.PRE_PAYMENT, extractor.pageKindOf(alipayConfirmPage()))
    }

    @Test
    fun anOrderPageWithAGoToPayButtonIsAlsoPrePayment() {
        val result = extractor.extract(alipayOrderPage())

        assertTrue("订单页不是完成页：$result", result is AlipayPaymentPageExtractor.Result.Unrecognized)
        assertEquals(
            AlipayPaymentPageExtractor.Reason.PRE_PAYMENT_PAGE,
            (result as AlipayPaymentPageExtractor.Result.Unrecognized).reason,
        )
        assertEquals(AlipayPaymentPageExtractor.PageKind.PRE_PAYMENT, extractor.pageKindOf(alipayOrderPage()))
    }

    @Test
    fun aPrePaymentPageWithSeveralAmountsStillYieldsAnUpperBoundForTheLiveFlow() {
        // 付款前页面同时有 15.87（实付）、16.00（原价）、0.13（优惠）时，完成页那条
        // 严格规则会判「分不出」——这一页本来就不该记账，所以这里只取一个**上界**
        // （原价 16.00），让「金额必须一致」这条匹配条件更严格。
        // 记录下来的金额由完成页决定（见 `theActualPayableAmountBeatsTheOriginalPriceAndTheDiscount`）。
        val bound = extractor.payableAmountOf(alipayConfirmPage())

        assertNotNull(bound)
        assertTrue(
            "上界必须覆盖页面上的实付金额：$bound",
            bound!!.compareTo(BigDecimal("15.87")) >= 0,
        )
    }

    @Test
    fun theOrderPageAmountIsReadEvenWhenTheCurrencySignIsItsOwnNode() {
        // 订单页只有 16（没有小数、`¥` 是独立节点）：仍要能读出「这一页有金额」，
        // 否则付款前页面建立不了实时流程，几秒后的完成页就无从对应。
        assertEquals(BigDecimal("16.00"), extractor.payableAmountOf(alipayOrderPage()))
    }

    @Test
    fun aCompletionPageStillWinsOverThePrePaymentRules() {
        // 完成页上即便同时出现「去支付」这类残留文案，完成态优先——它仍然是一页已完成的付款。
        val page = page("付款成功", "¥15.87", "商户：测试餐饮商户", "去支付")

        assertEquals(AlipayPaymentPageExtractor.PageKind.COMPLETED, extractor.pageKindOf(page))
        val result = extractor.extract(page)
        assertTrue(result is AlipayPaymentPageExtractor.Result.Recognized)
        assertEquals(BigDecimal("15.87"), (result as AlipayPaymentPageExtractor.Result.Recognized).page.amount)
    }

    @Test
    fun aCompletionReceiptKeepsThePaidAmountAndItsMerchant() {
        // 真机完成页的形态（脱敏）：实付、原价、优惠同页，商户与金额都要读对。
        val page = page(
            "付款成功",
            "实付金额 ¥15.87",
            "¥16.00",
            "碰友日立减优惠0.13元",
            "商户：测试餐饮商户",
        )

        val result = extractor.extract(page) as AlipayPaymentPageExtractor.Result.Recognized
        assertEquals("实付是 15.87，不是原价 16.00", BigDecimal("15.87"), result.page.amount)
        assertEquals("测试餐饮商户", result.page.merchant)
        assertEquals(TransactionType.EXPENSE, result.page.transactionType)
    }

    @Test
    fun twoUnlabelledAmountsOnOnePageAreStillGivenUp() {
        // 没有「实付」这类指名标签时，`15.87` 与 `16.00` 分不出哪一个是本笔金额——
        // 放弃，而不是取第一个或取最大的。
        val result = extractor.extract(page("付款成功", "¥15.87", "¥16.00", "碰友日立减优惠0.13元"))

        assertEquals(
            AlipayPaymentPageExtractor.Reason.AMOUNT_AMBIGUOUS,
            (result as AlipayPaymentPageExtractor.Result.Unrecognized).reason,
        )
    }

    @Test
    fun aLongOrderNumberOnAPrePaymentPageIsNeverMistakenForAnAmount() {
        // `订单号 2026…` 也满足「独立整数」的形态。它不是钱：收进来只会造出一条
        // 金额荒唐、永远匹配不上的实时流程。
        assertEquals(
            null,
            extractor.payableAmountOf(page("订单号 20260928123456", "极速付款")),
        )
    }

    @Test
    fun aCompletionPageWithoutAnyReadableAmountIsReportedAsSuchNotAsAnOrdinaryPage() {
        // 完成页读不出金额：补记录不了，但**它不是普通页面**——原因码要能区分，
        // 否则真机上又一次分不清「该补提取器」还是「该补流程」。
        val result = extractor.extract(page("付款成功", "商户：测试餐饮商户"))

        assertEquals(
            AlipayPaymentPageExtractor.Reason.PRE_PAYMENT_OR_AMOUNT_MISSING,
            (result as AlipayPaymentPageExtractor.Result.Unrecognized).reason,
        )
    }

    @Test
    fun anOrdinaryPageThatHappensToSayGoToPayIsNotAPrePaymentPage() {
        // 「去支付」是按钮文案，浏览页上到处都是。没有金额佐证就只是一页普通内容。
        assertEquals(
            AlipayPaymentPageExtractor.Reason.NOT_A_PAYMENT_PAGE,
            reasonOf("活动会场", "下单立减，去支付更划算"),
        )
        assertEquals(
            AlipayPaymentPageExtractor.PageKind.OTHER,
            extractor.pageKindOf(page("活动会场", "下单立减，去支付更划算")),
        )
    }
}
