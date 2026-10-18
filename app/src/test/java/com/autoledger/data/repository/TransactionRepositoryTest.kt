package com.autoledger.data.repository

import com.autoledger.capture.MerchantEvidenceStore
import com.autoledger.data.local.CategoryRuleDao
import com.autoledger.data.local.CategoryLearningCount
import com.autoledger.data.local.CategoryLearningDao
import com.autoledger.data.local.CategoryLearningEventEntity
import com.autoledger.data.local.PendingTransactionDao
import com.autoledger.data.local.PendingTransactionEntity
import com.autoledger.data.local.CategoryRuleEntity
import com.autoledger.data.local.TransactionDao
import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.NotificationData
import com.autoledger.data.model.TimeBucket
import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.model.TransactionType
import com.autoledger.notification.NotificationNormalizer
import com.autoledger.notification.ParseConfidence
import com.autoledger.notification.ParseResult
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 仓库层测试。Room 的 DAO 本身在 JVM 上跑不了，这里用假 DAO 模拟唯一索引与更新的行为，
 * 验证映射、去重、分类建议与规则学习——真正的建表和迁移由模拟器上的升级测试覆盖。
 */
class TransactionRepositoryTest {

    private val saved = mutableListOf<TransactionEntity>()
    private val rules = mutableListOf<CategoryRuleEntity>()

    private val fakeTransactionDao = object : TransactionDao {
        override suspend fun insert(entity: TransactionEntity): Long {
            if (saved.any { it.fingerprint == entity.fingerprint }) return -1L
            saved += entity.copy(id = saved.size + 1L)
            return saved.size.toLong()
        }

        override fun observeAll(): Flow<List<TransactionEntity>> = flowOf(saved.toList())

        override suspend fun delete(id: Long) { saved.removeAll { it.id == id } }
        override suspend fun updateDetails(
            id: Long,
            amount: BigDecimal,
            merchant: String?,
            merchantEditedByUser: Boolean,
        ) {
            val index = saved.indexOfFirst { it.id == id }
            if (index >= 0) {
                saved[index] = saved[index].copy(
                    amount = amount,
                    merchant = merchant,
                    merchantEditedByUser = merchantEditedByUser,
                )
            }
        }
        override suspend fun findById(id: Long): TransactionEntity? =
            saved.firstOrNull { it.id == id }

        override suspend fun updateCategory(
            id: Long,
            category: Category?,
            userConfirmed: Boolean,
        ) {
            applyCategory(id, category, null, userConfirmed)
        }

        override suspend fun updateCategoryWithCustom(
            id: Long, category: Category?, customCategoryId: Long?, userConfirmed: Boolean,
        ) {
            applyCategory(id, category, customCategoryId, userConfirmed)
        }

        override suspend fun suggestCategory(id: Long, category: Category, origin: String) {
            val index = saved.indexOfFirst { it.id == id }
            if (index >= 0) {
                saved[index] = saved[index].copy(category = category, categoryOrigin = origin, userConfirmed = false)
            }
        }

        private fun applyCategory(id: Long, category: Category?, customCategoryId: Long?, userConfirmed: Boolean) {
            val index = saved.indexOfFirst { it.id == id }
            if (index >= 0) {
                // 两列都要改：只改分类列会让桩子和真 DAO 行为不一致，测试通过也不代表线上正确。
                saved[index] = saved[index].copy(
                    category = category,
                    customCategoryId = customCategoryId,
                    userConfirmed = userConfirmed,
                    categoryOrigin = "USER",
                )
            }
        }

        override suspend fun listInRange(start: Long, end: Long): List<TransactionEntity> =
            saved.filter { it.occurredAt >= start && it.occurredAt < end }

        override suspend fun listBySourceInRange(source: String, from: Long, to: Long): List<TransactionEntity> =
            saved.filter { it.sourcePackage == source && it.occurredAt in from..to }.sortedBy { it.occurredAt }

        override suspend fun amountsByTypeInRange(
            start: Long,
            end: Long,
            type: TransactionType,
        ): List<String> =
            saved.filter { it.occurredAt >= start && it.occurredAt < end && it.transactionType == type }
                .map { it.amount.toPlainString() }
    }

    private val fakeRuleDao = object : CategoryRuleDao {
        override fun observeAll(): Flow<List<CategoryRuleEntity>> = flowOf(rules.toList())
        override suspend fun all(): List<CategoryRuleEntity> = rules.toList()

        override suspend fun upsert(rule: CategoryRuleEntity): Long {
            rules.removeAll { it.amountText == rule.amountText && it.timeBucket == rule.timeBucket }
            rules += rule
            return rule.id
        }

        override suspend fun delete(amountText: String, timeBucket: TimeBucket) {
            rules.removeAll { it.amountText == amountText && it.timeBucket == timeBucket }
        }
    }

    private val pending = mutableListOf<PendingTransactionEntity>()

    private val fakePendingDao = object : PendingTransactionDao {
        override suspend fun insert(entity: PendingTransactionEntity): Long {
            if (pending.any { it.fingerprint == entity.fingerprint }) return -1L
            pending += entity.copy(id = pending.size + 1L)
            return pending.size.toLong()
        }

        override fun observeAll(): Flow<List<PendingTransactionEntity>> = flowOf(pending.toList())

        override suspend fun findById(id: Long): PendingTransactionEntity? =
            pending.firstOrNull { it.id == id }

        override suspend fun delete(id: Long) { pending.removeAll { it.id == id } }

        override suspend fun fillMerchantIfEmpty(id: Long, merchant: String): Int {
            val index = pending.indexOfFirst { it.id == id && it.merchant.isNullOrEmpty() }
            if (index < 0) return 0
            pending[index] = pending[index].copy(merchant = merchant)
            return 1
        }

        override suspend fun updateAmount(id: Long, amount: java.math.BigDecimal, reason: String) {
            val index = pending.indexOfFirst { it.id == id }
            if (index >= 0) pending[index] = pending[index].copy(amount = amount, reason = reason)
        }

        override suspend fun clearAll() { pending.clear() }

        override fun observeCount(): Flow<Int> = flowOf(pending.size)

        override suspend fun findByKey(key: String): PendingTransactionEntity? =
            pending.firstOrNull { it.sourceNotificationKey == key }

        override suspend fun pageBackedPending(source: String): List<PendingTransactionEntity> =
            pending.filter { it.parserId == "accessibility" && it.sourcePackage == source }
    }

    private val repository =
        TransactionRepository(fakeTransactionDao, fakeRuleDao, fakePendingDao)

    // ─────────────────────── 分类学习（用户习惯） ───────────────────────

    private val learningEvents = linkedMapOf<Long, CategoryLearningEventEntity>()
    private var learningSwitch = true

