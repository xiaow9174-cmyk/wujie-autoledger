package com.autoledger.ui.debug

import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.autoledger.data.local.AppDatabase
import com.autoledger.data.local.DebugNotificationEntity
import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.model.NotificationData
import com.autoledger.data.repository.DebugLogRepository
import com.autoledger.notification.NotificationNormalizer
import com.autoledger.notification.ParserRegistry
import com.autoledger.settings.AppSettings
import com.autoledger.util.Fingerprint
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * 完整日志导出的**一致性快照契约**验证：真实 Room（in-memory）+ 真实 [DebugLogRepository]
 * + 真实 [DebugLogExportFile]，导出写进 [ByteArrayOutputStream] 之后**回读文件内容**核对。
 *
 * ## 契约（v0.6.3 起）
 *
 * 在明确的一致性时间点固定本次筛选范围内的记录**及其内容**，本次导出完整输出这份快照：
 * 快照之后写入的新日志不在文件内；快照之后原表的更新、合并、清理不改变快照内容。
 *
 * ## 为什么必须用真库
 *
 * 要验的恰恰是 SQL 侧的行为：`COUNT(*)`、筛选谓词，以及**同一个事务内的分批读取**
 * 是否真的看到同一个数据库状态。用内存里的假分页测，等于自己证明自己。
 *
 * ## 核对方式
 *
 * 每一行都以 `[通知] id=N` / `[系统事件] id=N` / `[页面诊断] id=N` 开头，把这些 id 与
 * **该行的字段内容**都从文件里读回来，与快照时刻的预期逐条比对：
 * 不漏项、不重复、不混入后来的数据、内容也不被后来的修改污染。
 *
 * ## 并发怎么做成确定性的
 *
 * 不靠延时：写入 / 更新 / 合并 / 清理都挂在 [DebugLogExportFile.write] 的两个同步点上
 * （`afterSnapshotTaken` 与 `beforeGroupWrite`）。测试因此可以断言
 * 「这些变化确实发生过」——而不是碰运气。
 */
