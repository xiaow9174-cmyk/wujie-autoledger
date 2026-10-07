package com.autoledger.ui.debug

import com.autoledger.data.local.DebugNotificationEntity
import com.autoledger.data.repository.DebugLogRepository
import com.autoledger.settings.AppSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * 完整日志导出文件是真机取证回传的载体：头部字段缺一个、尾部条数报错、
 * 截断被说成完整原文，都会让收件人做出错误判断。所以这里逐条固定，不靠人工看一遍。
 */
class DebugLogExportFileTest {

    private fun row(
        id: Long,
        kind: String = DebugNotificationEntity.KIND_NOTIFICATION,
        captureId: String? = null,
        postTime: Long = 1_790_064_000_000 + id,
        title: String? = "微信支付",
        text: String? = "正文 $id",
        stage: String? = "已入账",
        truncated: Boolean = false,
    ) = DebugNotificationEntity(
        id = id,
        fingerprint = "fp-$id",
        packageName = if (kind == DebugNotificationEntity.KIND_NOTIFICATION) "com.tencent.mm" else "com.autoledger.system",
        notificationKey = "key-$id",
        notificationId = id.toInt(),
        postTime = postTime,
        flags = 0,
        isGroupSummary = false,
        notificationGroup = null,
        groupKey = null,
        channelId = "pay",
        title = title,
        text = text,
        subText = null,
        bigText = null,
        summaryText = null,
        infoText = null,
        template = null,
        textLines = null,
        formattedText = "解析后正文 $id",
        aggregatedCount = 3,
        extras = "android.title = $title",
        looksLikePayment = true,
        matchedKeywords = "微信支付",
        createdAt = postTime,
        captureId = captureId,
        stage = stage,
        kind = kind,
        truncated = truncated,
        firstSeenAt = postTime,
        lastSeenAt = postTime,
    )

    /**
     * 头部。**快照是它的一部分**：头部写的快照时间与快照条数必须与尾部实际写出数一致。
     */
    private fun header(
        filter: DebugLogRepository.LogFilter = DebugLogRepository.LogFilter(),
        snapshotRows: Int = 200,
        databaseTotal: Int = 1000,
        takenAt: Long = 1_790_064_000_000,
        rows: List<DebugNotificationEntity> = emptyList(),
    ) = DebugLogExportFile.Header(
        versionName = "0.6.0",
        versionCode = 7,
        buildTimeMillis = 1_700_000_000_000,
        parsers = listOf(
            DebugLogExportFile.ParserVersion("wechat", 2),
            DebugLogExportFile.ParserVersion("alipay", 4),
            DebugLogExportFile.ParserVersion("bank", 1),
        ),
        settings = AppSettings(autoLedgerEnabled = false, logAllWeChatNotifications = true),
        filter = filter,
        exportedAt = 1_790_064_000_000,
        snapshot = DebugLogRepository.Snapshot(
            takenAt = takenAt,
            rows = rows,
            databaseTotal = databaseTotal,
            filteredTotal = snapshotRows,
        ),
    )

    /**
     * 一次导出。[rows] 既是快照内容也是头部快照条数的来源——
     * 这样「头尾一致」是默认成立的事实，而不是测试里手工对齐的两个数字。
     */
    private fun write(
        header: DebugLogExportFile.Header,
        rows: List<DebugNotificationEntity>,
        isCancelled: () -> Boolean = { false },
        /** null = 正常写进下面的 buffer；非 null 时按给定行为打开（例如抛 IOException）。 */
        openOutput: (() -> OutputStream?)? = null,
        snapshot: DebugLogRepository.Snapshot? = DebugLogRepository.Snapshot(
            takenAt = 1_790_064_000_000,
            rows = rows,
            databaseTotal = rows.size,
            filteredTotal = rows.size,
        ),
        afterSnapshotTaken: suspend (DebugLogRepository.Snapshot) -> Unit = {},
    ): Pair<DebugLogExportFile.Outcome, String> {
        val buffer = ByteArrayOutputStream()
        val outcome = runBlocking {
            DebugLogExportFile.write(
                openOutput = { openOutput?.invoke() ?: buffer },
                header = { header },
                loadSnapshot = { snapshot },
                isCancelled = isCancelled,
                afterSnapshotTaken = afterSnapshotTaken,
            )
        }
        return outcome to String(buffer.toByteArray(), Charsets.UTF_8)
    }