    private val fakeLearningDao = object : CategoryLearningDao {
        override suspend fun find(transactionId: Long): CategoryLearningEventEntity? = learningEvents[transactionId]

        override suspend fun update(
            transactionId: Long, merchant: String, direction: TransactionType,
            category: Category, source: String, now: Long,
        ): Int {
            val existing = learningEvents[transactionId] ?: return 0
            learningEvents[transactionId] = existing.copy(
                merchantNormalized = merchant, direction = direction,
                category = category, evidenceSource = source, updatedAt = now,
            )
            return 1
        }

        override suspend fun insert(row: CategoryLearningEventEntity): Long {
            if (learningEvents.containsKey(row.transactionId)) return -1L
            learningEvents[row.transactionId] = row.copy(id = learningEvents.size + 1L)
            return row.id
        }

        override suspend fun delete(transactionId: Long) {
            learningEvents.remove(transactionId)
        }

        override suspend fun deleteMerchant(merchant: String): Int {
            val removed = learningEvents.count { it.value.merchantNormalized == merchant }
            learningEvents.entries.removeAll { it.value.merchantNormalized == merchant }
            return removed
        }

        override suspend fun clear(): Int {
            val removed = learningEvents.size
            learningEvents.clear()
            return removed
        }

        override suspend fun counts(): List<CategoryLearningCount> = learningEvents.values
            .groupBy { Triple(it.merchantNormalized, it.direction, it.category) }
            .map { (key, rows) -> CategoryLearningCount(key.first, key.second, key.third, rows.size) }

        override suspend fun all(): List<CategoryLearningEventEntity> = learningEvents.values.toList()

        override suspend fun total(): Int = learningEvents.size

        override suspend fun transactionIds(): List<Long> = learningEvents.keys.toList()
    }

    private val learningRepository = TransactionRepository(
        fakeTransactionDao, fakeRuleDao, fakePendingDao,
        learningDao = fakeLearningDao,
        learningEnabled = { learningSwitch },
    )

    /**
     * 用户把一笔新账单改成某个分类，返回账单 id。
     *
     * 金额自动递增：通知入账的指纹含金额，金额相同会被唯一索引当成重复投递直接丢掉，
     * 那就造不出第二笔账，也造不出第二条证据。
     */
    private var classifySequence = 0
    private var saveSequence = 0

    private suspend fun classify(merchant: String, category: Category, amount: String? = null): Long {
        val row = saveNew(merchant, amount ?: "${100 + classifySequence++}.00")
        learningRepository.setCategory(row.id, category)
        return row.id
    }

    /** 存一笔新的通知账单并返回它。金额递增的理由同 [classify]。 */
    private suspend fun saveNew(merchant: String?, amount: String? = null): TransactionEntity {
        learningRepository.save(parsed(amount ?: "${500 + saveSequence++}.00", merchant = merchant), source())
        return saved.last()
    }

    @Test
    fun aSingleMerchantChoiceIsRememberedButNotYetAutoApplied() = runBlocking {
        // 第一次：系统没把握，用户自己选了餐饮。
        val id = classify("望京小馆", Category.FOOD)
        assertEquals("望京小馆", learningEvents.getValue(id).merchantNormalized)
        assertEquals(Category.FOOD, learningEvents.getValue(id).category)

        // 只有一次证据，下一笔**不该**自作主张——否则系统凭一次点击就开始替他做决定。
        saveNew("望京小馆")
        assertNull(saved.last().category)
    }

    @Test
    fun twoChoicesAreStillNotEnoughButThreeAre() = runBlocking {
        classify("望京小馆", Category.FOOD)
        classify("望京小馆", Category.FOOD)
        saveNew("望京小馆")
        assertNull("两次证据还不够稳", saved.last().category)

        classify("望京小馆", Category.FOOD)
        saveNew("望京小馆")
        val auto = saved.last()
        assertEquals(Category.FOOD, auto.category)
        assertEquals("LEARNED", auto.categoryOrigin)
        assertFalse("沿用习惯仍是推测，不是用户确认过这一笔", auto.userConfirmed)
    }

    @Test
    fun conflictingChoicesStopTheAutoApplication() = runBlocking {
        // 用户自己在这个商户上摇摆：餐饮 6 次、购物 4 次。系统必须意识到这是不稳定的，
        // 而不是挑多数决继续自动分类。
        repeat(6) { classify("美团", Category.FOOD) }
        repeat(4) { classify("美团", Category.SHOPPING) }
        saveNew("美团")

        // 关键词表把「美团」判为餐饮，但那是系统猜测，不是用户习惯——习惯不稳定时
        // 只能退回猜测层，绝不能冒充「用户习惯」。
        val row = saved.last()
        assertTrue(row.categoryOrigin != "LEARNED")
    }

    @Test
    fun editingTheSameTransactionRepeatedlyLeavesASingleEvidence() = runBlocking {
        learningRepository.save(parsed("19.90", merchant = "望京小馆"), source())
        val id = saved.single().id
        repeat(10) { round ->
            learningRepository.setCategory(id, if (round % 2 == 0) Category.FOOD else Category.SHOPPING)
        }
        assertEquals("同一笔账改十次仍然只有一条证据", 1, learningEvents.size)
        assertEquals(Category.SHOPPING, learningEvents.getValue(id).category)
    }

    @Test
    fun learningKeyIsNormalizedAcrossSpacingAndBrackets() = runBlocking {
        classify("望京小馆（分店）", Category.FOOD)
        assertEquals(setOf("望京小馆分店"), learningEvents.values.map { it.merchantNormalized }.toSet())

        classify("望京小馆 分店", Category.FOOD)
        classify("望京小馆-分店", Category.FOOD)
        assertEquals("三种写法必须归到同一个键，否则学了等于没学", 1, learningEvents.values.map { it.merchantNormalized }.toSet().size)
    }

    @Test
    fun expenseAndIncomeHabitsAreLearnedSeparately() = runBlocking {
        repeat(3) { classify("张三", Category.ENTERTAINMENT) }
        saveNew("张三")
        assertEquals(Category.ENTERTAINMENT, saved.last().category)

        // 收入方向没有证据 → 不得套用支出学到的习惯，也不跑支出启发式。
        val income = ParseResult.Success(
            parserId = "bank", parserVersion = 1, reason = "测试构造",
            amount = BigDecimal("3000.00"), transactionType = TransactionType.INCOME,
            merchant = "张三", occurredAt = EVENING, confidence = ParseConfidence.MEDIUM,
        )
        learningRepository.save(income, source())
        assertNull(saved.last().category)
    }

    @Test
    fun learningDoesNotRewriteHistoryAlreadyInTheLedger() = runBlocking {
        learningRepository.save(parsed("19.90", merchant = "望京小馆"), source())
        val firstId = saved.single().id
        repeat(3) { classify("望京小馆", Category.FOOD) }

        // 学到习惯之后，新来的那笔自动归餐饮；先前那笔**保持原样**——
        // 新结论让历史记录集体改分类不是「学习」，是篡改。
        saveNew("望京小馆")
        assertEquals(Category.FOOD, saved.last().category)
        assertNull(saved.first { it.id == firstId }.category)
    }

    @Test
    fun deletingATransactionAlsoDropsItsEvidence() = runBlocking {
        val id = classify("望京小馆", Category.FOOD)
        classify("望京小馆", Category.FOOD)
        classify("望京小馆", Category.FOOD)
        saveNew("望京小馆")
        assertEquals(Category.FOOD, saved.last().category)

        // 用户删掉一笔录错的账，那笔的错误分类不该继续以「他常用这个分类」的名义生效。
        learningRepository.delete(id)
        assertEquals(2, learningEvents.size)
        saveNew("望京小馆")
        assertNull(saved.last().category)
    }

