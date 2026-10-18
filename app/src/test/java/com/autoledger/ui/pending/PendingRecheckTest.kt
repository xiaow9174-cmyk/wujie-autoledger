package com.autoledger.ui.pending

import com.autoledger.data.local.CategoryRuleDao
import com.autoledger.data.local.CategoryRuleEntity
import com.autoledger.data.local.PendingTransactionDao
import com.autoledger.data.local.PendingTransactionEntity
import com.autoledger.data.local.TransactionDao
import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.TimeBucket
import com.autoledger.data.model.TransactionType
import com.autoledger.data.repository.PendingConfirmOutcome
import com.autoledger.data.repository.TransactionRepository
import com.autoledger.notification.AlipayParser
import java.math.BigDecimal
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「重新识别未处理项」。
 *
 * 锁三件事：
 * 1. 识别**只读**——重复点不产生新数据，也不回写待确认行；
 * 2. 结果分四组，且**没原文就不猜**；
 * 3. 入账前的重复保护——同源同额同时间窗已有正式账单时不再入一笔。
 *
 * 样本全部来自真机截图转录（见 `samples/` 与 `AlipayParserTest`）：
 * 解析器换版本会先在这里翻红，而不是在用户已经看过的旧待确认上翻车。
 */
class PendingRecheckTest {

    private val sampleTime = 1_790_064_000_000L
    private val alipay = AlipayParser.PACKAGE

    private var nextId = 1L

    private fun pending(
        raw: String,
        amount: BigDecimal? = null,
        source: String = alipay,
        occurredAt: Long = sampleTime,
        reason: String = "旧解析器没能完整读出这条通知",
        parserId: String = "alipay",
        parserVersion: Int = 1,
    ): PendingTransactionEntity {
        val id = nextId++
        return PendingTransactionEntity(
            id = id,
            fingerprint = "fp-pending-$id",
            amount = amount,
            transactionType = null,
            merchant = null,
            occurredAt = occurredAt,
            reason = reason,
            parserId = parserId,
            parserVersion = parserVersion,
            sourcePackage = source,
            sourceNotificationKey = "0|$source|1|null|10000",
            sourceNotificationId = 1,
            rawNotificationText = raw,
            createdAt = occurredAt,
        )
    }

    // ─────────────────────── 重新识别（纯计算） ───────────────────────

    @Test
    fun theOldExpenseClaimIsReparsedToTheVerifiedAmount() {
        // 旧解析器把这条真实付款记成了「金额未读出」；v4 的句式白名单能读出 12.70。
        val suggestion = PendingRecheck.compute(
            listOf(pending(raw = "你有一笔12.70元的支出，领最高2.7元满5元提现")),
        ).single()

        assertEquals(RecheckGroup.CAN_BOOK, suggestion.group)
        assertEquals(BigDecimal("12.70"), suggestion.amount)
        assertEquals(TransactionType.EXPENSE, suggestion.transactionType)
    }

    @Test
    fun adsAndSummariesTheNewParserRejectsAreGroupedAsIgnorable() {
        listOf(
            // 59 元保险报价：旧逻辑按「唯一金额」进了待确认。
            "59元/年起，保意外、医疗、重疾，全方位守护",
            "点餐用上，还能省一笔",
            "昨日银行卡有支出，点此去查明细",
        ).forEach { raw ->
            val suggestion = PendingRecheck.compute(listOf(pending(raw))).single()
            assertEquals("「$raw」", RecheckGroup.SHOULD_IGNORE, suggestion.group)
            assertTrue("给用户看的必须有原因", suggestion.reason.isNotBlank())
        }
    }

    @Test
    fun benefitArrivalsTheNewParserRejectsAreGroupedAsIgnorable() {
        // v5：旧解析器把「到账 / 已领取」当成钱到手的证据，于是这两条进了待确认。
        // 重新识别走的是**当前**解析器，「权益到账」这一判定与单条通知、聚合子通知同一份规则。
        //
        // 合成边界输入，不是真实通知样本。
        listOf(
            "已到账5元优惠券，今晚失效",
            "你已领取5元红包，今晚失效",
        ).forEach { raw ->
            val suggestion = PendingRecheck.compute(listOf(pending(raw))).single()
            assertEquals("「$raw」", RecheckGroup.SHOULD_IGNORE, suggestion.group)
            assertTrue("给用户看的必须有原因", suggestion.reason.isNotBlank())
            assertNull("权益提醒不该给出一个金额让用户去确认", suggestion.amount)
        }
    }

