package com.autoledger.capture

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.autoledger.data.local.AppDatabase
import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.NotificationData
import com.autoledger.data.model.TransactionType
import com.autoledger.data.repository.SaveOutcome
import com.autoledger.data.repository.TransactionRepository
import com.autoledger.notification.NotificationNormalizer
import com.autoledger.notification.ParseConfidence
import com.autoledger.notification.ParseResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigDecimal

/**
 * 无障碍补商户在真实 Room 上的行为。全部用 **in-memory 库**，不碰用户数据。
 *
 * 纯逻辑由 `PaymentEventCorrelatorTest` 覆盖；这里只钉住两件 SQL 层面的事：
 * 候选查询的来源/窗口过滤，以及「只补空」在真正的 UPDATE 上确实成立。
 */
@RunWith(AndroidJUnit4::class)
class MerchantEnrichmentTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun db() = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()

    /** 支付宝的通知来源包名；无障碍事件的来源必须与账单的 `sourcePackage` 一致才配得上。 */
    private val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"

    private fun <T> withDb(block: suspend (AppDatabase) -> T): T = runBlocking {
        val target = db()
        try { block(target) } finally { target.close() }
    }

    private suspend fun seed(
        db: AppDatabase,
        fingerprint: String,
        amount: String = "27.50",
        merchant: String? = null,
        source: String = "com.tencent.mm",
        occurredAt: Long = 1_000L,
    ): Long = db.transactionDao().insert(
        TransactionEntity(
            amount = BigDecimal(amount), transactionType = TransactionType.EXPENSE,
            merchant = merchant, occurredAt = occurredAt, sourcePackage = source,
            sourceNotificationKey = "", sourceNotificationId = 0, rawNotificationText = "",
            category = null, userConfirmed = false, fingerprint = fingerprint, createdAt = occurredAt,
        ),
    )

    @Test
    fun candidatesAreScopedToTheSourceAndTheWindow() = withDb { target ->
        seed(target, "in-window", occurredAt = 1_000)
        seed(target, "out-of-window", occurredAt = 10_000)
        seed(target, "other-source", source = "com.eg.android.AlipayGphone", occurredAt = 1_000)
        val repo = TransactionRepository(target.transactionDao(), target.categoryRuleDao(), target.pendingTransactionDao())

        val candidates = repo.candidatesInWindow("com.tencent.mm", from = 500, to = 2_000)

        assertEquals(1, candidates.size)
        assertEquals("in-window", candidates.single().fingerprint)
    }

    @Test
    fun merchantIsFilledOnlyWhenCurrentlyEmpty() = withDb { target ->
        val repo = TransactionRepository(target.transactionDao(), target.categoryRuleDao(), target.pendingTransactionDao())
        val id = seed(target, "fp-1")

        assertTrue(repo.fillMerchant(id, "遇见小面"))
        assertEquals("遇见小面", target.transactionDao().findById(id)!!.merchant)

        // 已经有商户就不再覆盖——用户手填的或导入带来的都比界面读来的可靠。
        assertFalse(repo.fillMerchant(id, "别的商户"))
        assertEquals("遇见小面", target.transactionDao().findById(id)!!.merchant)
    }

    @Test
    fun fillingMerchantLeavesAmountTypeAndTimeUntouched() = withDb { target ->
        // 分类**不在**这里断言：对一笔未分类的账单，补商户后顺带补上分类是设计行为
        // （见 fillingTheMerchantAlsoClassifiesAnUncategorisedBill 与
        // anAlreadyCategorisedBillIsNotReclassified 两条）。
        // 这一条只钉住「补商户不会动到钱和方向」。
        val repo = TransactionRepository(target.transactionDao(), target.categoryRuleDao(), target.pendingTransactionDao())
        val id = seed(target, "fp-2", amount = "27.50")
        val before = target.transactionDao().findById(id)!!

        repo.fillMerchant(id, "遇见小面")

        val after = target.transactionDao().findById(id)!!
        assertEquals(before.amount, after.amount)
        assertEquals(before.transactionType, after.transactionType)
        assertEquals(before.occurredAt, after.occurredAt)
        assertEquals("遇见小面", after.merchant)
    }

    @Test
    fun fillingTheMerchantAlsoClassifiesAnUncategorisedBill() = withDb { target ->
        // 案例 2 的关键一步：入账时商户还是 null，所以那笔账只能落未分类；
        // 商户补上来之后如果不再跑一次分类，「遇见小面」就会永远停在未分类。
        val repo = TransactionRepository(target.transactionDao(), target.categoryRuleDao(), target.pendingTransactionDao())
        val id = seed(target, "fp-case2", amount = "27.50")
        assertEquals(null, target.transactionDao().findById(id)!!.category)

        repo.fillMerchant(id, "遇见小面")

        val after = target.transactionDao().findById(id)!!
        assertEquals("遇见小面", after.merchant)
        assertEquals("「遇见小面」命中关键词表里的「小面」", Category.FOOD, after.category)
        assertEquals("KEYWORD", after.categoryOrigin)
        assertFalse("这是系统推断，不能伪装成用户确认过", after.userConfirmed)
    }

    @Test
    fun anAlreadyCategorisedBillIsNotReclassified() = withDb { target ->
        // 用户已经定过分类的账，补商户只是补一个字段，不许顺手动分类。
        val repo = TransactionRepository(target.transactionDao(), target.categoryRuleDao(), target.pendingTransactionDao())
        val id = seed(target, "fp-keep", amount = "27.50")
        target.transactionDao().suggestCategory(id, Category.TRAVEL, "USER")

        repo.fillMerchant(id, "遇见小面")

        val after = target.transactionDao().findById(id)!!
        assertEquals("遇见小面", after.merchant)
        assertEquals(Category.TRAVEL, after.category)
        assertEquals("USER", after.categoryOrigin)
    }

    @Test
    fun reclassifyingAfterEnrichmentWritesNoLearningEvidence() = withDb { target ->
        // 补商户后的重分类是**系统自己的推断**。如果它顺手写一条学习证据，
        // 就等于系统用自己的结论训练自己——一次误判会被固化，且用户从不知情。
        val learningDao = target.categoryLearningDao()
        val repo = TransactionRepository(
            target.transactionDao(), target.categoryRuleDao(), target.pendingTransactionDao(),
            learningDao = learningDao,
            learningEnabled = { true },
        )
        val id = seed(target, "fp-evidence", amount = "27.50")

        repo.fillMerchant(id, "江西小炒")

        assertEquals(Category.FOOD, target.transactionDao().findById(id)!!.category)
        assertEquals("自动重分类不得产生学习证据", 0, learningDao.total())
    }

    @Test
    fun blankMerchantIsIgnoredRatherThanWritten() = withDb { target ->
        val repo = TransactionRepository(target.transactionDao(), target.categoryRuleDao(), target.pendingTransactionDao())
        val id = seed(target, "fp-3")

        assertFalse(repo.fillMerchant(id, "   "))
        assertEquals(null, target.transactionDao().findById(id)!!.merchant)
    }

    @Test
    fun aMerchantTheUserClearedIsNotFilledBackInByRealSql() = withDb { target ->
        // 这一条验的是真 SQL：清空动作必须落进 merchantEditedByUser 列，
        // 否则下一次自动补全会把用户刚做的决定抹掉，而单测里的假 DAO 看不出来。
        val repo = TransactionRepository(target.transactionDao(), target.categoryRuleDao(), target.pendingTransactionDao())
        val id = seed(target, "fp-cleared", merchant = "遇见小面")

        repo.editDetails(id, "27.50", "")

        val cleared = target.transactionDao().findById(id)!!
        assertEquals(null, cleared.merchant)
        assertTrue("清空要留下痕迹", cleared.merchantEditedByUser)
        assertFalse(repo.fillMerchant(id, "遇见小面"))
        assertEquals(null, target.transactionDao().findById(id)!!.merchant)
    }

    @Test
    fun aBillArrivingAfterThePageClaimsTheStoredMerchant() = withDb { target ->
        // 顺序 B 的完整链路（真 Room）：页面先到 → 证据暂存 → 通知入账时认领并重新分类。
        val store = MerchantEvidenceStore()
        val repo = TransactionRepository(
            target.transactionDao(), target.categoryRuleDao(), target.pendingTransactionDao(),
            merchantEvidence = store,
        )
        store.record(
            MerchantEvidenceStore.Evidence(
                sourcePackage = "com.tencent.mm",
                amount = BigDecimal("24.90"),
                merchant = "麦当劳",
                occurredAt = 1_000L,
                observedAt = System.currentTimeMillis(),
            ),
        )

        val outcome = repo.save(success("24.90"), notification("微信支付: 已支付¥24.90"))

        assertEquals(SaveOutcome.SAVED, outcome)
        val row = target.transactionDao().listBySourceInRange("com.tencent.mm", 0, 10_000).single()
        assertEquals("麦当劳", row.merchant)
        assertEquals(Category.FOOD, row.category)
        assertFalse("自动补全不能伪装成用户确认", row.userConfirmed)
        assertEquals("认领即消费", 0, store.size())
    }

    // ── 支付宝付款成功页的金额进入关联链路（合成页面，不是真机样本） ──

    /** 合成节点树：支付宝付款成功页，主金额没有货币符号、优惠金额带 `¥`。 */
    private class Node(
        override val text: String? = null,
        override val contentDescription: String? = null,
        override val children: List<TextNode> = emptyList(),
    ) : TextNode

    private fun alipayPage(vararg lines: String): TextNode = Node(
        text = lines.firstOrNull(),
        children = lines.drop(1).map { Node(text = it) },
    )

    @Test
    fun thePaidAmountFromThePageIsWhatGetsCorrelatedNotTheDiscount() = withDb { target ->
        val repo = TransactionRepository(target.transactionDao(), target.categoryRuleDao(), target.pendingTransactionDao())
        val pageTime = java.time.LocalDateTime.of(2026, 9, 29, 17, 47, 17)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        // 窗口里同时存在一笔 43.00（本笔）与一笔 5.00（另一笔真实消费）。
        val applied = seed(target, "fp-43", amount = "43.00", source = ALIPAY_PACKAGE, occurredAt = pageTime)
        val other = seed(target, "fp-5", amount = "5.00", source = ALIPAY_PACKAGE, occurredAt = pageTime)

        val result = AlipayPaymentPageExtractor().extract(
            alipayPage(
                "付款成功",
                "-43.00",
                "商户：铁路售票测试商户",
                "优惠 ¥5.00",
                "交易时间 2026-09-29 17:47:17",
            ),
        )
        val page = (result as AlipayPaymentPageExtractor.Result.Recognized).page
        assertEquals("页面读到的必须是实付金额", BigDecimal("43.00"), page.amount)

        val candidates = repo.candidatesInWindow(
            source = ALIPAY_PACKAGE,
            from = pageTime - PaymentEventCorrelator.DEFAULT_WINDOW_MILLIS,
            to = pageTime + PaymentEventCorrelator.DEFAULT_WINDOW_MILLIS,
        )
        val match = PaymentEventCorrelator.match(
            CapturedFinancialEvent(
                sourcePackage = ALIPAY_PACKAGE,
                captureMethod = CaptureMethod.ACCESSIBILITY,
                eventType = "PAYMENT",
                amount = page.amount,
                counterparty = page.merchant,
                occurredAt = pageTime,
                rawText = page.rawText.take(300),
                transactionType = page.transactionType,
            ),
            candidates,
        )

        assertTrue("页面证据必须关联到 43.00 那笔（实际=$match）", match != null)
        assertEquals(applied, match!!.transactionId)
        assertTrue(repo.fillMerchant(match.transactionId, match.merchant))
        assertEquals("铁路售票测试商户", target.transactionDao().findById(applied)!!.merchant)
        assertEquals("5.00 那笔不许被改", null, target.transactionDao().findById(other)!!.merchant)
    }

    @Test
    fun aWrongPageAmountWouldHaveProducedA5YuanPendingBackfillButNowItDoesNot() = withDb { target ->
        // 这一条钉住「错误金额的下游后果」：页面若读出 5.00，下面这段逻辑就会写出一条
        // 5.00 的待确认补记。金额读对之后，同页面只会在**没有对应账单**时按 43.00 建补记。
        val repo = TransactionRepository(target.transactionDao(), target.categoryRuleDao(), target.pendingTransactionDao())
        val pageTime = java.time.LocalDateTime.of(2026, 9, 29, 18, 0, 0)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

        val page = (
            AlipayPaymentPageExtractor().extract(
                alipayPage(
                    "付款成功",
                    "-43.00",
                    "商户：铁路售票测试商户",
                    "优惠 ¥5.00",
                    "交易时间 2026-09-29 18:00:00",
                ),
            ) as AlipayPaymentPageExtractor.Result.Recognized
            ).page

        assertTrue(repo.savePendingFromPage(page, "com.eg.android.AlipayGphone", page.paymentTimeHint))

        val pending = target.pendingTransactionDao().observeAll().first().single()
        assertEquals("待确认补记必须是 43.00，绝不能是优惠的 5.00", BigDecimal("43.00"), pending.amount)
    }

    private fun success(amount: String) = ParseResult.Success(        parserId = "wechat",
        parserVersion = 1,
        reason = "测试构造",
        amount = BigDecimal(amount),
        transactionType = TransactionType.EXPENSE,
        merchant = null,
        occurredAt = 1_000L,
        confidence = ParseConfidence.HIGH,
    )

    private fun notification(text: String) = NotificationNormalizer.normalize(
        NotificationData(
            packageName = "com.tencent.mm",
            notificationKey = "0|com.tencent.mm|1|null|10000",
            notificationId = 1,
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