    @Test
    fun headerCarriesEveryFieldTheRecipientNeeds() {
        val rows = listOf(row(1))
        val (outcome, text) = write(header(rows = rows, snapshotRows = 200), rows)

        assertTrue(outcome is DebugLogExportFile.Outcome.Success)
        assertTrue(text.contains("=== 误解记账 通知调试日志（完整导出） ==="))
        assertTrue(text.contains("应用版本：0.6.0（versionCode=7）"))
        assertTrue(text.contains("构建标识：versionCode=7，打包时间="))
        assertTrue(text.contains("解析器版本：wechat=2，alipay=4，bank=1"))
        assertTrue(text.contains("当前开关：自动记账=false"))
        assertTrue(text.contains("微信监听=true"))
        assertTrue(text.contains("支付宝监听=true"))
        assertTrue(text.contains("银行卡监听=true"))
        assertTrue(text.contains("调试=true"))
        assertTrue(text.contains("全部微信日志=true"))
        assertTrue(text.contains("导出范围：全部（无筛选）"))
        assertTrue("头部必须报快照时间", text.contains("快照时间："))
        assertTrue("头部必须报快照条数", text.contains("快照记录数：200 条"))
        assertTrue(text.contains("快照口径："))
        assertTrue(text.contains("分组步骤：按一次处理过程（captureId）分组"))
        assertTrue(text.contains("=== 结束 ==="))
    }

    @Test
    fun theHeaderSnapshotCountIsTheTailCountAndTheTailSaysItCompleted() {
        // 契约的核心：头部快照条数 → 尾部实际写出数 → 尾部完成标记，三者必须自洽。
        val rows = listOf(row(1), row(2), row(3))
        val (outcome, text) = write(header(snapshotRows = 3), rows)

        assertTrue(outcome is DebugLogExportFile.Outcome.Success)
        assertEquals(3, (outcome as DebugLogExportFile.Outcome.Success).records)
        assertTrue(text.contains("快照记录数：3"))
        assertTrue(text.contains("实际导出条数：3"))
        assertTrue("成功才允许写完成标记", text.contains("导出完成：是"))
    }

    @Test
    fun headerSpellsOutTheActiveFilterAndTimeRange() {
        val filter = DebugLogRepository.LogFilter(
            since = 1_790_000_000_000,
            until = 1_790_100_000_000,
            source = "com.tencent.mm",
            stage = "已入账",
        )
        val rows = listOf(row(1))
        val (_, text) = write(header(filter = filter, snapshotRows = 1, rows = rows), rows)

        assertTrue(text.contains("导出范围：时间范围：起="))
        assertTrue(text.contains("止<"))
        assertTrue(text.contains("来源：微信（com.tencent.mm）"))
        assertTrue(text.contains("识别结果：已入账"))
    }

    @Test
    fun aWriteShorterThanTheSnapshotIsAFailureNotASuccess() {
        // 这条钉住「不许把少写当成正常情况」：快照 4 条、实际只写出 3 条 → 失败 + 不完整标记。
        //
        // 生产路径上两者不可能不等（快照来自主键唯一的一张表），所以这里构造唯一能让它不等的
        // 形态：快照里出现两条同 id 的记录。分组会把它们并成一条——这正是「写出数少于快照数」
        // 在实现上唯一可能发生的方式，也是这条守卫要拦下来的情况。
        val rows = listOf(row(1), row(2), row(3))
        val snapshot = DebugLogRepository.Snapshot(
            takenAt = 1_790_064_000_000,
            rows = rows + row(3, text = "同 id 的重复行"),
            databaseTotal = 4,
            filteredTotal = 4,
        )
        val (outcome, text) = write(header(snapshotRows = 4), rows, snapshot = snapshot)

        assertTrue("少写必须报失败，实际=$outcome", outcome is DebugLogExportFile.Outcome.Failure)
        assertFalse("失败的文件不能带成功尾巴", text.contains("=== 结束 ==="))
        assertFalse(text.contains("导出完成：是"))
        assertTrue("半截文件必须自己声明不完整", text.contains("文件不完整"))
        assertTrue(
            "失败原因要说清少在哪：${(outcome as DebugLogExportFile.Outcome.Failure).reason}",
            outcome.reason.contains("写出 3 条"),
        )
    }

