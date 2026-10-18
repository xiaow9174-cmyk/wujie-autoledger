package com.autoledger.data.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.autoledger.data.local.AppDatabase
import com.autoledger.data.local.DebugNotificationEntity
import com.autoledger.data.model.NotificationData
import com.autoledger.diagnostics.DiagnosticEvent
import com.autoledger.notification.NotificationNormalizer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 调试日志的计数、分页与保留策略。**在真实 Room 上跑**——这些规则全是 SQL
 * （`COUNT(*)` / `LIMIT OFFSET` / `DELETE ... NOT IN`），用假 DAO 测等于自证。
 *
 * 保留上限通过构造参数注入成小值，否则要插一万行才能验证「超限就剪」。
 * 生产用的默认值（7 天 / 10,000 条 / 500 条页面诊断）在界面上原样显示。
 */
@RunWith(AndroidJUnit4::class)
class DebugLogRetentionTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: DebugLogRepository
    private var clock = BASE_TIME

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun setUp() {
        clock = BASE_TIME
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        repo = DebugLogRepository(
            dao = db.debugNotificationDao(),
            metaDao = db.debugLogMetaDao(),
            now = { clock },
            limits = DebugLogRepository.RetentionLimits(
                ageLimitMs = 60_000L,
                maxRows = 100,
                pageDiagnosticsMax = 5,
            ),
        )
    }

    @After
    fun tearDown() = db.close()

    private fun notification(
        text: String,
        key: String = "key-1",
        postTime: Long = clock,
        title: String = "微信支付",
    ) = NotificationNormalizer.normalize(
        NotificationData(
            packageName = "com.tencent.mm",
            notificationKey = key,
            notificationId = 1,
            postTime = postTime,
            flags = 0,
            group = null,
            groupKey = null,
            channelId = null,
            title = title,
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

    /** 绕过仓库直接插行，用来快速铺量（保留策略的验证另走仓库）。 */
    private suspend fun insertRaw(count: Int, baseTime: Long = clock) {
        val dao = db.debugNotificationDao()
        repeat(count) { i ->
            dao.insert(
                DebugNotificationEntity(
                    fingerprint = "raw-$i",
                    packageName = "com.tencent.mm",
                    notificationKey = "key-$i",
                    notificationId = i,
                    postTime = baseTime + i,
                    flags = 0,
                    isGroupSummary = false,
                    notificationGroup = null,
                    groupKey = null,
                    channelId = null,
                    title = "微信支付",
                    text = "正文 $i",
                    subText = null, bigText = null, summaryText = null, infoText = null,
                    template = null, textLines = null, formattedText = null, aggregatedCount = null,
                    extras = null, looksLikePayment = false, matchedKeywords = null,
                    createdAt = baseTime + i,
                    captureId = "cap-$i",
                    version = 1,
                    stage = if (i % 3 == 0) "已入账" else null,
                    kind = DebugNotificationEntity.KIND_NOTIFICATION,
                    firstSeenAt = baseTime + i, lastSeenAt = baseTime + i,
                ),
            )
        }
    }

    // ── 四个数字：总数 / 筛选 / 已加载 / 实际写出 ──────────────

    @Test
    fun totalCountComesFromTheDatabaseNotFromTheLoadedPage() = runBlocking {
        insertRaw(201)

        assertEquals(201, repo.countAll())
        assertEquals(201, db.debugNotificationDao().observeTotal().first())
        // 页面一次只加载一页：加载量与总数是两个数，谁也不冒充谁。
        assertEquals(60, repo.listFiltered(DebugLogRepository.LogFilter(), offset = 0, limit = 60).size)
        assertEquals(201, repo.countFiltered(DebugLogRepository.LogFilter()))
    }

    @Test
    fun fiveThousandRowsPageWithCorrectTotals() = runBlocking {
        insertRaw(5_000)

        assertEquals(5_000, repo.countAll())
        val page1 = repo.listFiltered(DebugLogRepository.LogFilter(), offset = 0, limit = 500)
        val page2 = repo.listFiltered(DebugLogRepository.LogFilter(), offset = 500, limit = 500)
        val lastPage = repo.listFiltered(DebugLogRepository.LogFilter(), offset = 4_800, limit = 500)

        assertEquals(500, page1.size)
        assertEquals(500, page2.size)
        assertEquals(200, lastPage.size)
        // 分页按时间倒序：第一页是最新的一批，翻页不重不漏。
        assertTrue(page1.first().postTime > page2.first().postTime)
        val ids = (page1 + page2).map { it.id }.toSet()
        assertEquals(1_000, ids.size)
    }

    @Test
    fun filteredCountsAreIndependentOfWhatIsLoaded() = runBlocking {
        insertRaw(100) // 每三行一条 stage=已入账

        val filter = DebugLogRepository.LogFilter(stage = "已入账")
        val loaded = repo.listFiltered(filter, offset = 0, limit = 10)

        assertEquals(10, loaded.size)
        assertEquals(34, repo.countFiltered(filter))
        assertEquals(100, repo.countAll())
    }

    // ── 三个上限：时间 / 数量 / 单类容量 ──────────────────────

    @Test
    fun rowsOlderThanTheAgeLimitAreDeletedOnTheNextWrite() = runBlocking {
        repo.record(notification("老通知", key = "old", postTime = clock - 120_000), emptyList())
        clock += 10_000
        repo.record(notification("新通知", key = "new", postTime = clock), emptyList())

        val rows = db.debugNotificationDao().listFiltered(null, null, null, null, 0, 50)
        assertEquals("只剩新通知", 1, rows.size)
        assertEquals("清理必须记账", 1, repo.meta()!!.lastCleanupCount)
    }

    @Test
    fun theRowCapKeepsTheNewestRowsAndRecordsTheCleanup() = runBlocking {
        repeat(150) { i ->
            clock = BASE_TIME + i
            repo.record(notification("第 $i 条", key = "k$i", postTime = clock), emptyList())
        }

        assertEquals(100, repo.countAll())
        val remaining = db.debugNotificationDao().listFiltered(null, null, null, null, 0, 200)
        // 倒序取最后一条 = 留下来的最老一条：它是第 50 条（0..149 里被剪掉 0..49）。
        assertEquals("留下的必须是最新的一批", BASE_TIME + 50L, remaining.last().postTime)
        val meta = repo.meta()!!
        // 每次写入后各剪一条（101 → 剪 1，102 → 剪 1 …），所以 meta 记的是**最近一次**清理的条数。
        assertEquals("最近一次清理的条数", 1, meta.lastCleanupCount)
        assertTrue("清理必须记账", meta.lastCleanupAt > 0)
        assertTrue("清理要覆盖被删行的时间范围", meta.lastCleanupFrom > 0 && meta.lastCleanupTo >= meta.lastCleanupFrom)
        assertFalse("旧版本清理的数量永远不可考", meta.historyCountKnown)
    }

    @Test
    fun pageDiagnosticsHaveTheirOwnSmallerCapSoPaymentEvidenceSurvives() = runBlocking {
        // 用**生产常量**而不是字面量：这一条测的是「页面转储有单独上限」，
        // 而不是「标题恰好长这样」。写死标题会在改文案时静默失效——
        // 转储被当成普通系统事件、不再受页面上限约束，而测试仍然「通过」到最后一刻。
        repeat(8) {
            clock += 1
            repo.recordSystemEvent(DiagnosticEvent.ACCESSIBILITY_DUMP.title, "节点树 $it")
        }
        clock += 1
        repo.record(notification("一笔真实支付", key = "pay", postTime = clock), listOf("支付"))

        val pageRows = db.debugNotificationDao()
            .listFiltered(null, null, null, null, 0, 50)
            .count { it.kind == DebugNotificationEntity.KIND_PAGE_DIAGNOSTIC }
        // 页面转储上限 5：连刷 8 次之后只留 5 条，而支付那条仍在。
        assertEquals(5, pageRows)
        assertTrue(
            db.debugNotificationDao().listFiltered(null, null, null, null, 0, 50)
                .any { it.text?.contains("一笔真实支付") == true },
        )
    }

    // ── 合并：只合并完全相同的内容 ────────────────────────────

    @Test
    fun identicalDiagnosticsMergeIntoOneRowWithCountsAndTimes() = runBlocking {
        repo.recordSystemEvent("增强识别：页面为空，未读到内容", "重试 3 次后仍无节点")
        clock += 5_000
        repo.recordSystemEvent("增强识别：页面为空，未读到内容", "重试 3 次后仍无节点")
        clock += 5_000
        repo.recordSystemEvent("增强识别：页面为空，未读到内容", "重试 3 次后仍无节点")

        val rows = db.debugNotificationDao().listFiltered(null, null, null, null, 0, 50)
        assertEquals(1, rows.size)
        val merged = rows.single()
        assertEquals(3, merged.dedupCount)
        assertEquals(BASE_TIME, merged.firstSeenAt)
        assertEquals(BASE_TIME + 10_000, merged.lastSeenAt)
    }

    @Test
    fun differentDiagnosticsAreNeverMerged() = runBlocking {
        // 降噪不能吃掉真实差异：不同细节 = 不同行。
        repo.recordSystemEvent("增强识别：读取页面失败", "读取窗口节点时抛异常")
        repo.recordSystemEvent("增强识别：读取页面失败", "读取窗口节点时抛异常：SecurityException")
        repo.record(notification("一笔真实支付", key = "pay-1"), emptyList())
        clock += 1_000
        repo.record(notification("另一笔真实支付", key = "pay-2"), emptyList())

        assertEquals(4, repo.countAll())
    }

    @Test
    fun theSameNotificationRedeliveredDoesNotCreateASecondRow() = runBlocking {
        repo.record(notification("重复投递", key = "dup"), emptyList())
        repo.record(notification("重复投递", key = "dup"), emptyList())

        assertEquals(1, repo.countAll())
        assertEquals(2, db.debugNotificationDao().listFiltered(null, null, null, null, 0, 10).single().dedupCount)
    }

    // ── 体积与截断 ────────────────────────────────────────────

    @Test
    fun oversizedFieldsAreTruncatedAndMarkedAsSuch() = runBlocking {
        val huge = "很".repeat(DebugLogRepository.TEXT_LIMIT + 500)

        repo.record(notification(huge), emptyList())

        val row = db.debugNotificationDao().listFiltered(null, null, null, null, 0, 10).single()
        assertEquals(DebugLogRepository.TEXT_LIMIT, row.text!!.length)
        assertTrue("截断必须标记出来，导出才能如实标注", row.truncated)
    }

    // ── 清空与清理记录 ────────────────────────────────────────

    @Test
    fun clearingEverythingRecordsCountAndRangeAndKeepsHistoryUnknown() = runBlocking {
        insertRaw(7, baseTime = clock - 1_000)
        repo.recordSystemEvent("通知监听服务已连接", "自动记账=true")

        val removed = repo.clearAll()

        assertEquals(8, removed)
        val meta = repo.meta()!!
        assertEquals(8, meta.lastCleanupCount)
        assertTrue(meta.lastCleanupAt > 0)
        assertFalse("旧版本清理的数量不可考，不补算", meta.historyCountKnown)
        assertEquals(0, repo.countAll())
    }

    // ── 识别结果回填与版本 ────────────────────────────────────

    @Test
    fun outcomeBackfillsTheCaptureRow() = runBlocking {
        val normalized = notification("一条通知", key = "k")
        repo.record(normalized, emptyList())
        val captureId = DebugLogRepository.captureIdOf(normalized.source)

        repo.recordOutcome(captureId, "已入账", null)

        val row = db.debugNotificationDao().listFiltered(null, null, null, null, 0, 10).single()
        assertEquals("已入账", row.stage)
        assertEquals(null, row.outcome)
    }

    @Test
    fun aRePostedNotificationKeepsItsVersionAndGetsItsOwnCapture() = runBlocking {
        repo.record(notification("第一版", key = "k"), emptyList())
        clock += 60_000
        repo.record(notification("第二版", key = "k", postTime = clock), emptyList())

        val rows = db.debugNotificationDao().listFiltered(null, null, null, null, 0, 10)
            .sortedBy { it.version }

        assertEquals(2, rows.size)
        assertEquals(listOf(1, 2), rows.map { it.version })
        assertTrue("更新保留版本，不是覆盖", rows.all { it.text == "第一版" || it.text == "第二版" })
        assertTrue("每次投递一个 captureId", rows[0].captureId != rows[1].captureId)
    }

    companion object {
        private const val BASE_TIME = 1_790_000_000_000L
    }
}
