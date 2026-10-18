package com.autoledger.capture

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.autoledger.data.local.AppDatabase
import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.NotificationData
import com.autoledger.data.model.TransactionType
import com.autoledger.data.repository.PageIdentity
import com.autoledger.data.repository.TransactionRepository
import com.autoledger.notification.NotificationNormalizer
import com.autoledger.notification.ParseConfidence
import com.autoledger.notification.ParseResult
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 微信「个人扫码付款交易详情页」在**真实 Room** 上的下游行为。
 *
 * 上游的语义由 `WeChatQrPaymentPageTest`（合成页面）钉住；这里只验 SQL 那一层：
 * 页面证据与窗口里的账单怎么配、配不上时留下什么、反复打开会不会攒出一堆待确认。
 *
 * 全部用 **in-memory 库**，不碰任何用户数据。
 */
@RunWith(AndroidJUnit4::class)
class PaymentPageCorrelationDbTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val WECHAT = "com.tencent.mm"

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
    fun orderMetadataOnlyFillsUniqueExistingExpenseAndKeepsUserValue() = withDb { db ->
        val id = seedBill(db, "order-fill", "18.00", 1_005_000L)
        val repository = repo(db)
        val order = OrderMerchantEvidence("测试面馆", BigDecimal("18"), 1_000_000L, null)
        assertTrue(repository.enrichMerchantFromOrder(WECHAT, order))
        assertEquals("测试面馆", db.transactionDao().findById(id)!!.merchant)
        assertFalse(repository.enrichMerchantFromOrder(WECHAT, order.copy(merchant = "其他商户")))
        assertEquals(1, db.transactionDao().observeAll().first().size)
        assertEquals(0, db.pendingTransactionDao().observeAll().first().size)
    }

    @Test
    fun orderMetadataCannotCreatePaymentOrCrossSources() = withDb { db ->
        val repository = repo(db)
        val order = OrderMerchantEvidence("测试面馆", BigDecimal("18"), 1_000_000L, null)
        assertFalse(repository.enrichMerchantFromOrder(WECHAT, order))
        val id = seedBill(db, "order-other-source", "18.00", 1_005_000L)
        assertFalse(repository.enrichMerchantFromOrder("com.eg.android.AlipayGphone", order))
        assertNull(db.transactionDao().findById(id)!!.merchant)
        assertEquals(0, db.pendingTransactionDao().observeAll().first().size)
    }

    @Test
    fun orderMetadataRejectsAmbiguityWrongDirectionAndOutOfWindow() = withDb { db ->
        val repository = repo(db)
        val order = OrderMerchantEvidence("测试面馆", BigDecimal("18"), 1_000_000L, null)
        seedBill(db, "income", "18", 1_005_000L, TransactionType.INCOME)
        seedBill(db, "too-old", "18", 999_000L)
        seedBill(db, "too-late", "18", 1_061_000L)
        assertFalse(repository.enrichMerchantFromOrder(WECHAT, order))
        seedBill(db, "expense-a", "18", 1_006_000L)
        seedBill(db, "expense-b", "18", 1_007_000L)
        assertFalse(repository.enrichMerchantFromOrder(WECHAT, order))
        assertTrue(db.transactionDao().observeAll().first().all { it.merchant == null })
    }

    private suspend fun seedBill(
        db: AppDatabase,
        fingerprint: String,
        amount: String,
        occurredAt: Long,
        type: TransactionType = TransactionType.EXPENSE,
    ): Long = db.transactionDao().insert(
        TransactionEntity(
            amount = BigDecimal(amount), transactionType = type, merchant = null,
            occurredAt = occurredAt, sourcePackage = WECHAT,
            sourceNotificationKey = "", sourceNotificationId = 0, rawNotificationText = "",
            category = null, userConfirmed = false, fingerprint = fingerprint, createdAt = occurredAt,
        ),
    )

    /** 真机页面的逐行文案（隐私字段已替换，见 samples/2026-10-02-wechat-qr-payment-detail.txt）。 */
    private class Node(
        override val text: String? = null,
        override val contentDescription: String? = null,
        override val children: List<TextNode> = emptyList(),
    ) : TextNode

    private fun qrPage(amount: String = "-12.00", time: String = "2026年10月02日 21:00:43"): TextNode =
        listOf(
            "收款人甲13900000000", "留言", "主页", "交易详情", amount,
            "扫二维码付款-给收款人甲", "当前状态 支付成功", "收款方备注 二维码收款",
            "支付方式 零钱", "转账时间 $time", "转账单号 10000000000000000000000000000000",
            "交易服务", "本页由财付通提供",
        ).let { lines -> Node(text = lines.first(), children = lines.drop(1).map { Node(text = it) }) }

    private fun pageTime(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute, second)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun extract(page: TextNode): PaymentPageEvidence {
        val evidence = WeChatPaymentResultExtractor().extract(page)
        assertNotNull("这一页必须被认出来", evidence)
        return evidence!!
    }

    // ── 有对应账单：只补字段 ──────────────────────────────────────

    @Test
    fun theRealPageFillsTheMerchantOnTheMatchingBillAndCreatesNothingElse() = withDb { db ->
        val repository = repo(db)
        val at = pageTime(2026, 10, 2, 21, 0, 43)
        val bill = seedBill(db, "fp-real", "12.00", at)

        val page = extract(qrPage())
        assertEquals(BigDecimal("12.00"), page.amount)
        assertEquals("收款人甲", page.merchant)

        val candidates = repository.candidatesInWindow(WECHAT, at - 300_000, at + 300_000)
        val same = PaymentPageCorrelator.sameAsPage(candidates, page.amount, page.transactionType)
        assertEquals("窗口里那一笔就是它", listOf(bill), same.map { it.id })

        val match = PaymentEventCorrelator.match(
            CapturedFinancialEvent(
                sourcePackage = WECHAT,
                captureMethod = CaptureMethod.ACCESSIBILITY,
                eventType = "PAYMENT",
                amount = page.amount,
                counterparty = page.merchant,
                occurredAt = at,
                rawText = page.rawText.take(300),
                transactionType = page.transactionType,
            ),
            candidates,
        )
        assertNotNull(match)
        assertTrue(repository.fillMerchant(match!!.transactionId, match.merchant))

        assertEquals("收款人甲", db.transactionDao().findById(bill)!!.merchant)
        assertEquals("只补字段，不新增待确认", 0, db.pendingTransactionDao().observeAll().first().size)
        assertEquals("不新增账单", 1, db.transactionDao().observeAll().first().size)
    }

    /**
     * 这一轮修掉的一个**静默错账**：页面读不出商户时，旧逻辑会跳过「窗口里已经有这笔账」
     * 的判断，直接按页面证据生成一条待确认补记——于是**已经入账的一笔凭空多出一条待确认**，
     * 用户确认出来就是重复账单。
     */
    @Test
    fun anAlreadyBookedPaymentNeverGetsAPageBackfillEvenWithoutAMerchant() = withDb { db ->
        val repository = repo(db)
        val at = pageTime(2026, 10, 2, 21, 0, 43)
        seedBill(db, "fp-booked", "12.00", at)

        // 没有「…-给某人」这一行 → 商户读不出来，但金额与时间都在。
        val page = extract(qrPage().let { Node(text = "交易详情", children = listOf(
            Node(text = "-12.00"), Node(text = "当前状态 支付成功"),
            Node(text = "转账时间 2026年10月02日 21:00:43"),
        )) })
        assertNull(page.merchant)

        val candidates = repository.candidatesInWindow(WECHAT, at - 300_000, at + 300_000)
        val same = PaymentPageCorrelator.sameAsPage(candidates, page.amount, page.transactionType)
        assertTrue("窗口里有这一笔，就不该走到生成补记那一步", same.isNotEmpty())
    }

    // ── 没有对应账单：生成标注清楚的待确认补记 ────────────────────

    @Test
    fun aPageWithNoMatchingBillBecomesAPendingBackfillThatSaysWhereItCameFrom() = withDb { db ->
        val repository = repo(db)
        val at = pageTime(2026, 10, 2, 21, 0, 43)
        val page = extract(qrPage())

        assertTrue(repository.savePendingFromPage(page, WECHAT, page.paymentTimeHint))

        val pending = db.pendingTransactionDao().observeAll().first().single()
        assertEquals(BigDecimal("12.00"), pending.amount)
        assertEquals(TransactionType.EXPENSE, pending.transactionType)
        assertEquals("收款人甲", pending.merchant)
        assertEquals("必须用**页面标注的交易时间**，不是打开页面的时间", at, pending.occurredAt)
        assertTrue("说明里要写清来自哪个来源的详情页", pending.reason.contains("来自微信详情页"))
        assertEquals(TransactionRepository.PAGE_PARSER_ID, pending.parserId)
    }

    @Test
    fun reOpeningTheSamePageDoesNotPileUpPendingBackfills() = withDb { db ->
        val repository = repo(db)
        val at = pageTime(2026, 10, 2, 21, 0, 43)
        val page = extract(qrPage())

        assertTrue(repository.savePendingFromPage(page, WECHAT, page.paymentTimeHint))
        assertTrue("有交易单号时页身份就是它", repository.hasPageBackedPending(WECHAT, page.amount, page.paymentTimeHint!!, PageIdentity.of(page, page.paymentTimeHint!!)))
        assertFalse("再打开一次不该再生成一条", repository.savePendingFromPage(page, WECHAT, page.paymentTimeHint))

        assertEquals(1, db.pendingTransactionDao().observeAll().first().size)
    }

    @Test
    fun twoDifferentPaymentsOfTheSameAmountEachGetTheirOwnBackfill() = withDb { db ->
        val repository = repo(db)
        val first = extract(qrPage())
        val second = extract(qrPage(time = "2026年10月02日 22:30:00"))

        assertTrue(repository.savePendingFromPage(first, WECHAT, first.paymentTimeHint))
        assertTrue(repository.savePendingFromPage(second, WECHAT, second.paymentTimeHint))

        assertEquals("同额不是同一笔：时间不同就是两笔", 2, db.pendingTransactionDao().observeAll().first().size)
    }

    // ── 方向：同额反向不是同一笔 ─────────────────────────────────

    @Test
    fun aPendingBackfillIsNotSupersededByAnOppositeDirectionBill() = withDb { db ->
        val repository = repo(db)
        val at = pageTime(2026, 10, 2, 21, 0, 43)
        assertTrue(repository.savePendingFromPage(extract(qrPage()), WECHAT, pageTime(2026, 10, 2, 21, 0, 43)))

        // 同来源同额的一笔**收入**到账：它和这条支出补记不是同一笔。
        repository.save(success("12.00", at, TransactionType.INCOME), notification("已收到转账 ¥12.00"))

        assertEquals(
            "方向不同不该被收掉：同额不是同一笔交易的充分条件",
            1,
            db.pendingTransactionDao().observeAll().first().size,
        )
    }

    @Test
    fun aPendingBackfillIsSupersededByTheSameDirectionBillThatArrivesLater() = withDb { db ->
        val repository = repo(db)
        val at = pageTime(2026, 10, 2, 21, 0, 43)
        assertTrue(repository.savePendingFromPage(extract(qrPage()), WECHAT, pageTime(2026, 10, 2, 21, 0, 43)))

        repository.save(success("12.00", at + 5_000, TransactionType.EXPENSE), notification("已支付¥12.00"))

        assertEquals(
            "同来源同额同方向同时间窗 → 通知到账后补记被收掉，用户不会确认出重复账单",
            0,
            db.pendingTransactionDao().observeAll().first().size,
        )
        assertEquals("正式账单只有一笔", 1, db.transactionDao().observeAll().first().size)
    }

    private fun success(amount: String, occurredAt: Long, type: TransactionType) = ParseResult.Success(
        parserId = "wechat",
        parserVersion = 2,
        reason = "测试构造",
        amount = BigDecimal(amount),
        transactionType = type,
        merchant = null,
        occurredAt = occurredAt,
        confidence = ParseConfidence.HIGH,
    )

    private fun notification(text: String) = NotificationNormalizer.normalize(
        NotificationData(
            packageName = WECHAT,
            notificationKey = "0|com.tencent.mm|${text.hashCode()}|null|10310",
            notificationId = text.hashCode(),
            postTime = 1_000L,
            flags = 0,
            group = null,
            groupKey = null,
            channelId = null,
            title = "微信支付",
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