    @Test
    fun learningIsSkippedWhenThereIsNoMerchantToLearnFrom() = runBlocking {
        // 微信支付通知没有商户——没有键就没法学，不能凭空造一条。
        learningRepository.save(parsed("9.00"), source())
        learningRepository.setCategory(saved.single().id, Category.FOOD)

        assertTrue("没有商户就不该产生证据", learningEvents.isEmpty())
    }

    @Test
    fun platformNameIsNotAMerchantToLearnFrom() = runBlocking {
        // 微信通知的标题就是「微信支付」。把它当商户，用户对每一笔微信支出的选择都会
        // 记到同一个键上，攒出的不是任何一家店的习惯。
        repeat(5) { classify("微信支付", Category.FOOD) }
        assertTrue("支付渠道不是交易对方", learningEvents.isEmpty())
    }

    @Test
    fun platformPrefixIsStrippedSoTheRealMerchantIsLearned() = runBlocking {
        repeat(3) { classify("支付宝-瑞幸咖啡", Category.FOOD) }
        assertEquals(
            setOf("瑞幸咖啡"),
            learningEvents.values.map { it.merchantNormalized }.toSet(),
        )
    }

    @Test
    fun choosingACustomCategoryDoesNotBecomeLearningEvidence() = runBlocking {
        // 选自定义分类时 category 列只能是兜底的「其他」。若照常写证据，系统会认为
        // 用户反复把账归到「其他」，下一次自动分类就照着这个假结论走——
        // 用一个根本不成立的结论去污染学习，比不学更糟。
        learningRepository.save(parsed("19.90", merchant = "望京小馆"), source())
        val row = saved.single()

        learningRepository.setCategory(row.id, Category.OTHER, learn = false, customCategoryId = 42)

        val stored = saved.single()
        assertEquals(42L, stored.customCategoryId)
        assertEquals(Category.OTHER, stored.category)
        assertTrue("自定义分类不产生学习证据", learningEvents.isEmpty())
    }

    @Test
    fun changingFromBuiltInToCustomCategoryRemovesOldLearningEvidence() = runBlocking {
        learningRepository.save(parsed("19.90", merchant = "望京小馆"), source())
        val row = saved.single()
        learningRepository.setCategory(row.id, Category.FOOD)
        assertEquals(1, learningEvents.size)

        learningRepository.setCategory(row.id, Category.OTHER, customCategoryId = 42)

        assertTrue("改为自定义分类后不能继续保留旧的内置分类证据", learningEvents.isEmpty())
    }

    @Test
    fun clearingCategoryAlsoClearsTheCustomReference() = runBlocking {
        learningRepository.save(parsed("19.90", merchant = "望京小馆"), source())
        val row = saved.single()
        learningRepository.setCategory(row.id, Category.OTHER, learn = false, customCategoryId = 7)

        learningRepository.clearCategory(row.id)

        val stored = saved.single()
        assertNull("自定义 id 必须一起清，否则下次显示还是会找到那个分类", stored.customCategoryId)
        assertNull(stored.category)
        assertFalse(stored.userConfirmed)
    }

    @Test
    fun clearingCategoryRemovesOldLearningEvidence() = runBlocking {
        learningRepository.save(parsed("19.90", merchant = "望京小馆"), source())
        val row = saved.single()
        learningRepository.setCategory(row.id, Category.FOOD)
        assertEquals(1, learningEvents.size)

        learningRepository.clearCategory(row.id)

        assertTrue("清空分类后旧证据不能继续影响未来自动分类", learningEvents.isEmpty())
    }

    @Test
    fun automaticSuggestionsNeverBecomeEvidence() = runBlocking {
        // 系统自己判出餐饮，用户从头到尾没碰过 → 一条证据都不该有。
        // 否则一次误判会被自己当成事实，下一轮更确信，错误自我强化。
        repeat(10) { learningRepository.save(parsed("19.90", merchant = "美团"), source()) }
        assertTrue("自动结果不能训练自己", learningEvents.isEmpty())
    }

    @Test
    fun turningLearningOffStopsBothLearningAndApplyingIt() = runBlocking {
        repeat(3) { classify("望京小馆", Category.FOOD) }
        saveNew("望京小馆")
        assertEquals(Category.FOOD, saved.last().category)

        // 关闭开关：既不再记录新证据，也不再套用已有结论——
        // 只关写入却继续套用，用户会以为关掉了，实际系统还在按他的历史自动分类。
        learningSwitch = false
        val before = learningEvents.size
        saveNew("望京小馆")
        assertNull(saved.last().category)
        classify("望京小馆", Category.SHOPPING)
        assertEquals(before, learningEvents.size)

        // 重新打开立刻恢复，不需要用户重新教一遍。
        learningSwitch = true
        saveNew("望京小馆")
        assertEquals(Category.FOOD, saved.last().category)
    }

    @Test
    fun savesCandidateWithSourceInformation() = runBlocking {
        val outcome = repository.save(parsed(amount = "9.00"), source())

        assertEquals(SaveOutcome.SAVED, outcome)
        val row = saved.single()
        assertEquals(BigDecimal("9.00"), row.amount)
        assertNull(row.merchant)
        assertEquals(EVENING, row.occurredAt)
        assertEquals("com.tencent.mm", row.sourcePackage)
        assertEquals(NOTIFICATION_KEY, row.sourceNotificationKey)
        assertEquals(NOTIFICATION_ID, row.sourceNotificationId)
        assertEquals(SAMPLE_TEXT, row.rawNotificationText)
    }

    @Test
    fun ignoresTheSameNotificationDeliveredTwice() = runBlocking {
        assertEquals(SaveOutcome.SAVED, repository.save(parsed(amount = "9.00"), source()))
        assertEquals(SaveOutcome.DUPLICATE, repository.save(parsed(amount = "9.00"), source()))

        assertEquals(1, saved.size)
    }

    @Test
    fun keepsTwoPaymentsThatShareTheSameNotificationSlot() = runBlocking {
        // 微信可能复用同一个 notification key 与 id 来更新原通知。两笔金额不同、时间不同的
        // 支付必须各记一笔，不能被去重吃掉。
        repository.save(
            parsed(amount = "0.01", postTime = EVENING),
            source(postTime = EVENING),
        )
        repository.save(
            parsed(amount = "0.02", postTime = EVENING + 60_000),
            source(postTime = EVENING + 60_000),
        )

        assertEquals(2, saved.size)
        assertEquals(listOf(BigDecimal("0.01"), BigDecimal("0.02")), saved.map { it.amount })
    }

    @Test
    fun aNoonPaymentWithoutAnyMerchantStaysUncategorized() = runBlocking {
        // 案例 1：金额小 + 中午，曾经会被自动判成餐饮/交通。
        // 金额不足以支撑分类结论，现在必须落未分类，等用户补一次。
        repository.save(parsed(amount = "22.00", postTime = NOON), source(postTime = NOON))

        val row = saved.single()
        assertNull(row.category)
        assertEquals("NONE", row.categoryOrigin)
    }

    @Test
    fun learnsARuleFromAUserChoice() = runBlocking {
        repository.save(parsed(amount = "9.00"), source())
        val id = saved.single().id

        repository.setCategory(id, Category.SHOPPING, learn = true)

        assertEquals(Category.SHOPPING, saved.single().category)
        assertTrue(saved.single().userConfirmed)
        assertEquals(1, rules.size)
        assertEquals("9.00", rules.single().amountText)
    }