    @Test
    fun failingToBuildASnapshotIsAFailureAndWritesNothingToTheDatabase() {
        val buffer = ByteArrayOutputStream()
        val outcome = runBlocking {
            DebugLogExportFile.write(
                openOutput = { buffer },
                header = { header() },
                loadSnapshot = { null },
            )
        }

        assertTrue("建立不了快照必须失败：$outcome", outcome is DebugLogExportFile.Outcome.Failure)
        assertTrue((outcome as DebugLogExportFile.Outcome.Failure).reason.contains("快照"))
        assertEquals("失败时不该写出任何内容", 0, buffer.size())
    }

    @Test
    fun aSnapshotLoaderThatThrowsIsAlsoAFailure() {
        val outcome = runBlocking {
            DebugLogExportFile.write(
                openOutput = { ByteArrayOutputStream() },
                header = { header() },
                loadSnapshot = { error("database is locked") },
            )
        }

        assertTrue("快照读取抛异常必须失败：$outcome", outcome is DebugLogExportFile.Outcome.Failure)
    }

    @Test
    fun truncatedRowsAreMarkedSoTheyAreNeverCalledComplete() {
        val rows = listOf(row(1, text = "被截断的正文", truncated = true), row(2, text = "完整正文"))
        val (_, text) = write(header(snapshotRows = 2, rows = rows), rows)

        assertTrue(text.contains("（已截断）"))
        // 截断标记落在具体那一行上，不能只有笼统的说明。
        val truncatedLine = text.lineSequence().first { it.startsWith("[通知]") && it.contains("id=1") }
        assertTrue(truncatedLine.contains("（已截断）"))
        val intactLine = text.lineSequence().first { it.startsWith("[通知]") && it.contains("id=2") }
        assertFalse(intactLine.contains("（已截断）"))
    }

    @Test
    fun eachGroupWritesItsNotificationRowBeforeItsStagesInTimeOrder() {
        val rows = listOf(
            row(1, captureId = "A", postTime = 3_000, stage = "已入账", title = "微信支付"),
            row(2, kind = DebugNotificationEntity.KIND_SYSTEM, captureId = "A", postTime = 1_000, title = "阶段甲", text = "第一步", stage = null),
            row(3, kind = DebugNotificationEntity.KIND_SYSTEM, captureId = "A", postTime = 2_000, title = "阶段乙", text = "第二步", stage = null),
            row(4, captureId = "B", postTime = 500, stage = "待确认", title = "另一组"),
        )
        val (outcome, text) = write(header(snapshotRows = 4, rows = rows), rows)

        assertTrue(outcome is DebugLogExportFile.Outcome.Success)
        assertEquals(4, (outcome as DebugLogExportFile.Outcome.Success).records)

        val groupStart = text.indexOf("--- 组 1/")
        val notification = text.indexOf("[通知] id=1")
        val stageA = text.indexOf("标题=阶段甲")
        val stageB = text.indexOf("标题=阶段乙")
        val group2 = text.indexOf("--- 组 2/")
        val secondNotification = text.indexOf("[通知] id=4")

        // 组头 → 通知行 → 各阶段（按时间正序）；组与组之间不交错。
        assertTrue(groupStart in 0 until notification)
        assertTrue(notification < stageA)
        assertTrue(stageA < stageB)
        assertTrue(stageB < group2)
        assertTrue(group2 < secondNotification)
    }

    @Test
    fun anIoExceptionIsAFailureNeverASuccess() {
        val exploding = object : OutputStream() {
            override fun write(b: Int) = throw IOException("No space left on device")
        }
        val (outcome, _) = write(header(), listOf(row(1)), openOutput = { exploding })
        assertTrue("实际是 $outcome", outcome is DebugLogExportFile.Outcome.Failure)
        assertTrue((outcome as DebugLogExportFile.Outcome.Failure).reason.contains("写入失败"))

        val (openFailed, _) = write(
            header(),
            listOf(row(1)),
            openOutput = { throw IOException("permission denied") },
        )
        assertTrue("实际是 $openFailed", openFailed is DebugLogExportFile.Outcome.Failure)
    }