    @Test
    fun somethingTheParserStillCannotJudgeStaysUnclear() {
        // 有金额、有对方，但没有完成态证据：现在的解析器同样判不了，不能硬塞进前两组。
        val suggestion = PendingRecheck.compute(listOf(pending(raw = "转账给张三 ¥88.00"))).single()

        assertEquals(RecheckGroup.STILL_UNCLEAR, suggestion.group)
        assertTrue(suggestion.reason.isNotBlank())
    }

    @Test
    fun aPendingWithoutRawTextIsNeverGuessed() {
        // 没有原文就没有可判的材料：不拿 reason / parserId 之类的二手信息反推「大概是什么账」。
        val suggestion = PendingRecheck.compute(listOf(pending(raw = ""))).single()

        assertEquals(RecheckGroup.NO_RAW_TEXT, suggestion.group)
        assertNull(suggestion.amount)
        assertNull(suggestion.transactionType)
        assertTrue(suggestion.reason.isNotBlank())
    }

    @Test
    fun aStoredAmountRidesAlongSoTheUiCanSayItWillNotBeReplaced() {
        // 这行曾被填过 9.00（增强识别或用户手填）。识别结果 12.70 与它并排展示，
        // 界面据此标明「识别结果不会自动替换」——数据不带上 storedAmount 就无从谈起。
        val suggestion = PendingRecheck.compute(
            listOf(
                pending(
                    raw = "你有一笔12.70元的支出，领最高2.7元满5元提现",
                    amount = BigDecimal("9.00"),
                ),
            ),
        ).single()

        assertEquals(RecheckGroup.CAN_BOOK, suggestion.group)
        assertEquals(BigDecimal("12.70"), suggestion.amount)
        assertEquals(BigDecimal("9.00"), suggestion.storedAmount)
    }

    // ─────────────────────── 仓库：确认 / 忽略 / 重复保护 ───────────────────────

    private val storedBills = mutableListOf<TransactionEntity>()
    private val storedPending = mutableListOf<PendingTransactionEntity>()
    private val storedRules = mutableListOf<CategoryRuleEntity>()

    private val fakeTransactionDao = object : TransactionDao {
        override suspend fun insert(entity: TransactionEntity): Long {
            if (storedBills.any { it.fingerprint == entity.fingerprint }) return -1L
            storedBills += entity.copy(id = storedBills.size + 1L)
            return storedBills.size.toLong()
        }

        override fun observeAll(): Flow<List<TransactionEntity>> = flowOf(storedBills.toList())

        override suspend fun findById(id: Long): TransactionEntity? =
            storedBills.firstOrNull { it.id == id }

        override suspend fun listInRange(start: Long, end: Long): List<TransactionEntity> =
            storedBills.filter { it.occurredAt >= start && it.occurredAt < end }

        override suspend fun listBySourceInRange(source: String, from: Long, to: Long): List<TransactionEntity> =
            storedBills.filter { it.sourcePackage == source && it.occurredAt in from..to }
                .sortedBy { it.occurredAt }

        override suspend fun amountsByTypeInRange(
            start: Long,
            end: Long,
            type: TransactionType,
        ): List<String> =
            storedBills.filter { it.occurredAt >= start && it.occurredAt < end && it.transactionType == type }
                .map { it.amount.toPlainString() }

        override suspend fun suggestCategory(id: Long, category: Category, origin: String) {
            replaceBill(id) { it.copy(category = category, categoryOrigin = origin, userConfirmed = false) }
        }

        override suspend fun updateCategory(id: Long, category: Category?, userConfirmed: Boolean) {
            replaceBill(id) { it.copy(category = category, userConfirmed = userConfirmed) }
        }

        override suspend fun updateCategoryWithCustom(
            id: Long,
            category: Category?,
            customCategoryId: Long?,
            userConfirmed: Boolean,
        ) {
            replaceBill(id) {
                it.copy(category = category, customCategoryId = customCategoryId, userConfirmed = userConfirmed)
            }
        }

        override suspend fun updateDetails(
            id: Long,
            amount: BigDecimal,
            merchant: String?,
            merchantEditedByUser: Boolean,
        ) {
            replaceBill(id) {
                it.copy(amount = amount, merchant = merchant, merchantEditedByUser = merchantEditedByUser)
            }
        }

        override suspend fun delete(id: Long) {
            storedBills.removeAll { it.id == id }
        }

        private fun replaceBill(id: Long, change: (TransactionEntity) -> TransactionEntity) {
            val index = storedBills.indexOfFirst { it.id == id }
            if (index >= 0) storedBills[index] = change(storedBills[index])
        }
    }