    @Test
    fun appliesALearnedRuleToTheNextMatchingPayment() = runBlocking {
        // 先让用户教一次：晚上 9.00 是购物
        repository.save(parsed(amount = "9.00"), source())
        repository.setCategory(saved.single().id, Category.SHOPPING, learn = true)

        // 下一笔同样的金额与时段，应当直接命中规则且视为已确认
        repository.save(
            parsed(amount = "9.00", postTime = EVENING + 1),
            source(postTime = EVENING + 1),
        )

        val latest = saved.last()
        assertEquals(Category.SHOPPING, latest.category)
        assertFalse("规则命中仍然需要逐笔确认", latest.userConfirmed)
        assertEquals("RULE", latest.categoryOrigin)
    }

    @Test
    fun ruleWinsOverHeuristic() = runBlocking {
        // 中午 22 元启发式会猜餐饮，但用户教过它是购物
        repository.save(parsed(amount = "22.00", postTime = NOON), source(postTime = NOON))
        repository.setCategory(saved.single().id, Category.SHOPPING, learn = true)

        repository.save(
            parsed(amount = "22.00", postTime = NOON + 1),
            source(postTime = NOON + 1),
        )

        assertEquals(Category.SHOPPING, saved.last().category)
    }

    @Test
    fun clearingCategoryTeachesNothing() = runBlocking {
        repository.save(parsed(amount = "22.00", postTime = NOON), source(postTime = NOON))
        val id = saved.single().id

        repository.clearCategory(id)

        assertNull(saved.single().category)
        assertFalse(saved.single().userConfirmed)
        assertTrue("撤销不是一条「以后都这样」的指引，不该产生规则", rules.isEmpty())
    }

    @Test
    fun confirmCategoryKeepsTheCategoryAndLearns() = runBlocking {
        // 建议来自关键词（商户名里写了瑞幸），不再依赖已删除的金额启发式。
        repository.save(parsed("22.00", merchant = "瑞幸咖啡"), source())
        val id = saved.single().id
        assertEquals(Category.FOOD, saved.single().category)

        repository.confirmCategory(id, learn = true)

        assertEquals(Category.FOOD, saved.single().category)
        assertTrue(saved.single().userConfirmed)
        assertEquals(1, rules.size)
    }

    @Test
    fun defaultChoiceAndConfirmationDoNotLearn() = runBlocking {
        repository.save(parsed("22.00", merchant = "瑞幸咖啡"), source())
        repository.confirmCategory(saved.single().id)
        assertTrue(saved.single().confirmedByUser)
        assertTrue(rules.isEmpty())
        repository.setCategory(saved.single().id, Category.SHOPPING)
        assertTrue(rules.isEmpty())
    }

    @Test
    fun deletingRuleLeavesHistoryButStopsMatching() = runBlocking {
        repository.save(parsed("9.00"), source())
        repository.setCategory(saved.single().id, Category.SHOPPING, learn = true)
        repository.deleteRule(rules.single())
        assertTrue(saved.single().confirmedByUser)
        repository.save(parsed("9.00", postTime = EVENING + 1), source(EVENING + 1))
        assertNull(saved.last().category)
    }

    @Test
    fun editingAmountClearsGuessAndPreservesNotificationIdentity() = runBlocking {
        repository.save(parsed("22.00", postTime = NOON), source(NOON))
        val before = saved.single()
        repository.editDetails(before.id, "0.10", " 店铺 ")
        val after = saved.single()
        assertEquals(BigDecimal("0.10"), after.amount)
        assertEquals("店铺", after.merchant)
        assertNull(after.category)
        assertEquals(before.fingerprint, after.fingerprint)
        assertEquals(before.rawNotificationText, after.rawNotificationText)
        assertEquals(SaveOutcome.DUPLICATE, repository.save(parsed("22.00", postTime = NOON), source(NOON)))
    }

    @Test
    fun editingConfirmedBillPreservesCategoryAndRules() = runBlocking {
        repository.save(parsed("9.00"), source())
        repository.setCategory(saved.single().id, Category.SHOPPING, learn = true)
        repository.editDetails(saved.single().id, "10", "")
        assertTrue(saved.single().confirmedByUser)
        assertNull(saved.single().merchant)
        assertEquals("9.00", rules.single().amountText)
        repository.delete(saved.single().id)
        assertTrue(saved.isEmpty())
        assertEquals(1, rules.size)
    }

    @Test
    fun invalidMoneyIsRejectedWithoutChangingBill() = runBlocking {
        repository.save(parsed("9.00"), source())
        val before = saved.single()
        listOf("0", "-1", "1.234", "1e2", "NaN", "", "1,000").forEach { input ->
            try { repository.editDetails(before.id, input, "bad"); org.junit.Assert.fail(input) }
            catch (_: IllegalArgumentException) { }
        }
        assertEquals(before, saved.single())
    }

    // ─────────────────────── 商户字段的所有权 ───────────────────────

    @Test
    fun clearingTheMerchantBlocksLaterAutoFill() = runBlocking {
        // 商户为空有两种含义：「还没人补过」和「用户就是要它空着」。只看 IS NULL 分不开，
        // 于是清空之后一次自动补全就会把用户刚做的决定无声推翻。
        repository.save(parsed("22.00", merchant = "遇见小面", postTime = NOON), source(NOON))
        val id = saved.single().id

        repository.editDetails(id, "22.00", "")

        assertNull(saved.single().merchant)
        assertTrue("清空也是一个需要记住的动作", saved.single().merchantEditedByUser)
        assertFalse("被清空过的商户位不许再被自动填回去", repository.fillMerchant(id, "遇见小面"))
        assertNull(saved.single().merchant)
    }

    @Test
    fun editingOnlyTheAmountLeavesTheMerchantOpenForAutoFill() = runBlocking {
        // 改动金额时商户位原样提交（空对空），那不是「动过商户」——
        // 否则用户每改一次金额就顺手把自动补商户关掉了，而他从没表达过这个意思。
        repository.save(parsed("22.00", postTime = NOON), source(NOON))
        val id = saved.single().id

        repository.editDetails(id, "21.00", "")

        assertFalse(saved.single().merchantEditedByUser)
        assertTrue(repository.fillMerchant(id, "遇见小面"))
        assertEquals("遇见小面", saved.single().merchant)
    }

    @Test
    fun aManuallyTypedMerchantIsNeverOverwritten() = runBlocking {
        val id = repository.saveManual(
            BigDecimal("12.00"), TransactionType.EXPENSE, EVENING, "麦当劳", null, null,
        )

        assertTrue(saved.single().merchantEditedByUser)
        assertFalse(repository.fillMerchant(id, "别的商户"))
        assertEquals("麦当劳", saved.single().merchant)
    }

    @Test
    fun aMerchantTypedWhileConfirmingAPendingIsProtectedAndABlankOneIsNot() = runBlocking {
        repository.savePending(review(), source())
        repository.confirmPending(pending.single().id, "12.34", TransactionType.EXPENSE, "测试商户")
        assertTrue("用户自己写的交易对象就是明确选择", saved.single().merchantEditedByUser)

        repository.savePending(review(postTime = NOON + 1), source(NOON + 1))
        repository.confirmPending(pending.last().id, "9.00", TransactionType.EXPENSE, "")
        assertFalse("留空表示还没定，增强识别仍可补", saved.last().merchantEditedByUser)
    }

