package com.autoledger.notification

import android.app.Notification
import android.os.Process
import android.service.notification.StatusBarNotification
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.autoledger.data.local.AppDatabase
import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.repository.DebugLogRepository
import com.autoledger.data.repository.SaveOutcome
import com.autoledger.data.repository.TransactionRepository
import com.autoledger.settings.AppSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 用已知样本文本跑「提取 → 归一化 → 解析 → 真实 Room」。
 *
 * 只验证应用内部的链路，**不模拟微信或 OPPO 的实际投递**——那需要真机。
 * 走真实 Room 而不是假 DAO，是因为建表、索引、TypeConverter 这些只有在真实数据库上才会暴露。
 */
@RunWith(AndroidJUnit4::class)
class NotificationPipelineTest {

    private lateinit var db: AppDatabase
    private lateinit var logs: DebugLogRepository
    private lateinit var transactions: TransactionRepository
    private val errors = mutableListOf<Exception>()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        logs = DebugLogRepository(db.debugNotificationDao())
        transactions = TransactionRepository(db.transactionDao(), db.categoryRuleDao(), db.pendingTransactionDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun processor(
        save: suspend (ParseResult.Success, NormalizedNotification) -> SaveOutcome = transactions::save,
    ) = NotificationProcessor(
        record = { n, k, c, p -> logs.record(n, k, c, p) },
        save = save,
        savePending = transactions::savePending,
        event = { title, detail, _ -> logs.recordSystemEvent(title, detail) },
        reportFailure = { errors += it },
    )

    /** 造一条真实的 StatusBarNotification；[build] 用来按用例改通知内容。 */
    private fun sbn(
        time: Long,
        key: String = "key-default",
        id: Int = -656511598,
        groupKey: String? = null,
        packageName: String = "com.tencent.mm",
        build: Notification.Builder.() -> Unit = {},
    ): StatusBarNotification {
        val notification = Notification.Builder(context, "qa")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .apply(build)
            .build()
        return StatusBarNotification(
            packageName, packageName, id, null,
            Process.myUid(), Process.myPid(), 0, notification, Process.myUserHandle(), time,
        )
    }

    private fun sample(time: Long): StatusBarNotification {
        val notification = Notification.Builder(context, "qa")
            .setContentTitle("微信支付")
            .setContentText("[11条]微信支付: 已支付¥9.00")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
        return StatusBarNotification(
            "com.tencent.mm", "com.tencent.mm", -656511598, null,
            Process.myUid(), Process.myPid(), 0, notification, Process.myUserHandle(), time,
        )
    }

    @Test
    fun pipelineRecordsThePaymentAndSuppressesTheRepeat() = runBlocking {
        val posted = sample(System.currentTimeMillis())
        repeat(2) {
            processor().process(posted.packageName, AppSettings()) { NotificationExtractor.extract(posted) }
        }

        assertTrue("unexpected pipeline exceptions: $errors", errors.isEmpty())
        val rows = transactions.observeAll().first()
        assertEquals(1, rows.size)
        assertEquals("9.00", rows.single().amount.toPlainString())
        assertTrue("a parsed category suggestion must not count as user confirmation", !rows.single().userConfirmed)
        assertEquals(1, logs.observeCountSince(0).first())
        assertTrue(logs.observeLatest().first().any { it.title == "未新增账单：重复通知" })
    }

    @Test
    fun pipelineStoresTheAggregationCountAndFlags() = runBlocking {
        val posted = sample(System.currentTimeMillis())
        processor().process(posted.packageName, AppSettings()) { NotificationExtractor.extract(posted) }

        val logged = logs.observeLatest().first().first { it.packageName == "com.tencent.mm" }
        assertEquals(11, logged.aggregatedCount)
        assertEquals("微信支付: 已支付¥9.00", logged.formattedText)
        assertEquals("[11条]微信支付: 已支付¥9.00", logged.text)
        assertEquals(0, logged.flags)
        assertTrue(!logged.isGroupSummary)
    }

    @Test
    fun anIncompleteParseGoesToPendingAndNotToTheBills() = runBlocking {
        // 正文不是已验证格式 → WeChatParser 返回 Unknown（不是 NeedsReview），
        // 所以这里改用真实会触发 NeedsReview 的路径：直接调用仓储，确认待确认表可写。
        val review = ParseResult.NeedsReview(
            parserId = "wechat",
            parserVersion = 1,
            reason = "金额被截断",
            amount = null,
            transactionType = null,
            merchant = null,
            occurredAt = System.currentTimeMillis(),
            confidence = ParseConfidence.LOW,
        )
        val posted = sample(System.currentTimeMillis())
        val normalized = NotificationNormalizer.normalize(NotificationExtractor.extract(posted))
        assertTrue(transactions.savePending(review, normalized))

        assertEquals(1, transactions.observePending().first().size)
        assertTrue("待确认不能进正式账单", transactions.observeAll().first().isEmpty())
    }

    @Test
    fun accountingFailureStillKeepsTheRawNotification() = runBlocking {
        val posted = sample(System.currentTimeMillis())
        val failing = processor(save = { _, _ -> error("injected failure") })
        failing.process(posted.packageName, AppSettings()) { NotificationExtractor.extract(posted) }

        assertEquals("the raw notification must survive an accounting failure", 1, logs.observeCountSince(0).first())
        assertTrue(logs.observeLatest().first().any { it.title == "记账失败" })
        assertTrue(transactions.observeAll().first().isEmpty())
        assertEquals(1, errors.size)
    }

    // ── 捕获完整性：ticker / MessagingStyle ─────────────────────

    @Test
    fun tickerIsExtractedSoTickerOnlyNotificationsAreNotLost() {
        val posted = sbn(System.currentTimeMillis()) {
            setContentTitle("微信支付")
            setTicker("微信支付: 已支付¥9.00")
        }

        val data = NotificationExtractor.extract(posted)

        assertEquals("微信支付: 已支付¥9.00", data.ticker)
        assertTrue("ticker 必须进入可搜索文本，否则解析器看不到它", data.searchableText.contains("已支付¥9.00"))
    }

    @Test
    fun messagingStyleMessagesAreExtracted() {
        val style = Notification.MessagingStyle("我")
            .addMessage("微信支付: 已支付¥27.50", System.currentTimeMillis(), "微信支付")
        val posted = sbn(System.currentTimeMillis()) {
            setContentTitle("微信支付")
            setStyle(style)
        }

        val data = NotificationExtractor.extract(posted)

        assertTrue(
            "MessagingStyle 正文既不在 EXTRA_TEXT 也不在 EXTRA_BIG_TEXT，漏读等于整条丢失。" +
                "android.messages=${data.extras["android.messages"]}，messages=${data.messages}",
            data.messages.any { it.contains("27.50") },
        )
    }

    // ── 聚合展开：摘要无金额时从同组子通知记账 ──────────────────

    @Test
    fun groupSummaryWithoutAmountAccountsFromItsChildren() = runBlocking {
        val now = System.currentTimeMillis()
        // id 必须不同：StatusBarNotification.key 由 id 参与合成，同 id 会被「排除自身」过滤掉。
        val summary = sbn(now, id = 1001) {
            setContentTitle("微信支付")
            setContentText("[3条] 微信支付")
            setGroup("grp-1")
            setGroupSummary(true)
        }
        val child = sbn(now + 500, id = 1002) {
            setContentTitle("微信支付")
            setContentText("微信支付: 已支付¥27.50")
            setGroup("grp-1")
        }

        // 分层断言：先钉住每一步的输入，失败时直接指出断在哪一层，
        // 而不是只报「没有账单」让人回去猜。
        val summaryData = NotificationExtractor.extract(summary)
        val childData = NotificationExtractor.extract(child)
        // 系统会把 groupKey 合成成 `0|com.tencent.mm|g:grp-1` 这种形式，
        // 所以这里比的是「两条通知的键一致」，而不是某个写死的字面量。
        assertNotNull("两条通知都必须带上系统分组键", summaryData.groupKey)
        assertEquals(summaryData.groupKey, childData.groupKey)
        assertTrue("摘要无金额，应该去查同组子通知", GroupedNotificationResolver.needsChildren(summaryData))
        assertEquals(
            "同组且像支付的子通知应被选中",
            1,
            GroupedNotificationResolver.paymentChildren(summaryData, listOf(childData)).size,
        )

        NotificationProcessor(
            record = { n, k, c, p -> logs.record(n, k, c, p) },
            save = transactions::save,
            savePending = transactions::savePending,
            event = { title, detail, _ -> logs.recordSystemEvent(title, detail) },
            reportFailure = { errors += it },
            activeSiblings = { SiblingSnapshot.ok(listOf(childData)) },
        ).process(summary.packageName, AppSettings()) { summaryData }

        assertTrue("unexpected pipeline exceptions: $errors", errors.isEmpty())
        val rows = transactions.observeAll().first()
        assertEquals("摘要自身不入账，它的子通知记一笔", 1, rows.size)
        assertEquals("27.50", rows.single().amount.toPlainString())
    }

    @Test
    fun groupSummaryWithItsOwnAmountKeepsTheExistingBehaviour() = runBlocking {
        val now = System.currentTimeMillis()
        val summary = sbn(now, id = 2001) {
            setContentTitle("微信支付")
            setContentText("[11条]微信支付: 已支付¥9.00")
            setGroup("grp-1")
            setGroupSummary(true)
        }
        val child = sbn(now + 500, id = 2002) {
            setContentTitle("微信支付")
            setContentText("微信支付: 已支付¥27.50")
            setGroup("grp-1")
        }

        val children = NotificationExtractor.extract(child)
        NotificationProcessor(
            record = { n, k, c, p -> logs.record(n, k, c, p) },
            save = transactions::save,
            savePending = transactions::savePending,
            event = { title, detail, _ -> logs.recordSystemEvent(title, detail) },
            reportFailure = { errors += it },
            activeSiblings = { SiblingSnapshot.ok(listOf(children)) },
        ).process(summary.packageName, AppSettings()) { NotificationExtractor.extract(summary) }

        val rows = transactions.observeAll().first()
        // 摘要自带金额时按摘要记——这条路径升级前就是对的，不能被新逻辑改掉。
        assertEquals(1, rows.size)
        assertEquals("9.00", rows.single().amount.toPlainString())
    }

    @Test
    fun groupSummaryWithoutMatchingChildrenAccountsNothing() = runBlocking {
        val now = System.currentTimeMillis()
        val summary = sbn(now, id = 3001) {
            setContentTitle("微信支付")
            setContentText("[3条] 微信支付")
            setGroup("grp-1")
            setGroupSummary(true)
        }
        val other = sbn(now + 500, id = 3002) {
            setContentTitle("微信支付")
            setContentText("微信支付: 已支付¥27.50")
            setGroup("grp-OTHER")
        }

        val others = NotificationExtractor.extract(other)
        NotificationProcessor(
            record = { n, k, c, p -> logs.record(n, k, c, p) },
            save = transactions::save,
            savePending = transactions::savePending,
            event = { title, detail, _ -> logs.recordSystemEvent(title, detail) },
            reportFailure = { errors += it },
            activeSiblings = { SiblingSnapshot.ok(listOf(others)) },
        ).process(summary.packageName, AppSettings()) { NotificationExtractor.extract(summary) }

        // 不同组 = 不是同一笔。宁可漏账，也不要把别的交易的金额安到这笔上。
        assertTrue("不同组的子通知绝不能被采用", transactions.observeAll().first().isEmpty())
    }

    // ── 去重：既不重复记，也不误吞真实消费 ──────────────────────

    @Test
    fun anExpandedChildAndItsOwnPostingProduceOnlyOneBill() = runBlocking {
        val now = System.currentTimeMillis()
        val summary = sbn(now, id = 4001) {
            setContentTitle("微信支付")
            setContentText("[3条] 微信支付")
            setGroup("grp-1")
            setGroupSummary(true)
        }
        val child = sbn(now + 500, id = 4002) {
            setContentTitle("微信支付")
            setContentText("微信支付: 已支付¥27.50")
            setGroup("grp-1")
        }
        val childData = NotificationExtractor.extract(child)

        // 先由摘要展开记一笔
        NotificationProcessor(
            record = { n, k, c, p -> logs.record(n, k, c, p) },
            save = transactions::save,
            savePending = transactions::savePending,
            event = { title, detail, _ -> logs.recordSystemEvent(title, detail) },
            reportFailure = { errors += it },
            activeSiblings = { SiblingSnapshot.ok(listOf(childData)) },
        ).process(summary.packageName, AppSettings()) { NotificationExtractor.extract(summary) }
        // 子通知自己随后也被投递一次
        processor().process(child.packageName, AppSettings()) { NotificationExtractor.extract(child) }

        assertTrue("unexpected pipeline exceptions: $errors", errors.isEmpty())
        // 展开用的是子通知自己的身份字段算指纹，所以第二次会被唯一索引挡住，
        // 不需要额外的「这条子通知是不是已经记过」簿记。
        assertEquals(1, transactions.observeAll().first().size)
    }

    @Test
    fun twoIdenticalPaymentsThirtySecondsApartAreBothRecorded() = runBlocking {
        // 用户明确反对的做法：「X 秒内同来源同金额 = 同一笔」。
        // 连买两杯 ¥9.00 的奶茶是两笔真实消费，吞掉一笔比多记一笔更难被发现。
        val now = System.currentTimeMillis()
        val first = sbn(now, id = 5001) {
            setContentTitle("微信支付")
            setContentText("微信支付: 已支付¥9.00")
        }
        val second = sbn(now + 30_000, id = 5002) {
            setContentTitle("微信支付")
            setContentText("微信支付: 已支付¥9.00")
        }

        processor().process(first.packageName, AppSettings()) { NotificationExtractor.extract(first) }
        processor().process(second.packageName, AppSettings()) { NotificationExtractor.extract(second) }

        val rows = transactions.observeAll().first()
        assertEquals("两笔真实消费必须都记下来", 2, rows.size)
        assertEquals(listOf("9.00", "9.00"), rows.map { it.amount.toPlainString() })
    }

    @Test
    fun aSameContentNotificationWithANewPostTimeStillCountsAsANewBill() = runBlocking {
        // 指纹含 postTime，所以「同一条通知被重新投递」与「又发生了一笔一模一样的消费」
        // 目前无法区分——这是已知限制（真机样本才能确认微信是否会更新同一条通知）。
        // 这里锁住的是**当前选择的取舍**：宁可多记一笔让用户删，也不静默吞掉真实消费。
        val now = System.currentTimeMillis()
        val first = sbn(now, id = 6001) {
            setContentTitle("微信支付")
            setContentText("微信支付: 已支付¥9.00")
        }
        val again = sbn(now + 1_000, id = 6001) {
            setContentTitle("微信支付")
            setContentText("微信支付: 已支付¥9.00")
        }

        processor().process(first.packageName, AppSettings()) { NotificationExtractor.extract(first) }
        processor().process(again.packageName, AppSettings()) { NotificationExtractor.extract(again) }

        assertEquals(2, transactions.observeAll().first().size)
    }

    // ── 支付宝噪声：既不生成账单，也不生成待确认（真机截图样本） ──────────

    private fun alipay(text: String, id: Int) = sbn(
        System.currentTimeMillis(),
        id = id,
        packageName = "com.eg.android.AlipayGphone",
    ) {
        setContentTitle("支付宝")
        setContentText(text)
    }

    private suspend fun runAlipay(posted: StatusBarNotification) {
        processor().process(posted.packageName, AppSettings()) { NotificationExtractor.extract(posted) }
    }

    @Test
    fun alipayPromoAndSpendingReminderReachNeitherBillsNorPending() = runBlocking {
        // 截图里那两条通知走完整管线 + 真实 Room：推广与历史提醒都不该留下任何记录。
        runAlipay(alipay("点餐用上，还能省一笔", id = 7001))
        runAlipay(alipay("昨日银行卡有支出，点此去查明细", id = 7002))

        assertTrue("推广与历史提醒不得生成正式账单", transactions.observeAll().first().isEmpty())
        assertTrue("更不得生成待确认——那是让用户去补一个不存在的金额", transactions.observePending().first().isEmpty())
        assertTrue("pipeline 不该抛异常: $errors", errors.isEmpty())
    }

    @Test
    fun alipayCompletedAutoPayStillBecomesABill() = runBlocking {
        // 保护面：真机验证过的免密/自动扣款模板照旧入账，并且带出商户。
        runAlipay(alipay("你在湖南云数信息科技有限公司有一笔3.50元的免密/自动扣款支付，点此查看详情。", id = 7100))

        val bills = transactions.observeAll().first()
        assertEquals(1, bills.size)
        assertEquals("3.50", bills.single().amount.toPlainString())
        assertEquals("湖南云数信息科技有限公司", bills.single().merchant)
        assertTrue(transactions.observePending().first().isEmpty())
    }

    // ── 本轮样本：火车票类支出与红包权益（完整管线 + 真实 Room） ──

    @Test
    fun alipayExpenseClaimsReachTheBillsWithTheAmountInsideTheSentence() = runBlocking {
        // 截图转录样本 1/2：句式内部金额即交易金额，两个推广金额都不得参与选择。
        runAlipay(alipay("你有一笔43.00元的支出，点此查看详情。", id = 7201))
        runAlipay(alipay("你有一笔50.95元的支出，点此查看详情。", id = 7202))
        runAlipay(alipay("你有一笔12.70元的支出，领最高2.7元满5元提现", id = 7203))

        val bills = transactions.observeAll().first()
        assertEquals(3, bills.size)
        assertEquals(
            setOf("43.00", "50.95", "12.70"),
            bills.map { it.amount.toPlainString() }.toSet(),
        )
        assertTrue("没有商户只是少一个字段，不该变成待确认", transactions.observePending().first().isEmpty())
    }

    @Test
    fun anExpiringRedPacketBenefitReachesNeitherBillsNorPending() = runBlocking {
        // 「红包」不是收到钱的证据：权益提醒既不入账，也不该让用户去补一笔不存在的金额。
        runAlipay(alipay("你有淘宝闪购5元红包今晚失效", id = 7301))

        assertTrue("红包权益提醒不得生成账单", transactions.observeAll().first().isEmpty())
        assertTrue("更不得进待确认", transactions.observePending().first().isEmpty())
    }

    @Test
    fun theVerifiedAutoPaySampleStillCarriesItsMerchantThroughThePipeline() = runBlocking {
        // 真机样本回归：新增的句式与权益规则都不能动到这一条。
        runAlipay(
            alipay("你在湖南云数信息科技有限公司有一笔3.50元的免密/自动扣款支付，点此查看详情。", id = 7401),
        )

        val bill = transactions.observeAll().first().single()
        assertEquals("3.50", bill.amount.toPlainString())
        assertEquals("湖南云数信息科技有限公司", bill.merchant)
    }

    // ── 合成边界用例：「到账 / 已领取」的宾语是权益而不是钱 ──
    //
    // **来源说明：以下是合成边界输入，不是真实通知样本。** 真机是否推送这种写法未经验证；
    // 这里锁住的是「权益到账不等于资金到账」这条规则在**完整管线 + 真实 Room** 上的表现：
    // 既不写 transactions，也不写 pending_transactions。

    @Test
    fun aCouponArrivalReachesNeitherBillsNorPendingThroughThePipeline() = runBlocking {
        listOf(
            "已到账5元优惠券，今晚失效",
            "你已领取5元红包，今晚失效",
            "5元代金券已到账，记得使用",
        ).forEachIndexed { index, text -> runAlipay(alipay(text, id = 7500 + index)) }

        assertTrue("权益到账不得生成账单", transactions.observeAll().first().isEmpty())
        assertTrue("更不得进待确认——那不是一笔等用户补金额的交易", transactions.observePending().first().isEmpty())
        assertTrue("pipeline 不该抛异常: $errors", errors.isEmpty())
    }

    @Test
    fun theExistingBenefitAndNoiseSamplesStillReachNeitherTable() = runBlocking {
        // 回归：既有的权益提醒与三类噪声样本，行为保持不变。
        listOf(
            "你有淘宝闪购5元红包今晚失效",
            "59元/年起，保意外、医疗、重疾，全方位守护",
            "昨日银行卡有支出，点此去查明细",
            "点餐用上，还能省一笔",
        ).forEachIndexed { index, text -> runAlipay(alipay(text, id = 7600 + index)) }

        assertTrue(transactions.observeAll().first().isEmpty())
        assertTrue(transactions.observePending().first().isEmpty())
        assertTrue("pipeline 不该抛异常: $errors", errors.isEmpty())
    }

    @Test
    fun realCashArrivalAndExpenseClaimsStillBookThroughThePipeline() = runBlocking {
        // 保护面：真实现金到账与正常付款必须继续入账——权益规则不得把它们一起挡掉。
        runAlipay(alipay("支付宝到账 ¥50.00", id = 7701))
        runAlipay(alipay("你有一笔43.00元的支出，点此查看详情。", id = 7702))
        runAlipay(alipay("你有一笔50.95元的支出，点此查看详情。", id = 7703))
        runAlipay(alipay("你有一笔12.70元的支出，领最高2.7元满5元提现", id = 7704))

        val bills = transactions.observeAll().first()
        assertEquals(4, bills.size)
        assertEquals(
            setOf("50.00", "43.00", "50.95", "12.70"),
            bills.map { it.amount.toPlainString() }.toSet(),
        )
        assertTrue("保护面不该产生待确认", transactions.observePending().first().isEmpty())
        assertTrue("pipeline 不该抛异常: $errors", errors.isEmpty())
    }
}