@RunWith(AndroidJUnit4::class)
class DebugLogExportFileDbTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: DebugLogRepository
    private var clock = BASE_TIME

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun setUp() {
        clock = BASE_TIME
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        repo = newRepo()
    }

    @After
    fun tearDown() = db.close()

    /**
     * 保留上限可注入的那一个：测「导出期间被清理」时必须把上限压小，否则要铺一万条。
     *
     * `transaction` 走**真实** Room 事务——一致性快照的全部保证都建立在它上面，
     * 换掉它这条测试就没有意义了。
     */
    private fun newRepo(
        limits: DebugLogRepository.RetentionLimits = DebugLogRepository.RetentionLimits(),
    ) = DebugLogRepository(
        dao = db.debugNotificationDao(),
        metaDao = db.debugLogMetaDao(),
        now = { clock },
        transaction = { block -> db.withTransaction { block() } },
        limits = limits,
    )

    // ── 1/2/3. 三种规模的导出：快照集合与文件内容完全一致 ──────────

    @Test
    fun twoHundredAndOneRowsExportTheWholeSnapshotWithBothEndsAgreeing() = runBlocking {
        val rows = insertRows(201)
        val expected = snapshotOf(rows.values)

        val run = export(repo)

        assertCompleteSnapshot(run, expected)
        assertEquals("头部快照条数必须是快照那一刻的计数", 201, headerSnapshotCount(run.text))
        assertEquals("同一事务里取的全库计数", 201, headerDatabaseTotal(run.text))
        assertTrue("头部必须写明快照时间", run.text.contains("快照时间："))
        assertTrue("成功必须写完成标记", run.text.contains("导出完成：是"))
    }

    @Test
    fun threeHundredAndOneRowsInProcessingGroupsAllAppearExactlyOnce() = runBlocking {
        // 每 3 条一组：通知行 + 两条阶段事件共用 captureId。分组是导出正文的组织方式，
        // 分组不能把任何一条吃掉，也不能把某一条写两遍。
        val rows = insertRows(
            count = 301,
            stageFor = { i -> if (i % 3 == 0) "已入账" else null },
            captureIdFor = { i -> "cap-${i / 3}" },
            kindFor = { i -> if (i % 3 == 0) DebugNotificationEntity.KIND_NOTIFICATION else DebugNotificationEntity.KIND_SYSTEM },
        )

        val run = export(repo)

        assertCompleteSnapshot(run, snapshotOf(rows.values))
        assertEquals("301 条按每 3 条一组应分成 101 组", 101, Regex("--- 组 ").findAll(run.text).count())
    }

    @Test
    fun fiveThousandRowsExportCompletelyWithNoDroppedOrDuplicatedRow(): Unit = runBlocking {
        val rows = insertRows(5_000)
        assertEquals(5_000, repo.countAll())

        val run = export(repo)

        assertCompleteSnapshot(run, snapshotOf(rows.values))
        assertEquals(
            "5000 条 = 12 个整批 + 200 条短尾页；短尾页必须把剩下的读完，不能提前收工",
            5_000,
            headerSnapshotCount(run.text),
        )
        android.util.Log.i(
            TAG,
            "5000 条导出：耗时 ${run.elapsedMs} ms，文件 ${run.bytes} 字节，写出 ${exportedIds(run.text).size} 条",
        )
        assertTrue("5000 条导出耗时 ${run.elapsedMs} ms，不该慢到分钟级", run.elapsedMs < 120_000)
    }

    @Test
    fun tenThousandRowsTheProductionCeilingAlsoExportCompletely(): Unit = runBlocking {
        // 生产上限（DebugLogRepository.MAX_ROWS）不能只在纸上写着，得真跑一遍。
        assertEquals(10_000, DebugLogRepository.MAX_ROWS)
        val rows = insertRows(10_000)

        val run = export(repo)

        assertCompleteSnapshot(run, snapshotOf(rows.values))
        assertEquals(10_000, headerSnapshotCount(run.text))
        assertEquals(10_000, headerDatabaseTotal(run.text))
        android.util.Log.i(
            TAG,
            "10000 条导出：耗时 ${run.elapsedMs} ms，文件 ${run.bytes} 字节",
        )
    }

    @Test
    fun exportsEndingExactlyOnABatchBoundaryStillWriteEveryRow() = runBlocking {
        // 400 正好是一批：整批返回之后必须再取一次（会拿到空页）才能收工，
        // 把「刚好一批」当成「没有更多」就正好漏掉最后一页之后本该继续读的行。
        val oneBatch = insertRows(400, packageName = WECHAT)
        val first = export(repo)
        assertCompleteSnapshot(first, snapshotOf(oneBatch.values))

        val oneMore = insertRows(1, packageName = ALIPAY, baseTime = BASE_TIME + 1_000)
        val second = export(repo)
        assertCompleteSnapshot(second, snapshotOf(oneBatch.values + oneMore.values))
    }

    @Test
    fun exportReadsTheWholeTableNotThePageThatHappensToBeLoaded() = runBlocking {
        val rows = insertRows(201)
        val loaded = repo.listFiltered(DebugLogRepository.LogFilter(), offset = 0, limit = DebugLogRepository.PAGE_SIZE)

        val run = export(repo)

        assertEquals("页面只加载了一页", DebugLogRepository.PAGE_SIZE, loaded.size)
        val exported = exportedIds(run.text)
        assertEquals("导出不能只覆盖页面已加载的那一页", 201, exported.size)
        assertTrue("导出的条数必须多于页面加载的条数", exported.size > loaded.size)
        assertCompleteSnapshot(run, snapshotOf(rows.values))
    }

    // ── 4. 导出期间新增日志：**不包含**在本次文件内 ──────────────

    @Test
    fun logsWrittenDuringTheExportAreNotInThisFile() = runBlocking {
        val start = insertRows(200)
        val expected = snapshotOf(start.values)

        var inserted = 0
        val run = export(
            repo = repo,
            afterSnapshotTaken = {
                // 快照已固定，文件还没打开：现在写入的新日志不属于本次导出。
                clock += 1
                inserted++
                repo.record(notification("导出期间的新通知", key = "late-1", postTime = clock), emptyList())
            },
            beforeEachGroup = { index ->
                if (index >= 5 && inserted < 8) {
                    clock += 1
                    inserted++
                    repo.record(notification("导出期间的新通知 $index", key = "late-$index", postTime = clock), emptyList())
                }
            },
        )

        assertTrue("并发场景没跑到：一条都没写进去", inserted >= 6)
        assertCompleteSnapshot(run, expected)
        val lateIds = db.debugNotificationDao()
            .listFiltered(null, null, null, null, 0, 20_000)
            .filter { it.notificationKey.startsWith("late-") }
            .map { it.id }
            .toSet()
        assertEquals("测试自己写入的条数必须与库里的新行数一致", inserted, lateIds.size)
        assertTrue(
            "快照之后写入的日志绝不能出现在本次文件里",
            exportedIds(run.text).none { it in lateIds },
        )
    }

    // ── 5. 导出期间更新 / 合并已有日志：内容不被改写 ───────────────

    @Test
    fun fieldsUpdatedDuringTheExportAreNotMixedIntoTheFile() = runBlocking {
        val rows = insertRows(201)
        // 导出开始之后才发生的更新：字段变化必须**留在库里**，不得进入本次文件。
        val snapshot = snapshotOf(rows.values)

        val run = export(
            repo = repo,
            beforeEachGroup = { index ->
                if (index == 1) {
                    db.debugNotificationDao().recordOutcome("cap-row-0", UPDATED_STAGE, "UPDATED_CODE")
                    db.debugNotificationDao().bumpDuplicate(rows.getValue(0), 99, clock)
                }
            },
        )

        assertCompleteSnapshot(run, snapshot)
        // 更新是真的发生了：库里那一行已经变了。
        val row0 = db.debugNotificationDao().findById(rows.getValue(0))!!
        assertEquals("update happened", UPDATED_STAGE, row0.stage)
        assertEquals(99, row0.dedupCount)
        // 但文件里那一行仍是快照内容。
        val line = recordLines(run.text).getValue(rows.getValue(0))
        assertTrue("更新后的阶段名不得混进文件：$line", !line.contains(UPDATED_STAGE))
        assertTrue("快照时的阶段名必须原样保留：$line", line.contains("已入账"))
        assertFalse("重复计数不得混进文件：$line", line.contains("重复=99次"))
    }

    @Test
    fun aRowMergedIntoAnotherDuringTheExportStillExportsAsTheSnapshotSawIt() = runBlocking {
        // 「合并」= 通知链路把重复投递并进已有行（dedupCount++、lastSeenAt 更新）。
        // 合并不能把这一行从文件里抹掉，也不能让它的内容变样。
        val rows = insertRows(50)
        val target = rows.getValue(10)
        val expected = snapshotOf(rows.values)

        val run = export(
            repo = repo,
            afterSnapshotTaken = {
                // 同 fingerprint 的重复投递：走仓库真实路径 → bumpDuplicate
                repo.record(
                    notification("正文 10", key = "key-$WECHAT-10", postTime = BASE_TIME + 10),
                    emptyList(),
                )
            },
        )

        assertCompleteSnapshot(run, expected)
        val merged = db.debugNotificationDao().findById(target)!!
        assertEquals("合并确实发生了（内容相同的投递只累加计数）", 2, merged.dedupCount)
        assertTrue("被合并的行仍要在文件里出现一次", target in exportedIds(run.text).toSet())
        assertEquals(
            "同一行只能出现一次",
            1,
            exportedIds(run.text).count { it == target },
        )
        assertFalse("合并后的计数不得混进文件", recordLines(run.text).getValue(target).contains("重复=2次"))
    }

    // ── 6. 导出期间清理尚未导出的日志：快照内容不受影响 ───────────

    @Test
    fun rowsTrimmedDuringTheExportAreStillInTheFileExactlyOnce() = runBlocking {
        // 保留上限压小到 600（只注入测试参数，生产常量不动），否则要在一次测试里铺一万条。
        // 每次写入都会触发一次清理：清理删的是**表尾最旧**的行，也就是还没写出的那一段。
        // 快照契约要求：这些行仍然完整地出现在文件里，一条不少。
        val liveRepo = newRepo(
            DebugLogRepository.RetentionLimits(ageLimitMs = 60_000, maxRows = 600, pageDiagnosticsMax = 5),
        )
        val rows = insertRows(1_000)
        val expected = snapshotOf(rows.values)
        clock = BASE_TIME + 10_000

        var inserted = 0
        var trimmed = false
        val run = export(
            repo = liveRepo,
            beforeEachGroup = { index ->
                if (index % 20 == 0 && inserted < 10) {
                    clock += 1
                    inserted++
                    liveRepo.record(
                        notification("导出期间的新通知 $index", key = "live-$index", postTime = clock),
                        emptyList(),
                    )
                    // 新行 postTime 最大 → 触发数量上限清理，最旧的行被删。
                    if (db.debugNotificationDao().countAll() <= 600) trimmed = true
                }
            },
        )

        assertTrue("并发场景没跑到：一次都没写进去", inserted > 0)
        assertTrue("清理没发生，这条测试就没验到「删除不影响快照」", trimmed)
        assertCompleteSnapshot(run, expected)
        // 清理确实删掉了快照里的行——这正是旧实现「导出会变少」的原因。
        val remaining = db.debugNotificationDao()
            .listFiltered(null, null, null, null, 0, 20_000)
            .map { it.id }
            .toSet()
        val deletedFromLive = expected.keys - remaining
        assertTrue("必须真的发生过清理删除，否则这条测试没有意义", deletedFromLive.isNotEmpty())
        assertTrue(
            "被清理掉的快照行必须仍然完整出现在文件里：${deletedFromLive.take(5)}",
            deletedFromLive.all { it in exportedIds(run.text).toSet() },
        )
    }

    @Test
    fun clearingTheWholeTableDuringTheExportDoesNotShortenTheFile() = runBlocking {
        // 最极端的一种清理：用户在导出过程中按了「清空日志」。
        // 快照已经固定，文件必须仍是完整的那一份。
        val rows = insertRows(300)
        val expected = snapshotOf(rows.values)

        val run = export(
            repo = repo,
            beforeEachGroup = { index ->
                if (index == 3) repo.clearAll()
            },
        )

        assertEquals("库里确实被清空了", 0, repo.countAll())
        assertCompleteSnapshot(run, expected)
    }

    // ── 7. 分页边界与不同位置的记录变化 ──────────────────────────

    @Test
    fun mutationsOnEitherSideOfThePageBoundaryStillLeaveTheSnapshotIntact() = runBlocking {
        // 400 条正好一批：前 100 条在第 1 页内，第 399/400 条跨在第 1、2 页之间。
        // 分页边界是最容易漏行/重复的地方，所以两侧的行都要同时改动一次。
        val rows = insertRows(401)
        val expected = snapshotOf(rows.values)
        val firstPageId = rows.getValue(0)
        val boundaryId = rows.getValue(399)
        val lastId = rows.getValue(400)
        var touched = 0

        val run = export(
            repo = repo,
            beforeEachGroup = { index ->
                // 只做一次，避免每次都改（改的是内容，快照不受影响，但断言要看得到痕迹）。
                if (index == 2 && touched == 0) {
                    touched = 1
                    db.debugNotificationDao().recordOutcome("cap-row-0", "边界外更新", null)
                    db.debugNotificationDao().recordOutcome("cap-row-399", "边界上更新", null)
                    db.debugNotificationDao().recordOutcome("cap-row-400", "末条更新", null)
                }
            },
        )

        assertCompleteSnapshot(run, expected)
        assertEquals(1, touched)
        assertEquals("边界上的行确实被改过", "边界上更新", db.debugNotificationDao().findById(boundaryId)!!.stage)
        assertTrue(firstPageId in exportedIds(run.text).toSet())
        assertTrue(boundaryId in exportedIds(run.text).toSet())
        assertTrue(lastId in exportedIds(run.text).toSet())
        assertFalse(recordLines(run.text).getValue(boundaryId).contains("边界上更新"))
        assertFalse(recordLines(run.text).getValue(lastId).contains("末条更新"))
    }

    @Test
    fun mixedWritesUpdatesMergesAndTrimsAtDifferentPositionsStillMatchTheSnapshot() = runBlocking {
        // 四种扰动同时发生，落点在快照的不同位置：头（新增）、中（更新）、
        // 尾（清理）、以及一条真实合并。最终文件必须与快照**逐字节地**一致。
        val liveRepo = newRepo(
            DebugLogRepository.RetentionLimits(ageLimitMs = 60_000, maxRows = 800, pageDiagnosticsMax = 5),
        )
        val rows = insertRows(900)
        val expected = snapshotOf(rows.values)
        clock = BASE_TIME + 20_000

        var inserted = 0
        val run = export(
            repo = liveRepo,
            afterSnapshotTaken = {
                clock += 1
                inserted++
                liveRepo.record(notification("快照后的新通知", key = "post-1", postTime = clock), emptyList())
            },
            beforeEachGroup = { index ->
                when {
                    // 中段更新
                    index == 10 -> db.debugNotificationDao().recordOutcome("cap-row-500", "中段更新", null)
                    // 尾部合并（同 fingerprint 重投）
                    index == 20 -> liveRepo.record(
                        notification("正文 700", key = "key-$WECHAT-700", postTime = BASE_TIME + 700),
                        emptyList(),
                    )
                    // 持续写入 + 清理
                    index % 15 == 0 && inserted < 12 -> {
                        clock += 1
                        inserted++
                        liveRepo.record(
                            notification("导出期间的新通知 $index", key = "mid-$index", postTime = clock),
                            emptyList(),
                        )
                    }
                }
            },
        )

        assertCompleteSnapshot(run, expected)
        assertEquals("合并发生了", 2, db.debugNotificationDao().findById(rows.getValue(700))!!.dedupCount)
        assertFalse(recordLines(run.text).getValue(rows.getValue(500)).contains("中段更新"))
    }

    // ── 8. 筛选口径 ────────────────────────────────────────────

    @Test
    fun filteredExportsContainExactlyTheFilteredSnapshotAndSpellOutTheFilter() = runBlocking {
        // 两个来源共用同一个 baseTime：postTime 打平，分页只能靠 id DESC 决胜，顺手验排序决胜键。
        val wechat = insertRows(120, packageName = WECHAT, stageFor = { if (it % 3 == 0) "已入账" else null })
        val alipay = insertRows(80, packageName = ALIPAY, stageFor = { if (it % 4 == 0) "已入账" else null })

        val bySource = export(repo, DebugLogRepository.LogFilter(source = WECHAT))
        // 注意快照的预期必须用**同一个筛选**读：`snapshotOf` 若不带筛选会把支付宝那 80 条也读进来，
        // 于是断言比的是 200 而不是 120——这正是「快照范围」这件事本身。
        assertCompleteSnapshot(bySource, snapshotOf(source = WECHAT))
        assertEquals("头部全库计数仍是全库", 200, headerDatabaseTotal(bySource.text))
        assertEquals("快照条数必须是按来源数出来的", 120, headerSnapshotCount(bySource.text))
        assertTrue(
            "头部必须写明用的是哪个筛选",
            bySource.text.contains("导出范围：时间范围：起=不限，止=不限；来源：微信（com.tencent.mm）；识别结果：全部"),
        )

        val bySourceAndStage = export(
            repo,
            DebugLogRepository.LogFilter(source = ALIPAY, stage = "已入账"),
        )
        val expectedAlipayPayments = alipay.filterKeys { it % 4 == 0 }.values.toSet()
        assertEquals("每 4 条一条已入账", 20, expectedAlipayPayments.size)
        assertCompleteSnapshot(bySourceAndStage, snapshotOf(source = ALIPAY, stage = "已入账"))
        assertTrue(bySourceAndStage.text.contains("来源：支付宝（com.eg.android.AlipayGphone）"))
        assertTrue(bySourceAndStage.text.contains("识别结果：已入账"))

        val byTime = export(repo, DebugLogRepository.LogFilter(since = BASE_TIME, until = BASE_TIME + 50))
        assertCompleteSnapshot(
            byTime,
            snapshotOf(since = BASE_TIME, until = BASE_TIME + 50),
        )
        val rangeLine = byTime.text.lineSequence().first { it.startsWith("导出范围：") }
        assertTrue("时间范围要写明起点：$rangeLine", rangeLine.contains("起="))
        assertTrue("时间范围要写明终点：$rangeLine", rangeLine.contains("止<"))
        assertTrue(rangeLine.contains("来源：全部"))
    }

    @Test
    fun aFilteredSnapshotIsNotChangedByWritesOutsideItsRange() = runBlocking {
        // 筛选范围内的快照不能在导出期间被**范围外**的变化影响：新写入的微信日志不属于
        // 这次「只看支付宝」的导出，也不该让支付宝那部分变少。
        insertRows(60, packageName = ALIPAY)
        val filter = DebugLogRepository.LogFilter(source = ALIPAY)
        val expected = snapshotOf(
            db.debugNotificationDao().listFiltered(null, null, ALIPAY, null, 0, 10_000).map { it.id }.toSet(),
        )

        val run = export(
            repo = repo,
            filter = filter,
            beforeEachGroup = { index ->
                if (index % 5 == 0) {
                    clock += 1
                    repo.record(notification("范围内的微信日志 $index", key = "wx-$index", postTime = clock), emptyList())
                }
            },
        )

        assertCompleteSnapshot(run, expected)
        assertTrue(exportedIds(run.text).isNotEmpty())
    }

    // ── 9. 长字段与截断 ────────────────────────────────────────

    @Test
    fun fieldsCutAtTheLengthLimitAreMarkedTruncatedInTheFile() = runBlocking {
        val huge = "长".repeat(DebugLogRepository.TEXT_LIMIT + 500)
        repo.record(notification(huge, key = "long-text"), emptyList())
        repo.record(
            notification("正文很短", key = "long-extras", extras = mapOf("android.bigText" to huge)),
            emptyList(),
        )
        repo.record(notification("正常正文", key = "normal"), emptyList())

        val rows = db.debugNotificationDao().listFiltered(null, null, null, null, 0, 50).associateBy { it.notificationKey }
        assertEquals("超限字段必须真的被砍到上限", DebugLogRepository.TEXT_LIMIT, rows.getValue("long-extras").extras!!.length)
        assertTrue("正文超限的行必须标记截断", rows.getValue("long-text").truncated)
        assertTrue(
            "只有 extras 超限时同样必须标记截断，否则导出会把被砍掉的 extras 说成完整原文",
            rows.getValue("long-extras").truncated,
        )
        assertFalse("没有超限的行不该被标记", rows.getValue("normal").truncated)

        val run = export(repo)
        assertCompleteSnapshot(run, snapshotOf(rows.values.map { it.id }.toSet()))
        val lineById = recordLines(run.text)
        assertTrue("正文被砍的行要在它自己那一行上标出截断", lineById.getValue(rows.getValue("long-text").id).contains("（已截断）"))
        assertTrue("extras 被砍的行同样要在它自己那一行上标出截断", lineById.getValue(rows.getValue("long-extras").id).contains("（已截断）"))
        assertFalse("完整原文的行不能被标成截断", lineById.getValue(rows.getValue("normal").id).contains("（已截断）"))
        assertTrue(
            "文件头要说明截断的规则，收件人才知道「（已截断）」是什么意思",
            run.text.contains("单字段超过 ${DebugLogRepository.TEXT_LIMIT} 字符入库时已截断"),
        )
    }

    // ── 10. 失败与取消 ─────────────────────────────────────────

    @Test
    fun aWriteFailureOnARealLogFileIsNeverASuccessAndTheHalfFileSaysItIsIncomplete() = runBlocking {
        insertRows(1_000)

        // 写到 20_000 字节时失败一次（磁盘写满 / 文件描述符失效这一类），之后介质恢复可用：
        // 这样才看得到「尽力补上的不完整标记」。介质彻底坏掉时连标记也写不进去，那是物理限制。
        val run = export(repo, openOutput = { buffer -> FailOnceAfter(buffer, 20_000) })

        assertTrue("写失败绝不能返回成功：${run.outcome}", run.outcome is DebugLogExportFile.Outcome.Failure)
        assertFalse("失败的文件不能带上成功的尾巴", run.text.contains("=== 结束 ==="))
        assertFalse("失败不能报出完成标记", run.text.contains("导出完成：是"))
        assertFalse("失败不能报出条数", Regex("实际导出条数：\\d").containsMatchIn(run.text))
        assertTrue("半截文件必须自己声明不完整", run.text.contains("文件不完整"))
        assertTrue("标记要能区分「中断/失败」与「取消」", run.text.contains("导出失败/中断"))
        assertTrue(
            "失败前已经写出去的内容不该被抹掉",
            run.text.contains("=== 误解记账 通知调试日志（完整导出） ==="),
        )
    }

    @Test
    fun cancellingARealExportStopsWithAnIncompleteMarkerAndNeverClaimsSuccess() = runBlocking {
        insertRows(1_000)

        // 1000 条 = 3 批（400/400/200）在事务内读完，然后写正文。
        // 阈值取 2 → 写完第一组之后按取消，文件于是是「头部 + 少部分正文」的半截文件。
        var checks = 0
        val run = export(repo, isCancelled = { checks++ >= 2 })

        assertTrue("取消不是失败，也绝不是成功：${run.outcome}", run.outcome is DebugLogExportFile.Outcome.Cancelled)
        assertTrue("半截文件必须自己声明不完整", run.text.contains("导出已取消"))
        assertFalse("取消不能报出条数", Regex("实际导出条数：\\d").containsMatchIn(run.text))
        assertFalse("取消不能写出结束行", run.text.contains("=== 结束 ==="))
        assertFalse("取消不能显示完成", run.text.contains("导出完成：是"))
        assertTrue("取消前写进去的内容不该被抹掉", run.text.contains("=== 正文：一次处理过程为一组 ==="))
        val partiallyWritten = exportedIds(run.text).size
        assertTrue("应当是一份半截文件，实际写出 $partiallyWritten 条", partiallyWritten in 1..999)
        assertEquals("同一 id 在取消前的正文里也只能出现一次", partiallyWritten, exportedIds(run.text).toSet().size)
    }

    @Test
    fun aSnapshotThatCannotBeBuiltIsAFailureInsteadOfAnEmptyExport() = runBlocking {
        // 「建立不了快照」必须是失败：绝不能退化成一份空文件却报成功。
        // 用真实的失败形态注入——快照读取抛异常（数据库被锁 / 连接失效都属于这一类）。
        insertRows(100)

        val outcome = DebugLogExportFile.write(
            openOutput = { ByteArrayOutputStream() },
            header = { headerFor(repo, DebugLogRepository.LogFilter()) },
            loadSnapshot = { error("SQLiteDatabaseCorruptException: database disk image is malformed") },
        )

        assertTrue("建立不了快照必须失败：$outcome", outcome is DebugLogExportFile.Outcome.Failure)
        assertTrue((outcome as DebugLogExportFile.Outcome.Failure).reason.contains("快照"))

        val returningNull = DebugLogExportFile.write(
            openOutput = { ByteArrayOutputStream() },
            header = { headerFor(repo, DebugLogRepository.LogFilter()) },
            loadSnapshot = { null },
        )
        assertTrue("快照为 null 同样是失败：$returningNull", returningNull is DebugLogExportFile.Outcome.Failure)
    }

    @Test
    fun refusingToPickADestinationIsCancelledNotASuccessAndWritesNothing() = runBlocking {
        insertRows(1_000)

        val run = export(repo, openOutput = { null })

        assertTrue("没选保存位置是取消，不是成功：${run.outcome}", run.outcome is DebugLogExportFile.Outcome.Cancelled)
        assertEquals("没有文件就没有内容", 0, run.text.length)
        assertEquals(0L, run.bytes)
    }

    // ── 断言与工具 ─────────────────────────────────────────────

    private data class Run(
        val outcome: DebugLogExportFile.Outcome,
        val text: String,
        val bytes: Long,
        val elapsedMs: Long,
    )

    /**
     * 快照时刻的预期：id → 该行在那一刻的**全部内容**。
     *
     * @param source / @param stage / @param since / @param until 必须与导出用的筛选一致，
     *   否则比的是另一份集合——那正说明「快照范围」这件事没被测试钉住。
     */
    private suspend fun snapshotOf(
        ids: Collection<Long>? = null,
        source: String? = null,
        stage: String? = null,
        since: Long? = null,
        until: Long? = null,
    ): Map<Long, DebugNotificationEntity> =
        db.debugNotificationDao()
            .listFiltered(since, until, source, stage, 0, 30_000)
            .filter { ids == null || it.id in ids }
            .associateBy { it.id }

    /**
     * 一次完整导出的契约：文件里的 id 集合与**内容**都必须与快照逐条相同，
     * 而尾部报数、成功回报、字节数三者与文件本身一致。
     *
     * 刻意**不再**断言「原集合的子集」「开头与结尾都在的行没丢」「尾部数字等于文件里的数」——
     * 那三条旧断言都无法区分「快照完整」与「导出被削短」。
     */
    private fun assertCompleteSnapshot(run: Run, expected: Map<Long, DebugNotificationEntity>) {
        assertTrue("导出必须成功，实际是 ${run.outcome}", run.outcome is DebugLogExportFile.Outcome.Success)
        val success = run.outcome as DebugLogExportFile.Outcome.Success
        val exported = exportedIds(run.text)

        assertTrue("成功的文件必须有结束行", run.text.contains("=== 结束 ==="))
        assertEquals("尾部报数必须等于快照条数", expected.size, tailSnapshotCount(run.text))
        assertEquals("尾部实际写出数必须等于快照条数", expected.size, tailCount(run.text))
        assertEquals("成功回报的条数必须等于快照条数", expected.size, success.records)
        assertEquals("同一 id 只能出现一次", exported.size, exported.toSet().size)
        assertEquals("导出的 id 集合必须与快照完全一致（无漏项、无混入）", expected.keys, exported.toSet())
        assertEquals("头部快照条数必须等于快照大小", expected.size, headerSnapshotCount(run.text))
        assertEquals("落盘字节数必须等于文件实际长度", success.bytes, run.bytes)
        assertTrue("成功必须写完成标记", run.text.contains("导出完成：是"))

        // 记录字段**一次扫完**，不在循环里逐条重扫整个文件：
        // 10,000 条时逐条扫描会把这条断言变成二次复杂度（实测从秒级变成分钟级），
        // 而它要证明的东西一个字都没变。
        val parsed = allRecordFields(run.text)
        expected.forEach { (id, row) ->
            val fields = parsed[id]
            assertTrue("id=$id 的通知行缺失", fields != null)
            // **只比对这一类记录在文件里真的会写出来的字段**：系统事件 / 页面诊断没有
            // `notificationKey:` 与 `text:` 字段行（它们写的是「标题= / 内容:」），
            // 拿通知行的字段清单去要求它们，测的是导出格式而不是快照内容。
            if (row.kind == DebugNotificationEntity.KIND_NOTIFICATION) {
                assertEquals("id=$id 的 notificationKey 被改写", row.notificationKey, fields!!.notificationKey)
                assertEquals(
                    "id=$id 的正文被改写",
                    row.text,
                    fields.text,
                )
            } else {
                assertEquals("id=$id 的标题被改写", row.title, fields!!.title)
                assertEquals(
                    "id=$id 的内容被改写",
                    row.text,
                    fields.content,
                )
            }
            assertEquals(
                "id=$id 的识别结果被改写",
                row.stage,
                fields.stage?.removeSuffix(TRUNCATED_MARK)?.trim()?.takeIf { it.isNotEmpty() && it != EMPTY },
            )
            assertTrue(
                "id=$id 的截断标记必须与快照一致",
                if (row.truncated) fields.line.contains("（已截断）") else !fields.line.contains("（已截断）"),
            )
        }
    }

    /** 真库 + 真导出：快照、分组、写出都走生产代码，只有输出流是内存缓冲。 */
    private suspend fun export(
        repo: DebugLogRepository,
        filter: DebugLogRepository.LogFilter = DebugLogRepository.LogFilter(),
        isCancelled: () -> Boolean = { false },
        openOutput: (ByteArrayOutputStream) -> OutputStream? = { it },
        afterSnapshotTaken: suspend () -> Unit = {},
        beforeEachGroup: suspend (index: Int) -> Unit = {},
    ): Run {
        val buffer = ByteArrayOutputStream()
        val started = System.nanoTime()
        val outcome = DebugLogExportFile.write(
            openOutput = { openOutput(buffer) },
            header = { snapshot -> headerFor(repo, filter, snapshot) },
            loadSnapshot = { repo.snapshot(filter) },
            isCancelled = isCancelled,
            afterSnapshotTaken = { afterSnapshotTaken() },
            beforeGroupWrite = { index -> beforeEachGroup(index) },
        )
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        return Run(outcome, String(buffer.toByteArray(), Charsets.UTF_8), buffer.size().toLong(), elapsedMs)
    }

    /** 头部与生产一致：快照来自 `repo.snapshot`，其余字段是固定的测试填充值。 */
    private fun headerFor(
        repo: DebugLogRepository,
        filter: DebugLogRepository.LogFilter,
        snapshot: DebugLogRepository.Snapshot = DebugLogRepository.Snapshot(
            takenAt = BASE_TIME,
            rows = emptyList(),
            databaseTotal = 0,
            filteredTotal = 0,
        ),
    ): DebugLogExportFile.Header {
        val registry = ParserRegistry.default()
        return DebugLogExportFile.Header(
            versionName = "0.6.0",
            versionCode = 7,
            buildTimeMillis = 1_700_000_000_000,
            parsers = registry.supportedPackages().sorted()
                .mapNotNull { pkg -> registry.parserFor(pkg) }
                .distinctBy { it.id }
                .map { DebugLogExportFile.ParserVersion(it.id, it.version) },
            settings = AppSettings(),
            filter = filter,
            exportedAt = BASE_TIME,
            snapshot = snapshot,
        )
    }

    // ── 回读文件内容 ───────────────────────────────────────────

    /** 只认每条记录的行首：`[通知] id=N` / `[系统事件] id=N` / `[页面诊断] id=N`。 */
    private fun exportedIds(text: String): List<Long> =
        RECORD_LINE.findAll(text).map { it.groupValues[2].toLong() }.toList()

    /** id → 该记录的行首那一整行（截断标记就落在这一行上）。 */
    private fun recordLines(text: String): Map<Long, String> =
        text.lineSequence()
            .mapNotNull { line -> RECORD_LINE.find(line)?.let { it.groupValues[2].toLong() to line } }
            .toMap()

    private data class Fields(
        val line: String,
        val notificationKey: String?,
        val text: String?,
        val stage: String?,
        /** 系统事件 / 页面诊断行的标题写在行首的 `标题=` 里。 */
        val title: String? = null,
        /** 系统事件 / 页面诊断行的正文写在「内容:」里。 */
        val content: String? = null,
    )

    /** 从文件里把一条记录的关键字段读回来：它们正是「内容有没有被后来改动污染」的判据。 */
    private fun recordFields(text: String, id: Long): Fields? = allRecordFields(text)[id]

    /** 一次遍历读出文件里**全部**记录的字段，供批量比对使用。 */
    private fun allRecordFields(text: String): Map<Long, Fields> {
        val lines = text.lines()
        val starts = lines.indices.filter { lineId(lines[it]) != null }
        return starts.associate { start ->
            val id = lineId(lines[start])!!
            val end = starts.firstOrNull { it > start } ?: lines.size
            id to fieldsOf(lines.subList(start, end), lines[start])
        }
    }

    private fun fieldsOf(block: List<String>, firstLine: String): Fields {
        // 字段值可能带「（已截断）」后缀，那是导出对不完整内容的声明，不是内容本身。
        // 先剥掉再判「有没有值」：`（无）（已截断）` 与 `正文很短（已截断）` 都要还原成原始内容。
        fun field(name: String): String? = block.firstOrNull { it.trimStart().startsWith("$name:") }
            ?.substringAfter("$name:")?.trim()
            ?.removeSuffix(TRUNCATED_MARK)?.trim()
            ?.takeIf { it.isNotEmpty() && it != EMPTY }
        return Fields(
            line = firstLine,
            notificationKey = field("notificationKey"),
            text = field("text"),
            // 通知行的识别结果写在**行首那一行**里（`· 识别结果=已入账 ·`），
            // 不在下面的字段行里；系统事件行的阶段则单列一行。
            stage = stageOf(firstLine) ?: field("阶段"),
            title = lineTitle(firstLine),
            content = field("内容"),
        )
    }

    /** 系统事件 / 页面诊断行的标题写在行首的 `标题=` 里。 */
    private fun lineTitle(line: String): String? =
        line.substringAfter("标题=", "").trim().takeIf { it.isNotEmpty() && it != EMPTY }

    /** 从行首或字段行里取出识别结果 / 阶段。 */
    private fun stageOf(line: String): String? =
        line.substringAfter("识别结果=", "")
            .substringBefore(" ·")
            .trim()
            .removeSuffix(TRUNCATED_MARK)
            .trim()
            .takeIf { it.isNotEmpty() && it != "（无）" }


    /** 某一行的记录 id；不是记录行时为 null。 */
    private fun lineId(line: String): Long? =
        RECORD_LINE.find(line)?.groupValues?.get(2)?.toLongOrNull()

    private fun tailCount(text: String): Int =
        TAIL_COUNT.find(text)?.groupValues?.get(1)?.toInt()
            ?: throw AssertionError("文件里没有尾部「实际导出条数」，说明导出没有正常收尾")

    private fun tailSnapshotCount(text: String): Int =
        TAIL_SNAPSHOT_COUNT.find(text)?.groupValues?.get(1)?.toInt()
            ?: throw AssertionError("文件里没有尾部「快照记录数」")

    /** 头部两个计数：第一个是**快照记录数**，第二个是同一事务内取的全库 `COUNT(*)`。 */
    private fun headerSnapshotCount(text: String): Int = headerCounts(text).first

    private fun headerDatabaseTotal(text: String): Int = headerCounts(text).second

    private fun headerCounts(text: String): Pair<Int, Int> {
        val match = HEADER_COUNTS.find(text)
            ?: throw AssertionError("文件头没有「快照记录数 / 全库 COUNT(*)」这一行")
        return match.groupValues[1].toInt() to match.groupValues[2].toInt()
    }

    // ── 造数据 ─────────────────────────────────────────────────

    /**
     * 绕过仓库直接插行批量铺量（保留策略的验证另走仓库）。
     *
     * @return 下标 → 插入后拿到的主键 id，用来核对导出的集合。
     */
    private suspend fun insertRows(
        count: Int,
        packageName: String = WECHAT,
        baseTime: Long = BASE_TIME,
        stageFor: (Int) -> String? = { null },
        captureIdFor: (Int) -> String? = { "cap-row-$it" },
        kindFor: (Int) -> String = { DebugNotificationEntity.KIND_NOTIFICATION },
    ): Map<Int, Long> {
        val dao = db.debugNotificationDao()
        val ids = LinkedHashMap<Int, Long>()
        db.withTransaction {
            repeat(count) { i ->
                val postTime = baseTime + i
                val kind = kindFor(i)
                val title = if (kind == DebugNotificationEntity.KIND_NOTIFICATION) "微信支付" else "阶段事件 $i"
                val text = if (kind == DebugNotificationEntity.KIND_NOTIFICATION) "正文 $i" else "细节 $i"
                ids[i] = dao.insert(
                    DebugNotificationEntity(
                        // 指纹**按生产算法算**：测试自己拼一个假指纹会让「同一通知重投 → 合并」
                        // 这条路径在测试里根本走不到（仓库按真指纹查，查不到就新插一行）。
                        fingerprint = Fingerprint.of(
                            packageName,
                            "key-$packageName-$i",
                            postTime.toString(),
                            title,
                            text,
                        ),
                        packageName = packageName,
                        notificationKey = "key-$packageName-$i",
                        notificationId = i,
                        postTime = postTime,
                        flags = 0,
                        isGroupSummary = false,
                        notificationGroup = null,
                        groupKey = null,
                        channelId = null,
                        title = title,
                        text = text,
                        subText = null, bigText = null, summaryText = null, infoText = null,
                        template = null, textLines = null, formattedText = null, aggregatedCount = null,
                        extras = null, looksLikePayment = false, matchedKeywords = null,
                        createdAt = postTime,
                        captureId = captureIdFor(i),
                        version = 1,
                        stage = stageFor(i) ?: if (kind == DebugNotificationEntity.KIND_NOTIFICATION) "已入账" else null,
                        kind = kind,
                        firstSeenAt = postTime, lastSeenAt = postTime,
                    ),
                )
            }
        }
        return ids
    }

    /** 走仓库的真实写入路径（只有它才知道长度上限与截断标记该怎么算）。 */
    private fun notification(
        text: String,
        key: String,
        postTime: Long = clock,
        title: String = "微信支付",
        extras: Map<String, String> = emptyMap(),
    ): NormalizedNotification = NotificationNormalizer.normalize(        NotificationData(
            packageName = WECHAT,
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
            extras = extras,
        ),
    )

    /** 写到 [limit] 字节之后失败**一次**，之后恢复：模拟可重试的写入故障。 */
    private class FailOnceAfter(
        private val delegate: OutputStream,
        private val limit: Int,
    ) : OutputStream() {
        private var written = 0
        private var failed = false

        override fun write(b: Int) {
            guard()
            delegate.write(b)
            written++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            guard()
            delegate.write(b, off, len)
            written += len
        }

        private fun guard() {
            if (written >= limit && !failed) {
                failed = true
                throw IOException("No space left on device")
            }
        }

        override fun flush() = delegate.flush()

        override fun close() = delegate.close()
    }

    companion object {
        private const val TAG = "AutoLedgerExportPerf"
        private const val BASE_TIME = 1_790_000_000_000L
        private const val WECHAT = "com.tencent.mm"
        private const val ALIPAY = "com.eg.android.AlipayGphone"
        private const val UPDATED_STAGE = "导出期间被改写的阶段"
        private const val EMPTY = "（空）"

        /** 导出在**字段值里**写的截断声明（行首那一行也有一份）。 */
        private const val TRUNCATED_MARK = "（已截断）"

        /** 一条记录的起始行。导出不会把 `[通知] id=` 写进正文里，所以行首匹配是可靠的。 */
        private val RECORD_LINE = Regex("""^\[(通知|系统事件|页面诊断)\] id=(\d+)""", RegexOption.MULTILINE)

        private val TAIL_COUNT = Regex("""实际导出条数：(\d+)""")

        private val TAIL_SNAPSHOT_COUNT = Regex("""快照记录数：(\d+)""")

        private val HEADER_COUNTS = Regex("""快照记录数：(\d+) 条（同一事务内取的全库 COUNT\(\*\)=(\d+) 条）""")
    }
}