    // ─────────────── 顺序 B：页面先到、通知后到 ───────────────

    private val evidenceStore = MerchantEvidenceStore()
    private val pageDiagnosticLog = mutableListOf<String>()

    private val evidenceRepository = TransactionRepository(
        fakeTransactionDao, fakeRuleDao, fakePendingDao,
        merchantEvidence = evidenceStore,
        onPageDiagnostic = { title, _ -> pageDiagnosticLog += title },
    )

    private fun pageEvidence(
        merchant: String = "麦当劳",
        amount: String = "24.90",
        source: String = "com.tencent.mm",
        type: TransactionType = TransactionType.EXPENSE,
    ) = MerchantEvidenceStore.Evidence(
        sourcePackage = source,
        amount = BigDecimal(amount),
        merchant = merchant,
        occurredAt = EVENING,
        observedAt = System.currentTimeMillis(),
        transactionType = type,
    )

    @Test
    fun aBillClaimsTheMerchantEvidenceThatArrivedBeforeIt() = runBlocking {
        // 顺序 B 的全部意义：页面先到的那一刻还没有账单可补，证据留到账单入库时才被认领。
        evidenceStore.record(pageEvidence())

        evidenceRepository.save(parsed("24.90", postTime = EVENING), source(EVENING))

        val row = saved.single()
        assertEquals("麦当劳", row.merchant)
        assertEquals("补到商户后要能用上：麦当劳 → 餐饮", Category.FOOD, row.category)
        assertFalse("自动补全的结果仍是推测，不能伪装成用户确认", row.userConfirmed)
        assertTrue("补全成功要留一条诊断", pageDiagnosticLog.isNotEmpty())
        assertEquals("认领即消费，不能留给下一笔", 0, evidenceStore.size())
    }

    @Test
    fun evidenceForAnotherAmountStaysUntilItsOwnBillArrives() = runBlocking {
        evidenceStore.record(pageEvidence(amount = "24.90"))

        evidenceRepository.save(parsed("9.00", postTime = EVENING), source(EVENING))
        assertNull("金额对不上就不是同一笔", saved.single().merchant)
        assertEquals(1, evidenceStore.size())

        evidenceRepository.save(parsed("24.90", postTime = EVENING + 1), source(EVENING + 1))
        assertEquals("麦当劳", saved.last().merchant)
        assertEquals(0, evidenceStore.size())
    }

    @Test
    fun anIncomeBillDoesNotConsumeTheExpenseEvidence() = runBlocking {
        evidenceStore.record(pageEvidence())

        evidenceRepository.save(
            parsed("24.90", postTime = EVENING).copy(transactionType = TransactionType.INCOME),
            source(EVENING),
        )

        assertNull(saved.single().merchant)
        assertEquals("方向不同，证据要留给真正的支出那一笔", 1, evidenceStore.size())
    }

    @Test
    fun aDuplicateNotificationNeitherConsumesEvidenceNorFillsAnything() = runBlocking {
        evidenceStore.record(pageEvidence())

        evidenceRepository.save(parsed("24.90", postTime = EVENING), source(EVENING))
        assertEquals("麦当劳", saved.single().merchant)

        // 同一条通知重投：账单被唯一索引挡住，也不该有任何副作用。
        evidenceStore.record(pageEvidence(merchant = "别的商户"))
        assertEquals(SaveOutcome.DUPLICATE, evidenceRepository.save(parsed("24.90", postTime = EVENING), source(EVENING)))
        assertEquals("麦当劳", saved.single().merchant)
        assertEquals(1, evidenceStore.size())
    }

    private fun parsed(
        amount: String,
        postTime: Long = EVENING,
        merchant: String? = null,
    ) = ParseResult.Success(
        parserId = "wechat",
        parserVersion = 1,
        reason = "测试构造",
        amount = BigDecimal(amount),
        transactionType = TransactionType.EXPENSE,
        merchant = merchant,
        occurredAt = postTime,
        confidence = ParseConfidence.HIGH,
    )

    private fun source(
        postTime: Long = EVENING,
        packageName: String = "com.tencent.mm",
        text: String = SAMPLE_TEXT,
        /** 通知身份。默认值让老用例不用改；需要「同额不同通知」时显式给不同的 key。 */
        key: String = NOTIFICATION_KEY,
    ): NormalizedNotification = NotificationNormalizer.normalize(rawSource(postTime, packageName, text, key))

    private fun rawSource(
        postTime: Long = EVENING,
        packageName: String = "com.tencent.mm",
        text: String = SAMPLE_TEXT,
        key: String = NOTIFICATION_KEY,
    ) = NotificationData(
        packageName = packageName,
        notificationKey = key,
        notificationId = NOTIFICATION_ID,
        postTime = postTime,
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
    )

    // ─────────────────────────── 待确认 ───────────────────────────

    private fun review(
        amount: BigDecimal? = BigDecimal("9.00"),
        reason: String = "测试原因",
        postTime: Long = EVENING,
    ) = ParseResult.NeedsReview(
        parserId = "wechat",
        parserVersion = 1,
        reason = reason,
        amount = amount,
        transactionType = if (amount == null) null else TransactionType.EXPENSE,
        merchant = null,
        occurredAt = postTime,
        confidence = ParseConfidence.LOW,
    )

    @Test
    fun needsReviewGoesToPendingInsteadOfTheBillsList() = runBlocking {
        repository.savePending(review(), source())

        assertEquals(1, pending.size)
        assertTrue("待确认不能进正式账单", saved.isEmpty())
        assertEquals("测试原因", pending.single().reason)
    }

    @Test
    fun theSameNotificationDoesNotProduceTwoPendingEntries() = runBlocking {
        assertTrue(repository.savePending(review(), source()))
        assertFalse("同一条通知不该重复打扰用户", repository.savePending(review(), source()))

        assertEquals(1, pending.size)
    }

    @Test
    fun pendingKeepsAmountNullRatherThanGuessing() = runBlocking {
        // 金额读不出来时不能填一个猜测值——用户会以为系统读到了。
        repository.savePending(review(amount = null), source())
        assertNull(pending.single().amount)
    }

    @Test
    fun confirmingAPendingCreatesABillAndRemovesThePending() = runBlocking {
        repository.savePending(review(), source())
        val id = pending.single().id

        assertTrue(repository.confirmPending(id, "12.34", TransactionType.EXPENSE, "测试商户"))

        assertEquals("待确认项必须被清掉", 0, pending.size)
        assertEquals(1, saved.size)
        assertEquals(BigDecimal("12.34"), saved.single().amount)
        assertEquals("测试商户", saved.single().merchant)
        assertEquals(TransactionType.EXPENSE, saved.single().transactionType)
    }

