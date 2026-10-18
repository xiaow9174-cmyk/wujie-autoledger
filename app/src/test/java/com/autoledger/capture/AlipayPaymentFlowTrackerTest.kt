package com.autoledger.capture

import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 支付宝实时付款流程的短时证据。
 *
 * 这一层决定了一件后果很重的事：**什么时候允许拿「观察时间」当临时交易时间**。
 * 判错的两种代价是相反的——
 * 太松：打开昨天或上个月的历史订单详情页会被记成今天的支出；
 * 太紧：付款完成页没有交易时间时，一笔真实付款彻底漏记（2026-10-09 的真机日志）。
 *
 * 所以这里逐条钉住：付款前不记账、完成后唯一对应才认、过期不认、两条都匹配就不猜、
 * 同一页反复触发只对应一条流程。
 *
 * 时钟与 id 生成器都是注入的，全部用例不依赖真实时间。
 */
class AlipayPaymentFlowTrackerTest {

    private val alipay = "com.eg.android.AlipayGphone"
    private var clock = 1_000_000L

    /** 可控时钟 + 自增 id：流程 id 只需在进程内稳定，测试里让它可预测。 */
    private fun tracker(window: Long = AlipayPaymentFlowTracker.RETAIN_WINDOW_MILLIS): AlipayPaymentFlowTracker {
        var counter = 0
        return AlipayPaymentFlowTracker(
            now = { clock },
            newFlowId = { "flow-${++counter}" },
            retainWindowMillis = window,
        )
    }

    private fun amount(text: String) = BigDecimal(text)

    private fun observePrePayment(
        tracker: AlipayPaymentFlowTracker,
        amountText: String = "15.87",
        merchant: String? = "测试餐饮商户",
    ) = tracker.observePrePayment(
        sourcePackage = alipay,
        amount = amount(amountText),
        merchant = merchant,
        transactionType = TransactionType.EXPENSE,
    )

    // ── 付款前：只建立流程 ─────────────────────────────────────

    @Test
    fun aPrePaymentPageOnlyOpensAFlowAndNeverBooksAnything() {
        val tracker = tracker()

        val flow = observePrePayment(tracker)

        assertEquals(AlipayPaymentFlowTracker.FlowState.PRE_PAYMENT, flow.state)
        assertNull("付款前页面没有交易时间可用", flow.provisionalOccurredAt)
        assertEquals(amount("15.87"), flow.payableAmount)
        assertEquals(1, tracker.pendingCount())
    }

    @Test
    fun repeatedObservationsOfTheSamePrePaymentPageStayOneFlow() {
        val tracker = tracker()

        val first = observePrePayment(tracker)
        clock += 1_500
        val second = observePrePayment(tracker)
        clock += 1_500
        val third = observePrePayment(tracker)

        assertEquals("同一页读三次是一条流程，不是三条", first.stableFlowId, third.stableFlowId)
        assertEquals(1, tracker.pendingCount())
        assertEquals("第一次看到的时刻才是保留窗口的起点", first.firstObservedAt, third.firstObservedAt)
        assertEquals(second.stableFlowId, third.stableFlowId)
    }

    @Test
    fun aDifferentAmountOnTheSameMerchantStartsASeparateFlow() {
        // 连续两笔同商户不同金额：它们是两条流程，不能互相认领。
        val tracker = tracker()

        val first = observePrePayment(tracker, amountText = "15.87")
        val second = observePrePayment(tracker, amountText = "28.00")

        assertNotEquals(first.stableFlowId, second.stableFlowId)
        assertEquals(2, tracker.pendingCount())
    }

    // ── 完成页：唯一对应才认 ───────────────────────────────────

    @Test
    fun aCompletionPageWithinTheWindowMatchesTheOneLiveFlow() {
        val tracker = tracker()
        val flow = observePrePayment(tracker)
        clock += 8_000

        val resolution = tracker.observeCompletion(
            sourcePackage = alipay,
            amount = amount("15.87"),
            merchant = "测试餐饮商户",
            transactionType = TransactionType.EXPENSE,
        )

        val matched = resolution as AlipayPaymentFlowTracker.Resolution.Matched
        assertEquals(flow.stableFlowId, matched.flow.stableFlowId)
        assertEquals(
            "临时交易时间必须冻结在完成页首次被认领的时刻",
            clock,
            matched.flow.provisionalOccurredAt,
        )
        assertEquals(AlipayPaymentFlowTracker.FlowState.COMPLETED, matched.flow.state)
    }

    @Test
    fun theSameCompletionPageTriggeringManyEventsKeepsOneFlowAndOneTime() {
        // 真机日志里那一页在 3 秒内触发了 6 次读取。它们必须对应同一条流程、
        // 同一个临时交易时间、同一个身份——否则会攒出 6 条待确认。
        val tracker = tracker()
        observePrePayment(tracker)
        clock += 5_000

        val times = mutableSetOf<Long>()
        val ids = mutableSetOf<String>()
        repeat(6) {
            clock += 300
            val matched = tracker.observeCompletion(
                sourcePackage = alipay,
                amount = amount("15.87"),
                merchant = "测试餐饮商户",
                transactionType = TransactionType.EXPENSE,
            ) as AlipayPaymentFlowTracker.Resolution.Matched
            times += matched.flow.provisionalOccurredAt!!
            ids += matched.flow.stableFlowId
        }

        assertEquals("6 次事件只能得到一个流程 id", 1, ids.size)
        assertEquals("6 次事件只能得到同一个临时交易时间", 1, times.size)
    }

