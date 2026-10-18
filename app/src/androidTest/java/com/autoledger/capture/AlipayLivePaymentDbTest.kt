package com.autoledger.capture

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.autoledger.data.local.AppDatabase
import com.autoledger.data.model.NotificationData
import com.autoledger.data.model.TransactionType
import com.autoledger.data.repository.PageIdentity
import com.autoledger.data.repository.TransactionRepository
import com.autoledger.notification.NotificationNormalizer
import com.autoledger.notification.ParseConfidence
import com.autoledger.notification.ParseResult
import java.math.BigDecimal
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **支付宝点餐付款漏记**（2026-10-09 12:13 真机）在真实 Room 上的下游行为。
 *
 * 场景：付款完成页**没有显示交易时间**。旧实现直接放弃 → 一笔真实付款既没有账单、
 * 也没有待确认，彻底漏记。这一组钉住修好之后的四件事：
 *
 * 1. 有对应的实时付款流程 → 生成**一条**待确认，时间来自这次流程的观察时刻；
 * 2. 同一页连续触发 6 次事件 → 仍然只有一条（幂等）；
 * 3. 没有流程（历史页面）→ **不使用当前时间**，什么都不生成；
 * 4. 随后到达的真实交易通知 → 收掉这条补记，不产生两笔。
 *
 * 全部用 in-memory 库与合成输入，不碰任何真实用户数据。
 */