    @Test
    fun completedTransferNotificationAndPageBecomeAFormalTransfer() = runBlocking {
        val notificationTime = EVENING
        val pageTime = EVENING - 5_000L
        val transferReview = review(
            amount = null,
            reason = "微信好友转账：通知没有金额",
            postTime = notificationTime,
        ).copy(
            transactionType = TransactionType.TRANSFER,
            merchant = "张三",
        )
        assertTrue(
            repository.savePending(
                transferReview,
                source(
                    postTime = notificationTime,
                    text = "[转账] 张三已收钱",
                    key = "transfer-notification-key",
                ),
            ),
        )

        val outcome = repository.completeTransferPendingFromPage(
            id = pending.single().id,
            amount = BigDecimal("0.10"),
            counterparty = "张三",
            occurredAt = pageTime,
        )

        assertEquals(SaveOutcome.SAVED, outcome)
        assertTrue("两份证据合并后待确认项应被消费", pending.isEmpty())
        assertEquals(1, saved.size)
        assertEquals(BigDecimal("0.10"), saved.single().amount)
        assertEquals(TransactionType.TRANSFER, saved.single().transactionType)
        assertEquals("张三", saved.single().merchant)
        assertEquals("应采用详情页上的真实转账时间", pageTime, saved.single().occurredAt)
    }

    @Test
    fun confirmingReusesThePendingFingerprintSoTheNotificationCannotBeRecordedTwice() = runBlocking {
        repository.savePending(review(), source())
        val fingerprint = pending.single().fingerprint

        repository.confirmPending(pending.single().id, "9.00", TransactionType.EXPENSE, "")

        assertEquals(fingerprint, saved.single().fingerprint)
    }

    @Test
    fun confirmingWithAChosenCategoryCountsAsUserConfirmation() = runBlocking {
        repository.savePending(review(), source())

        repository.confirmPending(
            pending.single().id, "9.00", TransactionType.EXPENSE, "", category = Category.SHOPPING,
        )

        assertEquals(Category.SHOPPING, saved.single().category)
        assertTrue(saved.single().userConfirmed)
        assertEquals("USER", saved.single().categoryOrigin)
    }

    @Test
    fun confirmingWithoutAChoiceKeepsTheSuggestionAsASuggestion() = runBlocking {
        repository.savePending(review(), source())

        repository.confirmPending(pending.single().id, "22.00", TransactionType.EXPENSE, "")

        assertFalse("没选分类就不算用户确认", saved.single().userConfirmed)
        assertTrue(saved.single().categoryOrigin != "USER")
    }

    @Test
    fun confirmingOnlyLearnsWhenExplicitlyAsked() = runBlocking {
        repository.savePending(review(), source())
        repository.confirmPending(
            pending.single().id, "9.00", TransactionType.EXPENSE, "", category = Category.SHOPPING,
        )
        assertTrue("没勾选学习就不该写规则", rules.isEmpty())
    }