    @Test
    fun aCompletionPageOnAHistoricalPageMatchesNothing() {
        // 历史订单详情页：它打开时早就没有任何活着的流程。
        val tracker = tracker()

        val resolution = tracker.observeCompletion(
            sourcePackage = alipay,
            amount = amount("15.87"),
            merchant = "测试餐饮商户",
            transactionType = TransactionType.EXPENSE,
        )

        assertEquals(AlipayPaymentFlowTracker.Resolution.None, resolution)
    }

    @Test
    fun aFlowOlderThanTheWindowIsNeverClaimed() {
        val tracker = tracker(window = 2L * 60_000L)
        observePrePayment(tracker)

        // 差一毫秒还算活着，超过窗口就作废——边界按「第一次看到」算。
        clock += 2L * 60_000L
        assertTrue(
            "窗口边界内仍然可以对应",
            tracker.observeCompletion(alipay, amount("15.87"), "测试餐饮商户", TransactionType.EXPENSE)
                is AlipayPaymentFlowTracker.Resolution.Matched,
        )

        val fresh = tracker()
        observePrePayment(fresh)
        clock += 2L * 60_000L + 1
        assertEquals(
            "超过窗口后同一页再也认领不到那条流程（历史页就是这种情况）",
            AlipayPaymentFlowTracker.Resolution.None,
            fresh.observeCompletion(alipay, amount("15.87"), "测试餐饮商户", TransactionType.EXPENSE),
        )
    }

    @Test
    fun aCompletionPageWithADifferentAmountDoesNotMatch() {
        val tracker = tracker()
        observePrePayment(tracker, amountText = "15.87")
        clock += 3_000

        assertEquals(
            "金额不一致就不是同一笔",
            AlipayPaymentFlowTracker.Resolution.None,
            tracker.observeCompletion(alipay, amount("16.00"), "测试餐饮商户", TransactionType.EXPENSE),
        )
    }

    @Test
    fun aCompletionPageWithAConflictingMerchantDoesNotMatch() {
        val tracker = tracker()
        observePrePayment(tracker, merchant = "测试餐饮商户")
        clock += 3_000

        assertEquals(
            "商户同时存在却对不上，就不是同一笔",
            AlipayPaymentFlowTracker.Resolution.None,
            tracker.observeCompletion(alipay, amount("15.87"), "另一个测试商户", TransactionType.EXPENSE),
        )
    }

    @Test
    fun aCompletionPageWithoutAMerchantStillMatches() {
        // 付款完成页常常没有商户标签；商户缺失时不能因此拒绝匹配。
        val tracker = tracker()
        observePrePayment(tracker, merchant = null)
        clock += 3_000

        assertTrue(
            tracker.observeCompletion(alipay, amount("15.87"), null, TransactionType.EXPENSE)
                is AlipayPaymentFlowTracker.Resolution.Matched,
        )
    }

    @Test
    fun twoLiveFlowsThatBothMatchAreNeverPickedArbitrarily() {
        // 两笔同额付款都在窗口里：页面属于哪一笔无从判断 → 明确报告歧义，绝不挑一条。
        val tracker = tracker()
        observePrePayment(tracker, amountText = "15.87", merchant = "测试商户甲")
        clock += 500
        observePrePayment(tracker, amountText = "15.87", merchant = null)
        clock += 3_000

        assertEquals(
            AlipayPaymentFlowTracker.Resolution.Ambiguous,
            tracker.observeCompletion(alipay, amount("15.87"), null, TransactionType.EXPENSE),
        )
    }

    @Test
    fun anOppositeDirectionFlowIsNotClaimedByAnExpensePage() {
        val tracker = tracker()
        tracker.observePrePayment(
            sourcePackage = alipay,
            amount = amount("15.87"),
            merchant = null,
            transactionType = TransactionType.INCOME,
        )
        clock += 1_000

        assertEquals(
            "同额反向是两笔不同的账",
            AlipayPaymentFlowTracker.Resolution.None,
            tracker.observeCompletion(alipay, amount("15.87"), null, TransactionType.EXPENSE),
        )
    }

    @Test
    fun anotherSourceNeverClaimsAlipaysFlow() {
        val tracker = tracker()
        observePrePayment(tracker)
        clock += 1_000

        assertEquals(
            AlipayPaymentFlowTracker.Resolution.None,
            tracker.observeCompletion("com.tencent.mm", amount("15.87"), null, TransactionType.EXPENSE),
        )
    }

    // ── 页面自带交易时间：流程只被消费掉 ───────────────────────

    @Test
    fun aConsumedFlowIsNoLongerAvailableForAnotherPayment() {
        val tracker = tracker()
        observePrePayment(tracker)

        tracker.markConsumed(alipay, amount("15.87"), TransactionType.EXPENSE)
        clock += 1_000

        assertEquals("已经用页面标注时间记过的流程不该再被认领一次", 0, tracker.pendingCount())
        assertEquals(
            AlipayPaymentFlowTracker.Resolution.None,
            tracker.observeCompletion(alipay, amount("15.87"), null, TransactionType.EXPENSE),
        )
    }

    @Test
    fun clearingRemovesEverything() {
        val tracker = tracker()
        observePrePayment(tracker)

        tracker.clear()

        assertEquals(0, tracker.pendingCount())
    }
}