@RunWith(AndroidJUnit4::class)
class AlipayLivePaymentDbTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val ALIPAY = "com.eg.android.AlipayGphone"

    private fun withDb(block: suspend (AppDatabase) -> Unit) = runBlocking {
        val target = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            block(target)
        } finally {
            target.close()
        }
    }

    private fun repo(db: AppDatabase) = TransactionRepository(
        db.transactionDao(), db.categoryRuleDao(), db.pendingTransactionDao(),
    )

    @Test
    fun flowMerchantSurvivesMissingCompletionMerchantIntoRoom() = withDb { db ->
        val tracker = Tracker(10_000_000L)
        tracker.observePrePayment(merchant = "测试餐饮商户")
        tracker.clock += 3_000L
        val original = completionPage(merchant = null)
        val matched = tracker.tracker.observeCompletion(ALIPAY, original.amount, null, original.transactionType)
            as AlipayPaymentFlowTracker.Resolution.Matched
        val effective = PaymentEvidenceResolver.withFlowMerchant(original, matched.flow.merchant)
        val identity = PageIdentity.LiveFlow(matched.flow.stableFlowId, "EXPENSE|15.87")
        assertTrue(repo(db).savePendingFromPage(effective, ALIPAY, tracker.clock, identity))
        assertEquals("测试餐饮商户", db.pendingTransactionDao().observeAll().first().single().merchant)
    }

    /** 可控时钟的流程追踪器：付款前 → 完成页的时序完全由测试决定。 */
    private class Tracker(seed: Long) {
        var clock = seed
        private var counter = 0
        val tracker = AlipayPaymentFlowTracker(
            now = { clock },
            newFlowId = { "flow-${++counter}" },
        )

        fun observePrePayment(amount: String = "15.87", merchant: String? = "测试餐饮商户") =
            tracker.observePrePayment(
                sourcePackage = ALIPAY_PACKAGE,
                amount = BigDecimal(amount),
                merchant = merchant,
                transactionType = TransactionType.EXPENSE,
            )

        companion object {
            const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"
        }
    }
    /** 完成页证据：**没有** paymentTimeHint——这正是真机上的形态。 */
    private fun completionPage(
        amount: String = "15.87",
        merchant: String? = "测试餐饮商户",
        withPageTime: Boolean = false,
    ) = PaymentPageEvidence(
        amount = BigDecimal(amount),
        merchant = merchant,
        rawText = "付款成功 实付金额 ¥$amount 测试餐饮商户",
        paymentTimeHint = if (withPageTime) 1_790_000_000_000L else null,
        status = PageStatus.COMPLETED,
        transactionType = TransactionType.EXPENSE,
    )

    // ── 实时流程：缺交易时间也要生成一条待确认 ────────────────────

    @Test
    fun aCompletionPageWithALiveFlowBecomesExactlyOnePendingBackfill() = withDb { db ->
        val repository = repo(db)
        val tracker = Tracker(1_000_000L)
        val flow = tracker.observePrePayment()
        tracker.clock += 8_000

        val payment = completionPage()
        val identity = PageIdentity.LiveFlow(
            stableFlowId = flow.stableFlowId,
            amountText = "${payment.transactionType}|${payment.amount.toPlainString()}",
        )
        val occurredAt = tracker.clock

        assertTrue(repository.savePendingFromPage(payment, ALIPAY, occurredAt, identity))

        val pending = db.pendingTransactionDao().observeAll().first().single()
        assertEquals(BigDecimal("15.87"), pending.amount)
        assertEquals(TransactionType.EXPENSE, pending.transactionType)
        assertEquals("测试餐饮商户", pending.merchant)
        assertEquals("时间是这次流程的观察时刻，不是页面标注的（页面没有标注）", occurredAt, pending.occurredAt)
        assertEquals(TransactionRepository.PAGE_PARSER_ID, pending.parserId)
        assertEquals("解析器版本要能区分新旧规则", 3, pending.parserVersion)
        assertTrue("说明里要写清时间是怎么来的", pending.reason.contains("观察时刻"))
        assertEquals("待确认不进账单", 0, db.transactionDao().observeAll().first().size)
    }

    @Test
    fun sixAccessibilityEventsOnTheSameCompletionPageStillProduceOnePending() = withDb { db ->
        // 真机日志里那一页在 3 秒内触发了 6 次读取（导出里合并成「重复 6 次」）。
        // 6 次都拿同一个流程 id 时，只允许留下一条待确认。
        val repository = repo(db)
        val tracker = Tracker(2_000_000L)
        val flow = tracker.observePrePayment()
        tracker.clock += 5_000

        val payment = completionPage()
        val identity = PageIdentity.LiveFlow(
            stableFlowId = flow.stableFlowId,
            amountText = "${payment.transactionType}|${payment.amount.toPlainString()}",
        )

        val created = (1..6).count { attempt ->
            tracker.clock += 300
            repository.savePendingFromPage(payment, ALIPAY, tracker.clock, identity)
        }

        assertEquals("只有第一次真正写入了", 1, created)
        assertEquals("6 次事件只留一条待确认", 1, db.pendingTransactionDao().observeAll().first().size)
    }

    @Test
    fun twoDifferentLiveFlowsOfTheSameAmountGetTheirOwnBackfill() = withDb { db ->
        // 连续两笔同额付款是真实的两笔。身份里带流程 id，所以两条补记能同时存在。
        // （真机上「两条流程」来自两次不同的付款前页面：`observePrePayment` 会把
        // 同一来源同额同商户的连续观察归成一条，所以这里显式用两个流程 id。）
        val repository = repo(db)
        val payment = completionPage()

        assertTrue(
            repository.savePendingFromPage(
                payment,
                ALIPAY,
                3_000_000L,
                PageIdentity.LiveFlow("flow-1", "EXPENSE|15.87"),
            ),
        )
        assertTrue(
            repository.savePendingFromPage(
                payment,
                ALIPAY,
                3_060_000L,
                PageIdentity.LiveFlow("flow-2", "EXPENSE|15.87"),
            ),
        )

        assertEquals("同额不是同一笔：两条流程就是两笔", 2, db.pendingTransactionDao().observeAll().first().size)
    }

    @Test
    fun aHistoricalPageWithoutATimeNeverUsesTheCurrentTime() = withDb { db ->
        // 历史订单详情页：没有任何活着的流程，调用方只能给出 occurredAt = null。
        // 仓库必须拒绝，而不是拿「现在」凑一条错日期的待确认。
        val repository = repo(db)

        val created = repository.savePendingFromPage(completionPage(), ALIPAY, occurredAt = null)

        assertFalse("没有时间依据就不补记", created)
        assertEquals(0, db.pendingTransactionDao().observeAll().first().size)
        assertEquals(0, db.transactionDao().observeAll().first().size)
    }

    // ── 页面自带交易时间：老路径不变 ──────────────────────────────

    @Test
    fun aPageWithItsOwnTransactionTimeStillUsesThatTime() = withDb { db ->
        val repository = repo(db)
        val page = completionPage(withPageTime = true)

        assertTrue(repository.savePendingFromPage(page, ALIPAY, page.paymentTimeHint))

        val pending = db.pendingTransactionDao().observeAll().first().single()
        assertEquals(page.paymentTimeHint, pending.occurredAt)
        assertTrue("这一条走的是老说明（没有实时流程）", !pending.reason.contains("观察时刻"))
    }

    // ── 通知后到：与页面补记合流，不产生两笔 ─────────────────────

    @Test
    fun theNotificationArrivingLaterSupersedesTheLiveFlowBackfill() = withDb { db ->
        val repository = repo(db)
        val tracker = Tracker(4_000_000L)
        val flow = tracker.observePrePayment()
        tracker.clock += 4_000
        val occurredAt = tracker.clock
        val payment = completionPage()
        val identity = PageIdentity.LiveFlow(
            stableFlowId = flow.stableFlowId,
            amountText = "${payment.transactionType}|${payment.amount.toPlainString()}",
        )
        assertTrue(repository.savePendingFromPage(payment, ALIPAY, occurredAt, identity))

        // 真实的支付宝交易通知随后到账。
        repository.save(
            success("15.87", occurredAt + 3_000),
            notification("你有一笔15.87元的支出"),
        )

        assertEquals("补记被正式账单取代", 0, db.pendingTransactionDao().observeAll().first().size)
        assertEquals("正式账单只有一笔", 1, db.transactionDao().observeAll().first().size)
    }

    @Test
    fun anOppositeDirectionBillDoesNotSwallowTheLiveFlowBackfill() = withDb { db ->
        val repository = repo(db)
        val tracker = Tracker(5_000_000L)
        val flow = tracker.observePrePayment()
        tracker.clock += 2_000
        val occurredAt = tracker.clock
        val payment = completionPage()
        assertTrue(
            repository.savePendingFromPage(
                payment,
                ALIPAY,
                occurredAt,
                PageIdentity.LiveFlow(flow.stableFlowId, "EXPENSE|15.87"),
            ),
        )

        repository.save(
            success("15.87", occurredAt + 1_000, TransactionType.INCOME),
            notification("已收到转账 ¥15.87"),
        )

        assertEquals("同额反向不是同一笔", 1, db.pendingTransactionDao().observeAll().first().size)
    }

    // ── 金额：15.87 而不是 16.00 ─────────────────────────────────

    @Test
    fun theLiveFlowCarriesTheActualPaidAmountNotTheOriginalPrice() = withDb { db ->
        // 完成页读到的实付是 15.87（不是原价 16.00）；待确认里记下来的必须是它。
        val repository = repo(db)
        val page = completionPage(amount = "15.87")
        assertNull("这一页必须没有标注交易时间", page.paymentTimeHint)

        assertTrue(
            repository.savePendingFromPage(
                page,
                ALIPAY,
                6_000_000L,
                PageIdentity.LiveFlow("flow-amount", "EXPENSE|15.87"),
            ),
        )

        assertEquals(
            BigDecimal("15.87"),
            db.pendingTransactionDao().observeAll().first().single().amount,
        )
    }

    @Test
    fun laterPageMerchantFillsExistingPendingWithoutReplacingIt() = withDb { db ->
        val repository = repo(db)
        val page = completionPage(merchant = null)
        val identity = PageIdentity.LiveFlow("test-merchant", "EXPENSE|15.87")
        assertTrue(repository.savePendingFromPage(page, ALIPAY, 1_000_000L, identity))
        assertTrue(repository.fillPagePendingMerchant(ALIPAY, identity, "测试餐饮商户"))
        assertFalse(repository.fillPagePendingMerchant(ALIPAY, identity, "其他对象"))
        val row = db.pendingTransactionDao().observeAll().first().single()
        assertEquals("测试餐饮商户", row.merchant)
        assertEquals(BigDecimal("15.87"), row.amount)
    }

    private fun success(
        amount: String,
        occurredAt: Long,
        type: TransactionType = TransactionType.EXPENSE,
    ) = ParseResult.Success(
        parserId = "alipay",
        parserVersion = 5,
        reason = "测试构造",
        amount = BigDecimal(amount),
        transactionType = type,
        merchant = null,
        occurredAt = occurredAt,
        confidence = ParseConfidence.HIGH,
    )

    private fun notification(text: String) = NotificationNormalizer.normalize(
        NotificationData(
            packageName = ALIPAY,
            notificationKey = "0|$ALIPAY|${text.hashCode()}|null|10326",
            notificationId = text.hashCode(),
            postTime = 1_000L,
            flags = 0,
            group = null,
            groupKey = null,
            channelId = "ORDER",
            title = "支付宝",
            text = text,
            subText = null,
            bigText = null,
            summaryText = null,
            infoText = null,
            template = null,
            textLines = emptyList(),
            extras = emptyMap(),
        ),
    )
}