    @Test
    fun confirmingValidatesTheAmountThroughBigDecimal() = runBlocking {
        repository.savePending(review(), source())
        val id = pending.single().id
        listOf("0", "-1", "1.234", "1e2", "NaN", "", "1,000").forEach { input ->
            try {
                repository.confirmPending(id, input, TransactionType.EXPENSE, "")
                org.junit.Assert.fail(input)
            } catch (_: IllegalArgumentException) {
            }
        }
        assertEquals("校验失败不能动待确认项", 1, pending.size)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun ignoringAPendingRemovesItWithoutCreatingABill() = runBlocking {
        repository.savePending(review(), source())
        repository.ignorePending(pending.single().id)

        assertEquals(0, pending.size)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun nonExpenseTypesAreSavedUncategorized() = runBlocking {
        // 汇总已按类型分开，自动链路里的收入不再需要拒绝。但分类建议只对支出算——
        // 内置启发式是从支出场景总结的，套到收入上就是瞎猜。
        val income = ParseResult.Success(
            parserId = "wechat",
            parserVersion = 1,
            reason = "测试构造",
            amount = BigDecimal("9.00"),
            transactionType = TransactionType.INCOME,
            merchant = null,
            occurredAt = EVENING,
            confidence = ParseConfidence.HIGH,
        )
        assertEquals(SaveOutcome.SAVED, repository.save(income, source()))
        val row = saved.single()
        assertEquals(TransactionType.INCOME, row.transactionType)
        assertEquals(null, row.category)
        assertFalse("没有建议就没有任何推测可言", row.userConfirmed)
    }

    @Test
    fun manualEntriesAreUserConfirmedFactsWithUniqueFingerprints() = runBlocking {
        // 两笔一模一样的手动账是两笔真实消费，绝不能被指纹唯一索引吞掉一笔。
        val first = repository.saveManual(
            amount = BigDecimal("12.00"), type = TransactionType.EXPENSE,
            occurredAt = NOON, merchant = "早餐店", note = "包子", category = Category.FOOD,
        )
        val second = repository.saveManual(
            amount = BigDecimal("12.00"), type = TransactionType.EXPENSE,
            occurredAt = NOON, merchant = "早餐店", note = "包子", category = Category.FOOD,
        )

        assertEquals(2, saved.size)
        assertTrue("手动账的指纹必须彼此不同", first != second)
        saved.forEach { row ->
            assertTrue("手动输入 = 用户确认事实", row.userConfirmed)
            assertEquals("USER", row.categoryOrigin)
            assertEquals(TransactionRepository.MANUAL_SOURCE, row.sourcePackage)
            assertEquals("12.00", row.amount.toPlainString())
            assertEquals("包子", row.note)
            assertEquals(null, row.relatedTransactionId)
        }
    }

    @Test
    fun manualTransferKeepsCounterpartyAndHasNoCategoryGuess() = runBlocking {
        repository.saveManual(
            amount = BigDecimal("0.01"), type = TransactionType.TRANSFER,
            occurredAt = NOON, merchant = "王俊", note = null, category = null,
        )

        val row = saved.single()
        assertEquals(TransactionType.TRANSFER, row.transactionType)
        assertEquals("王俊", row.merchant)
        assertEquals(null, row.category)
        assertEquals("NONE", row.categoryOrigin)
        assertTrue(row.userConfirmed)
    }

    @Test
    fun manualEntriesRejectNonPositiveAmounts() = runBlocking {
        listOf(BigDecimal("0"), BigDecimal("-1")).forEach { amount ->
            try {
                repository.saveManual(amount, TransactionType.EXPENSE, NOON, null, null, null)
                org.junit.Assert.fail(amount.toPlainString())
            } catch (_: IllegalArgumentException) {
            }
        }
        assertTrue(saved.isEmpty())
    }

    @Test
    fun expenseWritesInvokeTheBudgetHookWithTheRightContext() = runBlocking {
        // 统一业务入口的验证：手动、待确认转正、通知三条路径都要经过同一个钩子，收入不经过。
        val hookCalls = mutableListOf<Pair<SaveContext, BigDecimal>>()
        val hookRepository = TransactionRepository(
            fakeTransactionDao, fakeRuleDao, fakePendingDao,
            onExpenseSaved = { context, amount -> hookCalls += context to amount },
        )

        hookRepository.saveManual(BigDecimal("9.00"), TransactionType.EXPENSE, NOON, null, null, null)
        hookRepository.saveManual(BigDecimal("9.00"), TransactionType.INCOME, NOON, null, null, null)

        hookRepository.savePending(review(), source())
        hookRepository.confirmPending(pending.single().id, "5.00", TransactionType.EXPENSE, "")

        assertEquals(
            listOf(SaveContext.MANUAL_TRANSACTION, SaveContext.CONFIRMED_PENDING),
            hookCalls.map { it.first },
        )
        assertEquals(BigDecimal("5.00"), hookCalls.last().second)
    }

    // ─────────────────────── 自动归类规则（最高优先级） ───────────────────────

    private val autoRules = mutableListOf<com.autoledger.data.local.AutoCategoryRuleEntity>()

    private val fakeAutoRuleDao = object : com.autoledger.data.local.AutoCategoryRuleDao {
        override fun observeAll(): Flow<List<com.autoledger.data.local.AutoCategoryRuleEntity>> =
            flowOf(autoRules.toList())

        override suspend fun all(): List<com.autoledger.data.local.AutoCategoryRuleEntity> = autoRules.toList()

        override suspend fun findById(id: Long): com.autoledger.data.local.AutoCategoryRuleEntity? =
            autoRules.firstOrNull { it.id == id }

        override suspend fun upsert(rule: com.autoledger.data.local.AutoCategoryRuleEntity): Long {
            val index = autoRules.indexOfFirst { it.id == rule.id }
            if (index >= 0) autoRules[index] = rule else autoRules += rule.copy(id = autoRules.size + 1L)
            return rule.id
        }

        override suspend fun delete(id: Long) { autoRules.removeAll { it.id == id } }

        override suspend fun setEnabled(id: Long, enabled: Boolean, now: Long) {
            val index = autoRules.indexOfFirst { it.id == id }
            if (index >= 0) autoRules[index] = autoRules[index].copy(enabled = enabled, updatedAt = now)
        }
    }

    private val ruleAwareRepository = TransactionRepository(
        fakeTransactionDao, fakeRuleDao, fakePendingDao,
        learningDao = fakeLearningDao,
        autoRuleDao = fakeAutoRuleDao,
    )

    private fun autoRule(
        value: String,
        category: Category,
        field: com.autoledger.data.model.MatchField = com.autoledger.data.model.MatchField.SOURCE,
        direction: com.autoledger.data.model.RuleDirection = com.autoledger.data.model.RuleDirection.ANY,
    ) = com.autoledger.data.local.AutoCategoryRuleEntity(
        id = 1L,
        name = "$value → ${category.label}",
        matchField = field,
        matchType = com.autoledger.data.model.MatchType.CONTAINS,
        matchValue = value,
        transactionDirection = direction,
        targetCategory = category,
        enabled = true,
        priority = com.autoledger.data.local.AutoCategoryRuleEntity.DEFAULT_PRIORITY,
        createdAt = 1L,
        updatedAt = 1L,
    )

    @Test
    fun autoCategoryRuleCategorizesAMatchingNotificationTextOnSave() = runBlocking {
        // 需求里的那条例子：交易文本包含「暨南大学」→ 归到某个分类，命中即采用。
        autoRules += autoRule(
            "暨南大学",
            Category.UTILITIES,
            field = com.autoledger.data.model.MatchField.TEXT,
        )

        ruleAwareRepository.save(
            parsed("12.50"),
            source(packageName = "com.icbc", text = "您尾号1234账户消费 暨南大学校园卡 12.50元"),
        )

        val row = saved.single()
        assertEquals(Category.UTILITIES, row.category)
        assertEquals("AUTO_RULE", row.categoryOrigin)
        assertFalse("规则给出的分类仍是推测，要用户确认过才算已确认", row.userConfirmed)
    }

    @Test
    fun autoCategoryRuleCanMatchTheNotificationSourcePackage() = runBlocking {
        // 「来源」在本项目里就是通知包名——和交易文本是两个字段，不能互相顶替。
        autoRules += autoRule("icbc", Category.HOUSING, field = com.autoledger.data.model.MatchField.SOURCE)

        ruleAwareRepository.save(parsed("12.50"), source(packageName = "com.icbc", text = "无关键词"))

        assertEquals(Category.HOUSING, saved.single().category)
    }

    @Test
    fun autoCategoryRuleBeatsLearnedHabitAndKeywords() = runBlocking {
        // 用户在这个商户上养成了习惯（旅游），关键词表说是餐饮——两层都被规则顶掉，
        // 因为规则是用户**主动、明确**写下的一句话，不能被推断出来的东西覆盖。
        repeat(3) { classify("瑞幸咖啡", Category.TRAVEL) }
        ruleAwareRepository.save(parsed("19.90", merchant = "瑞幸咖啡"), source())
        assertEquals(Category.TRAVEL, saved.last().category)
        assertEquals("LEARNED", saved.last().categoryOrigin)

        autoRules += autoRule("瑞幸", Category.UTILITIES, field = com.autoledger.data.model.MatchField.MERCHANT)
        ruleAwareRepository.save(parsed("21.90", merchant = "瑞幸咖啡"), source())

        assertEquals(Category.UTILITIES, saved.last().category)
        assertEquals("AUTO_RULE", saved.last().categoryOrigin)
    }

    @Test
    fun learnedHabitBeatsTheBuiltInKeywordTable() = runBlocking {
        // 关键词表把「京东」判为购物，但这位用户每次都把它归到数码。
        // 个人习惯比系统通用猜测更懂这个人——否则学了半天也翻不过内置词表。
        repeat(3) { classify("京东", Category.DIGITAL) }
        learningRepository.save(parsed("19.90", merchant = "京东"), source())

        assertEquals(Category.DIGITAL, saved.last().category)
        assertEquals("LEARNED", saved.last().categoryOrigin)
    }

    @Test
    fun autoCategoryRuleIsTheOnlyLayerThatAppliesToIncome() = runBlocking {
        // 收入不跑金额启发式与商户/关键词层，但用户写死的规则必须生效。
        autoRules += autoRule(
            "某公司",
            Category.UTILITIES,
            field = com.autoledger.data.model.MatchField.MERCHANT,
            direction = com.autoledger.data.model.RuleDirection.INCOME,
        )

        val income = ParseResult.Success(
            parserId = "bank", parserVersion = 1, reason = "测试构造",
            amount = BigDecimal("3000.00"), transactionType = TransactionType.INCOME,
            merchant = "某公司", occurredAt = EVENING, confidence = ParseConfidence.MEDIUM,
        )
        ruleAwareRepository.save(income, source())

        assertEquals(Category.UTILITIES, saved.single().category)
        assertEquals("AUTO_RULE", saved.single().categoryOrigin)
    }

    @Test
    fun incomeWithoutAMatchingRuleStaysUnclassified() = runBlocking {
        val income = ParseResult.Success(
            parserId = "bank", parserVersion = 1, reason = "测试构造",
            amount = BigDecimal("3000.00"), transactionType = TransactionType.INCOME,
            merchant = "某公司", occurredAt = EVENING, confidence = ParseConfidence.MEDIUM,
        )
        ruleAwareRepository.save(income, source())

        assertNull(saved.single().category)
        assertEquals("NONE", saved.single().categoryOrigin)
    }

    @Test
    fun aDisabledAutoRuleDoesNotCategorizeAnything() = runBlocking {
        autoRules += autoRule(
            "暨南大学",
            Category.UTILITIES,
            field = com.autoledger.data.model.MatchField.TEXT,
        ).copy(enabled = false)

        ruleAwareRepository.save(parsed("12.50"), source(text = "消费 暨南大学校园卡 12.50元"))

        assertNull(saved.single().category)
    }

    private companion object {
        const val SAMPLE_TEXT = "[11条]微信支付: 已支付¥9.00"
        const val NOTIFICATION_KEY = "0|com.tencent.mm|-656511598|null|10310"
        const val NOTIFICATION_ID = -656511598

        /** 用本地时区构造，避免测试结果随运行机器的时区变化。 */
        fun at(hour: Int): Long = LocalDate.of(2026, 9, 22)
            .atTime(hour, 30)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

        val NOON = at(12)
        val EVENING = at(20)
    }

    // ── 支付详情页补记（页面先到、通知后到都不重复记账） ──

    private fun pagePayment(
        amount: String = "36.80",
        merchant: String? = "麦当劳",
        paymentTime: Long? = EVENING,
        orderId: String? = null,
        rawText: String = "微信支付 -36.80 付款成功",
    ) = com.autoledger.capture.PaymentPageEvidence(
        amount = java.math.BigDecimal(amount),
        merchant = merchant,
        rawText = rawText,
        paymentTimeHint = paymentTime,
        orderId = orderId,
    )

    @Test
    fun aCompletePageWithoutAMatchingBillBecomesAPendingBackfill() = runBlocking {
        val created = repository.savePendingFromPage(pagePayment(), "com.tencent.mm", EVENING)

        assertTrue(created)
        assertEquals(1, pending.size)
        val row = pending.single()
        assertEquals(BigDecimal("36.80"), row.amount)
        assertEquals("麦当劳", row.merchant)
        assertEquals("页面交易时间，不是打开时间", EVENING, row.occurredAt)
        assertEquals(TransactionType.EXPENSE, row.transactionType)
        assertEquals(TransactionRepository.PAGE_PARSER_ID, row.parserId)
        assertTrue("待确认不进账单", saved.isEmpty())
    }

    @Test
    fun reopeningTheSamePageDoesNotCreateASecondBackfill() = runBlocking {
        // 页面重复打开：身份键相同 → 只留一条（重复识别必须幂等）。
        assertTrue(repository.savePendingFromPage(pagePayment(), "com.tencent.mm", EVENING))
        assertFalse(repository.savePendingFromPage(pagePayment(), "com.tencent.mm", EVENING))
        assertTrue("补记还在——没有因为重复打开而被再造一条", repository.hasPageBackedPending("com.tencent.mm", pagePayment().amount, EVENING, com.autoledger.data.repository.PageIdentity.of(pagePayment(), EVENING)))

        assertEquals(1, pending.size)
    }

    @Test
    fun aPageWithoutLabelledTimeNeverBecomesAPending() = runBlocking {
        // 没有标注交易时间就无法确认同一笔；用「打开时间」充数会造出一条错日期的待确认。
        assertFalse(repository.savePendingFromPage(pagePayment(paymentTime = null), "com.tencent.mm", null))
        assertTrue(pending.isEmpty())
    }

    @Test
    fun theNotificationArrivingLaterSupersedesThePageBackfill() = runBlocking {
        // 页面先到 → 生成补记；通知随后到账 → 正式账单入库，补记被收掉，
        // 两条并存会让用户确认出一张重复的账单。
        assertTrue(evidenceRepository.savePendingFromPage(pagePayment(), "com.tencent.mm", EVENING))

        val outcome = evidenceRepository.save(parsed("36.80", merchant = null, postTime = EVENING), source(EVENING))

        assertEquals(SaveOutcome.SAVED, outcome)
        assertEquals("补记被取代", 0, pending.size)
        assertEquals(1, saved.size)
        assertTrue("必须留一条诊断说明为什么少了一条待确认", pageDiagnosticLog.isNotEmpty())
    }

    @Test
    fun oneNotificationNeverDeletesTwoSameAmountPageBackfills() = runBlocking {
        val first = pagePayment(orderId = "ORDER-ONE", paymentTime = EVENING)
        val second = pagePayment(orderId = "ORDER-TWO", paymentTime = EVENING + 20_000L)
        assertTrue(evidenceRepository.savePendingFromPage(first, "com.tencent.mm", first.paymentTimeHint))
        assertTrue(evidenceRepository.savePendingFromPage(second, "com.tencent.mm", second.paymentTimeHint))

        evidenceRepository.save(parsed("36.80", postTime = EVENING + 5_000L), source(EVENING + 5_000L))

        assertEquals("候选不唯一时不能批量删除另一笔真实付款", 2, pending.size)
    }

    @Test
    fun aBillForADifferentTimeDoesNotSwallowTheBackfill() = runBlocking {
        // 同额但交易时间不同 → 不是同一笔，补记不能被收掉。
        assertTrue(repository.savePendingFromPage(pagePayment(), "com.tencent.mm", EVENING))

        repository.save(parsed("36.80", postTime = EVENING + 10 * 60_000L), source(EVENING + 10 * 60_000L))

        assertEquals("时间窗口外不是同一笔", 1, pending.size)
    }

    @Test
    fun aNotificationPendingIsNotTouchedByTheSupersede() = runBlocking {
        // 通知自己产生的待确认（微信转账）不属于页面补记，账单入库不该顺手删掉它。
        repository.savePending(review(), source())

        repository.save(parsed("36.80", postTime = EVENING), source(EVENING))

        assertEquals(1, pending.size)
    }

    @Test
    fun aMerchantReadFromThePageFlowsIntoTheClassifier() = runBlocking {
        // 「餐饮 麦当劳」两件事要对得上：页面读到的商户必须真的传进分类器，
        // 否则词库里有「麦当劳 → 餐饮」也白搭。
        listOf("麦当劳" to Category.FOOD, "遇见小面" to Category.FOOD).forEach { (merchant, expected) ->
            pending.clear()
            saved.clear()
            assertTrue(repository.savePendingFromPage(pagePayment(merchant = merchant), "com.tencent.mm", EVENING))

            repository.confirmPending(pending.single().id, "36.80", TransactionType.EXPENSE, merchant)

            val bill = saved.single()
            assertEquals(merchant, bill.merchant)
            assertEquals("提取出的商户要能换来分类建议", expected, bill.category)
            assertEquals("商户匹配只能算推测，不是用户确认", "KEYWORD", bill.categoryOrigin)
            assertFalse(bill.userConfirmed)
        }
    }

    @Test
    fun fourIndependentPaymentsBecomeFourBillsAndSameAmountsDoNotCollapse() = runBlocking {
        // 四笔独立有效支付 → 四笔账。其中两笔金额相同但**通知身份不同**（notificationKey 不同），
        // 它们必须是两笔：金额相同、时间相近都不能单独作为「同一笔」的依据。
        val four = listOf(
            Triple("43.00", "k-train-1", EVENING),
            Triple("50.95", "k-train-2", EVENING + 1),
            Triple("9.00", "k-coffee-1", NOON),
            Triple("9.00", "k-coffee-2", NOON + 1),
        )

        four.forEach { (amount, key, time) ->
            repository.save(parsed(amount, postTime = time), source(postTime = time, key = key))
        }

        assertEquals("四笔都要入账", 4, saved.size)
        assertEquals(
            "同额不同通知是两笔，不能合并",
            2,
            saved.count { it.amount.compareTo(BigDecimal("9.00")) == 0 },
        )
        assertEquals(setOf("43.00", "50.95", "9.00"), saved.map { it.amount.toPlainString() }.toSet())
    }
}