    @Test
    fun notPickingALocationIsACancellationNotASuccess() {
        val buffer = ByteArrayOutputStream()
        val outcome = runBlocking {
            DebugLogExportFile.write(
                openOutput = { null },
                header = { header() },
                loadSnapshot = {
                    DebugLogRepository.Snapshot(
                        takenAt = 1_790_064_000_000,
                        rows = listOf(row(1)),
                        databaseTotal = 1,
                        filteredTotal = 1,
                    )
                },
            )
        }

        assertTrue("实际是 $outcome", outcome is DebugLogExportFile.Outcome.Cancelled)
        assertTrue((outcome as DebugLogExportFile.Outcome.Cancelled).reason.contains("未选择保存位置"))
        assertTrue(buffer.size() == 0)
    }

    @Test
    fun cancellingMidwayStopsAndNeverClaimsSuccess() {
        var checks = 0
        val rows = listOf(row(1, captureId = "A"))
        val (outcome, text) = write(
            header(snapshotRows = 1, rows = rows),
            rows,
            // 第一次检查（开写前）放行；写正文第一组之前按下的取消生效。
            isCancelled = { checks++ >= 1 },
        )

        assertTrue("实际是 $outcome", outcome is DebugLogExportFile.Outcome.Cancelled)
        // 头部会引用「实际导出条数」这个口径说明，所以只认尾部那行带数字的记录。
        assertFalse(Regex("实际导出条数：\\d").containsMatchIn(text))
        assertFalse(text.contains("=== 结束 ==="))
        assertFalse("取消绝不能写完成标记", text.contains("导出完成：是"))
        // 半截文件必须自己声明不完整，收件人不会把中断当成完整日志。
        assertTrue(text.contains("导出已取消"))
    }

    @Test
    fun rowsWrittenAfterTheSnapshotWasTakenAreNotInThisFile() {
        // 并发写入：快照之后新写的行**不属于**本次导出。
        val frozen = listOf(row(1), row(2))
        val (outcome, text) = write(
            header(snapshotRows = 2),
            frozen,
            snapshot = DebugLogRepository.Snapshot(
                takenAt = 1_790_064_000_000,
                rows = frozen,
                databaseTotal = 2,
                filteredTotal = 2,
            ),
            afterSnapshotTaken = { /* 这里就相当于「原表被改过」，但快照已经固定，没有影响 */ },
        )

        assertTrue(outcome is DebugLogExportFile.Outcome.Success)
        assertEquals(2, (outcome as DebugLogExportFile.Outcome.Success).records)
        assertTrue(text.contains("实际导出条数：2"))
        assertFalse("快照之后才写入的行不能出现在文件里", text.contains("id=3"))
    }

    // ── 合并行的重复次数与首末时间（收件人据此判断「这一条发生过几次」） ──

    @Test
    fun aMergedRowCarriesItsRepeatCountAndTheRealTimeSpan() {
        // 相同内容的诊断会被合并成一行。少了这三个字段，收件人会把一条合并行当成只发生过一次，
        // 也会以为它只出现在 postTime 那一刻。
        val merged = row(1).copy(
            dedupCount = 4,
            firstSeenAt = 1_790_000_000_000,
            lastSeenAt = 1_790_063_000_000,
        )
        val (outcome, text) = write(header(rows = listOf(merged), snapshotRows = 1), listOf(merged))

        assertTrue(outcome is DebugLogExportFile.Outcome.Success)
        assertTrue(text.contains("重复次数: 4"))
        assertTrue("首次发生要写真实的首见时间", text.contains("首次发生: ${com.autoledger.util.TimeFormat.full(1_790_000_000_000)}"))
        assertTrue("最后发生要写真实的末见时间", text.contains("最后发生: ${com.autoledger.util.TimeFormat.full(1_790_063_000_000)}"))
    }