    private val fakeRuleDao = object : CategoryRuleDao {
        override fun observeAll(): Flow<List<CategoryRuleEntity>> = flowOf(storedRules.toList())
        override suspend fun all(): List<CategoryRuleEntity> = storedRules.toList()

        override suspend fun upsert(rule: CategoryRuleEntity): Long {
            storedRules.removeAll { it.amountText == rule.amountText && it.timeBucket == rule.timeBucket }
            storedRules += rule
            return rule.id
        }

        override suspend fun delete(amountText: String, timeBucket: TimeBucket) {
            storedRules.removeAll { it.amountText == amountText && it.timeBucket == timeBucket }
        }
    }

    private val fakePendingDao = object : PendingTransactionDao {
        override suspend fun insert(entity: PendingTransactionEntity): Long {
            if (storedPending.any { it.fingerprint == entity.fingerprint }) return -1L
            storedPending += entity
            return entity.id
        }

        override fun observeAll(): Flow<List<PendingTransactionEntity>> = flowOf(storedPending.toList())

        override suspend fun findById(id: Long): PendingTransactionEntity? =
            storedPending.firstOrNull { it.id == id }

        override suspend fun delete(id: Long) {
            storedPending.removeAll { it.id == id }
        }

        override suspend fun fillMerchantIfEmpty(id: Long, merchant: String): Int {
            val index = storedPending.indexOfFirst { it.id == id && it.merchant.isNullOrEmpty() }
            if (index < 0) return 0
            storedPending[index] = storedPending[index].copy(merchant = merchant)
            return 1
        }

        override suspend fun updateAmount(id: Long, amount: BigDecimal, reason: String) {
            val index = storedPending.indexOfFirst { it.id == id }
            if (index >= 0) storedPending[index] = storedPending[index].copy(amount = amount, reason = reason)
        }

        override suspend fun clearAll() {
            storedPending.clear()
        }

        override fun observeCount(): Flow<Int> = flowOf(storedPending.size)

        override suspend fun findByKey(key: String): PendingTransactionEntity? =
            storedPending.firstOrNull { it.sourceNotificationKey == key }

        override suspend fun pageBackedPending(source: String): List<PendingTransactionEntity> =
            storedPending.filter { it.parserId == "accessibility" && it.sourcePackage == source }
    }

    private val repository =
        TransactionRepository(fakeTransactionDao, fakeRuleDao, fakePendingDao)

    private fun bill(
        amount: String,
        occurredAt: Long,
        source: String = alipay,
        fingerprint: String = "bill-$amount-$occurredAt",
    ) = TransactionEntity(
        amount = BigDecimal(amount),
        transactionType = TransactionType.EXPENSE,
        merchant = null,
        occurredAt = occurredAt,
        sourcePackage = source,
        sourceNotificationKey = "0|$source|9|null|90000",
        sourceNotificationId = 9,
        rawNotificationText = "账单里已有的一笔",
        category = null,
        userConfirmed = false,
        fingerprint = fingerprint,
        createdAt = occurredAt,
    )

    @Test
    fun recheckingTwiceProducesTheSameSuggestionsAndWritesNothing() = runBlocking {
        val rows = listOf(
            pending(raw = "你有一笔12.70元的支出，领最高2.7元满5元提现"),
            pending(raw = "59元/年起，保意外、医疗、重疾，全方位守护", amount = BigDecimal("59.00")),
        )
        rows.forEach { fakePendingDao.insert(it) }
        val pendingBefore = storedPending.toList()

        val first = PendingRecheck.compute(pendingBefore)
        val second = PendingRecheck.compute(pendingBefore)

        assertEquals("识别是纯计算，重复执行结果一致", first, second)
        assertEquals("识别不回写待确认行", pendingBefore, storedPending)
        assertTrue("识别不产生账单", storedBills.isEmpty())
        assertEquals(2, storedPending.size)
    }

    @Test
    fun aTwinAlreadyInTheLedgerBlocksBookingTheSameThingTwice() = runBlocking {
        // 同一笔钱已经以别的身份（导入 / 手动补录 / 另一条通知）进过账单：
        // 指纹不同，confirmPending 里的唯一索引拦不住，必须在确认前先查。
        fakeTransactionDao.insert(bill(amount = "12.70", occurredAt = sampleTime))
        val row = pending(raw = "你有一笔12.70元的支出，领最高2.7元满5元提现")
        fakePendingDao.insert(row)

        assertEquals(RecheckGroup.CAN_BOOK, PendingRecheck.compute(listOf(row)).single().group)

        val outcome = repository.confirmPendingIfNew(row.id, "12.70", TransactionType.EXPENSE, "")

        assertEquals(PendingConfirmOutcome.ALREADY_IN_LEDGER, outcome)
        assertEquals("不得再入一笔", 1, storedBills.size)
        assertEquals("待确认保留，由用户自行决定忽略", 1, storedPending.size)
    }

    @Test
    fun theSameNotificationAlreadyBookedCleansUpItsOwnPending() = runBlocking {
        // 同一条通知此前已经记过账（解析器修好后重投递成功）：待确认与账单指纹相同，
        // 确认时要走既有路径把这条多余待确认清掉，而不是留一条永远点不动的死行。
        val row = pending(raw = "你有一笔12.70元的支出，领最高2.7元满5元提现")
        fakeTransactionDao.insert(bill(amount = "12.70", occurredAt = sampleTime, fingerprint = row.fingerprint))
        fakePendingDao.insert(row)

        val outcome = repository.confirmPendingIfNew(row.id, "12.70", TransactionType.EXPENSE, "")

        assertEquals(PendingConfirmOutcome.ALREADY_IN_LEDGER, outcome)
        assertEquals("不得再入一笔", 1, storedBills.size)
        assertTrue("同一条通知的多余待确认要清掉", storedPending.isEmpty())
    }

    @Test
    fun aTwinFromAnotherTimeDoesNotBlockConfirming() = runBlocking {
        // 保护只认「同一时刻的同一笔」：一小时前的另一笔同额消费不能把这次确认拦死。
        fakeTransactionDao.insert(bill(amount = "12.70", occurredAt = sampleTime - 60 * 60_000L))
        val row = pending(raw = "你有一笔12.70元的支出，领最高2.7元满5元提现")
        fakePendingDao.insert(row)

        val outcome = repository.confirmPendingIfNew(row.id, "12.70", TransactionType.EXPENSE, "")

        assertEquals(PendingConfirmOutcome.BOOKED, outcome)
        assertEquals(2, storedBills.size)
        assertTrue(storedPending.isEmpty())
    }

    @Test
    fun anOppositeDirectionBillNeverBlocksConfirmingATransfer() = runBlocking {
        fakeTransactionDao.insert(
            bill(amount = "12.70", occurredAt = sampleTime).copy(transactionType = TransactionType.EXPENSE),
        )
        val row = pending(
            raw = "[转账] 已被接收",
            amount = BigDecimal("12.70"),
        ).copy(transactionType = TransactionType.TRANSFER)
        fakePendingDao.insert(row)

        val outcome = repository.confirmPendingIfNew(row.id, "12.70", TransactionType.TRANSFER, "张三")

        assertEquals(PendingConfirmOutcome.BOOKED, outcome)
        assertEquals(2, storedBills.size)
        assertEquals(TransactionType.TRANSFER, storedBills.last().transactionType)
    }

    @Test
    fun confirmingAndIgnoringStillWork() = runBlocking {
        val toBook = pending(raw = "你有一笔12.70元的支出，领最高2.7元满5元提现")
        fakePendingDao.insert(toBook)

        assertEquals(
            PendingConfirmOutcome.BOOKED,
            repository.confirmPendingIfNew(toBook.id, "12.70", TransactionType.EXPENSE, ""),
        )
        assertEquals(BigDecimal("12.70"), storedBills.single().amount)
        assertTrue("确认入账后待确认要清掉", storedPending.isEmpty())

        val toIgnore = pending(raw = "点餐用上，还能省一笔")
        fakePendingDao.insert(toIgnore)

        repository.ignorePending(toIgnore.id)
        assertTrue("忽略后待确认要清掉", storedPending.isEmpty())
        assertEquals("忽略不产生账单", 1, storedBills.size)
    }

    @Test
    fun thePlainConfirmActionUsedByTheOriginalCardStillWorks() = runBlocking {
        // 原卡片的「确认入账 / 忽略」走的是另一条路径（没有重复检查），
        // 加保护不能顺手改掉它的行为——这条是它的回归。
        val row = pending(raw = "您的付款已完成")
        fakePendingDao.insert(row)

        assertTrue(repository.confirmPending(row.id, "9.90", TransactionType.EXPENSE, "测试商户"))

        assertEquals(1, storedBills.size)
        assertEquals(BigDecimal("9.90"), storedBills.single().amount)
        assertTrue(storedPending.isEmpty())
    }

    @Test
    fun confirmingWithAnIllegalAmountChangesNothing() = runBlocking {
        val row = pending(raw = "你有一笔12.70元的支出，领最高2.7元满5元提现")
        fakePendingDao.insert(row)

        try {
            repository.confirmPendingIfNew(row.id, "1.234", TransactionType.EXPENSE, "")
            org.junit.Assert.fail("非法金额必须被拒绝")
        } catch (_: IllegalArgumentException) {
        }

        assertEquals("校验失败不能动数据", 1, storedPending.size)
        assertTrue(storedBills.isEmpty())
    }
}