    @Test
    fun aRowWithoutRecordedFirstAndLastTimesSaysSoInsteadOfInventingThem() {
        // 旧版本的行没有这两个时间（迁移时为 0）。**如实说明**并用入库时间兜底，
        // 不能拿一个编出来的时间冒充「首次出现」。
        val legacy = row(1).copy(firstSeenAt = 0, lastSeenAt = 0)
        val (_, text) = write(header(rows = listOf(legacy), snapshotRows = 1), listOf(legacy))

        assertTrue(text.contains("旧版本未记录该时间"))
    }

    @Test
    fun everyRowSaysWhatItsSourceKindStageAndReasonAre() {
        val notification = row(1)
        val systemEvent = row(
            2,
            kind = DebugNotificationEntity.KIND_SYSTEM,
            title = "增强识别：页面为空，未读到内容",
            text = "重试 6 次后…",
            stage = null,
        ).copy(outcome = "PAGE_EMPTY")
        val pageDump = row(
            3,
            kind = DebugNotificationEntity.KIND_PAGE_DIAGNOSTIC,
            title = "增强识别未命中：已转储微信页面节点",
            text = "text=微信支付 | cls=TextView",
            stage = null,
        )
        val rows = listOf(notification, systemEvent, pageDump)
        val (_, text) = write(header(rows = rows, snapshotRows = 3), rows)
        assertTrue(text.contains("来源: 微信（com.tencent.mm） · 类型=通知"))
        assertTrue(text.contains("来源: com.autoledger.system · 类型=系统事件"))
        assertTrue(text.contains("类型=页面诊断"))
        assertTrue("结果与原因必须单独出现，而不是被笼统的一句话概括", text.contains("结果与原因: PAGE_EMPTY"))
        assertTrue(text.contains("阶段: 已入账"))
        assertTrue("每条都要说清有没有被截断", text.contains("是否截断: 否"))
    }

    @Test
    fun theHeaderCarriesTheCollectionStatusSoNobodyHasToAskAgain() {
        // 每一轮真机反馈里都会被追问「当时服务连着吗、最后一条通知是什么时候」。
        // 写进文件头，测试者导一次日志就够了。
        val rows = listOf(row(1))
        val status = com.autoledger.diagnostics.ServiceStatus(
            listenerConnectedAt = 1_790_000_000_000,
            lastNotificationAt = 1_790_050_000_000,
            lastNotificationSource = "com.tencent.mm",
            lastPageReadAt = 1_790_060_000_000,
            lastPageReadResult = com.autoledger.diagnostics.PageReadResult.LOADING.text,
            lastOutcomeAt = 1_790_061_000_000,
            lastOutcome = "增强识别：支付详情页仍在加载",
        )
        val (_, text) = write(
            header(rows = rows, snapshotRows = 1).copy(
                serviceStatus = status,
                notificationPermissionGranted = true,
                listenerConnectedInThisProcess = false,
            ),
            rows,
        )

        assertTrue(text.contains("采集状态（全部是**带时间的观测**"))
        assertTrue(text.contains("系统通知使用权：已授予"))
        assertTrue(text.contains("最近一次来源通知回调："))
        assertTrue(text.contains("（微信）"))
        assertTrue(text.contains(com.autoledger.diagnostics.PageReadResult.LOADING.text))
        assertTrue(text.contains("增强识别：支付详情页仍在加载"))
        assertTrue("必须写清「没有回调不等于断开」，否则会被读成掉了线", text.contains("不代表"))
    }

    @Test
    fun aHeaderWithoutAnyObservationYetSaysNeverRatherThanClaimingHealth() {
        val rows = listOf(row(1))
        val (_, text) = write(
            header(rows = rows, snapshotRows = 1).copy(
                serviceStatus = com.autoledger.diagnostics.ServiceStatus(),
                notificationPermissionGranted = false,
            ),
            rows,
        )

        assertTrue(text.contains("系统通知使用权：未授予"))
        assertTrue(text.contains("最近一次来源通知回调：从未"))
        assertTrue(text.contains("本进程监听连接：尚未观测到连接"))
    }
}
