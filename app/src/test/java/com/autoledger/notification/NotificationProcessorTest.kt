package com.autoledger.notification

import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.repository.SaveOutcome
import com.autoledger.data.model.NotificationData
import com.autoledger.settings.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class NotificationProcessorTest {

    /** 总是判「需要人工确认」的解析器，用来验证 NeedsReview 这条分支。 */
    private val needsReviewParser = object : PaymentParser {
        override val id = "needs-review"
        override val version = 1
        override val packages = setOf("com.tencent.mm")
        override val displayName = "测试来源"
        override fun isEnabled(settings: AppSettings) = true
        override fun handles(packageName: String) = packageName == "com.tencent.mm"
        override fun parse(notification: NormalizedNotification) = ParseResult.NeedsReview(
            parserId = id,
            parserVersion = version,
            reason = "测试用：金额被截断",
            amount = null,
            transactionType = null,
            merchant = null,
            occurredAt = notification.source.postTime,
            confidence = ParseConfidence.LOW,
        )
    }

    private val sample = NotificationData(
        packageName = "com.tencent.mm",
        notificationKey = "sample-key",
        notificationId = -656511598,
        postTime = 1790064000000,
        flags = 0,
        group = null,
        groupKey = null,
        channelId = null,
        title = "微信支付",
        text = "[11条]微信支付: 已支付¥9.00",
        subText = null,
        bigText = null,
        summaryText = null,
        infoText = null,
        template = null,
        textLines = emptyList(),
        extras = emptyMap(),
    )
    private val events = mutableListOf<String>()
    private val raw = mutableListOf<NormalizedNotification>()
    private var writes = 0
    private var saveFailure: Exception? = null
    private var logFailure: Exception? = null
    private var outcome = SaveOutcome.SAVED
    private val pendings = mutableListOf<ParseResult.NeedsReview>()
    private var pendingAccepted = true
    private val processor = NotificationProcessor(
        record = { data, _, _, _ -> logFailure?.let { throw it }; raw += data },
        save = { _, _ ->
            writes++
            saveFailure?.let { throw it }
            outcome
        },
        savePending = { review, _ -> pendings += review; pendingAccepted },
        event = { title, detail, _ -> events += "$title $detail" },
        reportFailure = {},
    )

    @Test fun saveFailureDoesNotHideOriginalNotification() = runBlocking {
        saveFailure = IllegalStateException("private detail")
        processor.process(sample.packageName, AppSettings()) { sample }
        assertEquals(listOf(sample), raw.map { it.source })
        assertTrue(events.any { it.contains("记账失败") && it.contains("IllegalStateException") })
        assertFalse(events.any { it.contains("private detail") })
    }

    @Test fun diagnosticFailureDoesNotPreventAccounting() = runBlocking {
        logFailure = IllegalStateException("log write failed")
        processor.process(sample.packageName, AppSettings()) { sample }
        assertEquals(1, writes)
        assertTrue(events.any { it.contains("记账成功") })
    }

    @Test fun debugDisabledStillSavesWithoutRecordingContent() = runBlocking {
        // 调试模式只控制日志与诊断，绝不能控制是否记这笔账。
        processor.process(sample.packageName, AppSettings(debugModeEnabled = false)) { sample }
        assertEquals(1, writes)
        assertTrue(raw.isEmpty())
        assertTrue(events.isEmpty())
    }

    @Test fun disabledSwitchesAreVisibleWithoutExtractingContent() = runBlocking {
        listOf(AppSettings(autoLedgerEnabled = false), AppSettings(wechatListeningEnabled = false)).forEach { settings ->
            processor.process(sample.packageName, settings) { error("must not read notification") }
        }
        assertEquals(0, writes)
        assertEquals(2, events.count { it.contains("已跳过") })
    }

    @Test fun normalChatLeavesOnlyContentFreeDiagnostic() = runBlocking {
        processor.process(sample.packageName, AppSettings()) { sample.copy(title = "private-name", text = "private-message") }
        assertTrue(raw.isEmpty())
        assertEquals(0, writes)
        assertTrue(events.single().contains("未命中支付关键词"))
        assertFalse(events.single().contains("private"))
    }

    @Test fun explicitAllLogsAllowsNormalChatWithoutCreatingBill() = runBlocking {
        processor.process(sample.packageName, AppSettings(logAllWeChatNotifications = true)) { sample.copy(title = "聊天", text = "测试") }
        assertEquals(1, raw.size)
        assertEquals(0, writes)
        // 明确不是交易的通知不写诊断事件：给每条聊天消息都写一条会把日志冲掉。
        assertTrue(events.none { it.contains("记账成功") })
    }

    @Test fun unknownPaymentIsLoggedWithoutInventingAParser() = runBlocking {
        // 标题仍是「微信支付」，但正文不是已验证的格式 → Unknown，保留原文供研究，不入账。
        processor.process(sample.packageName, AppSettings()) { sample.copy(text = "微信支付: 未知支付格式") }
        assertEquals(1, raw.size)
        assertEquals(0, writes)
        assertTrue(events.any { it.contains("解析器无法判断") })
    }

    @Test fun duplicateNotificationHasAnExplicitOutcome() = runBlocking {
        outcome = SaveOutcome.DUPLICATE
        processor.process(sample.packageName, AppSettings()) { sample }
        assertTrue(events.any { it.contains("重复通知") })
    }

    @Test fun otherPackagesNeverReachExtractionOrStorage() = runBlocking {
        processor.process("com.android.shell", AppSettings(logAllWeChatNotifications = true)) { error("must not read") }
        assertEquals(0, writes)
        assertTrue(events.isEmpty())
        assertTrue(raw.isEmpty())
    }

    @Test fun cancellationIsNotReportedAsAccountingFailure() = runBlocking {
        saveFailure = CancellationException("cancelled")
        try {
            processor.process(sample.packageName, AppSettings()) { sample }
            fail("Cancellation must propagate")
        } catch (_: CancellationException) { }
        assertTrue(events.isEmpty())
    }

    @Test fun recordReceivesNormalizedTextAndAggregationCount() = runBlocking {
        processor.process(sample.packageName, AppSettings()) { sample }
        val logged = raw.single()
        assertEquals("微信支付: 已支付¥9.00", logged.body)
        assertEquals(11, logged.aggregatedCount)
        assertEquals("[11条]微信支付: 已支付¥9.00", logged.rawBody)
    }

    @Test fun contentFreeDiagnosticCarriesStructureButNoText() = runBlocking {
        val grouped = sample.copy(
            title = "聊天",
            text = "私人消息内容",
            flags = NotificationData.FLAG_GROUP_SUMMARY,
            groupKey = "0|com.tencent.mm|-1|null|10310",
            channelId = "chat_channel",
        )
        processor.process(sample.packageName, AppSettings()) { grouped }

        // 这条摘要读不出金额 → 展开（没有同组子通知）→ 再按它自身证据解析一次，
        // 所以诊断有两条（聚合事件 + 解析事件）。它们都必须是**不带正文**的。
        val line = events.first { it.contains("聚合摘要=") }
        assertTrue(line.contains("聚合摘要=true"))
        assertTrue(line.contains("groupKey=有"))
        assertTrue(line.contains("channelId=chat_channel"))
        // groupKey 的值本身不是要找的答案，只记有无，别把无关细节收进来。
        assertFalse(line.contains("10310"))
        assertFalse("任何一条诊断都不该带正文", events.any { it.contains("私人消息内容") })
    }

    @Test fun needsReviewGoesToPendingAndNotToTheBills() = runBlocking {
        // 标题是「微信支付」但正文不是已验证格式 → Unknown；这里换个角度，
        // 用一个会产出 NeedsReview 的场景验证落库路径。
        val needsReview = NotificationProcessor(
            record = { _, _, _, _ -> },
            save = { _, _ -> writes++; SaveOutcome.SAVED },
            savePending = { review, _ -> pendings += review; true },
            event = { title, detail, _ -> events += "$title $detail" },
            reportFailure = {},
            registry = ParserRegistry(listOf(needsReviewParser)),
        )
        needsReview.process(sample.packageName, AppSettings()) { sample }
        assertEquals(1, pendings.size)
        assertEquals(0, writes)
        assertTrue(events.any { it.contains("待确认") })
    }

    @Test fun aPendingThatIsAlreadyKnownDoesNotPretendToBeNew() = runBlocking {
        pendingAccepted = false
        val needsReview = NotificationProcessor(
            record = { _, _, _, _ -> },
            save = { _, _ -> writes++; SaveOutcome.SAVED },
            savePending = { review, _ -> pendings += review; pendingAccepted },
            event = { title, detail, _ -> events += "$title $detail" },
            reportFailure = {},
            registry = ParserRegistry(listOf(needsReviewParser)),
        )
        needsReview.process(sample.packageName, AppSettings()) { sample }
        assertTrue(events.any { it.contains("已有待确认项") })
    }

    @Test fun ordinaryNotificationIsReportedAsNotGrouped() = runBlocking {
        processor.process(sample.packageName, AppSettings()) { sample }
        assertTrue(events.any { it.contains("聚合摘要=false") })
    }

    // ── 支付宝链路追踪（只对支付宝来源、只在调试模式下产出）──

    private fun alipayNotification(
        text: String?,
        flags: Int = 0,
        groupKey: String? = null,
    ) = NotificationData(
        packageName = AlipayParser.PACKAGE,
        notificationKey = "0|${AlipayParser.PACKAGE}|2|null|10001",
        notificationId = 2,
        postTime = 1790064000000,
        flags = flags,
        group = null,
        groupKey = groupKey,
        channelId = null,
        title = "支付宝",
        text = text,
        subText = null,
        bigText = null,
        summaryText = null,
        infoText = null,
        template = null,
        textLines = emptyList(),
        extras = emptyMap(),
    )

    @Test fun alipayTraceCoversEveryStageOfAConfirmedPayment() = runBlocking {
        processor.process(AlipayParser.PACKAGE, AppSettings()) {
            alipayNotification("付款成功 ¥12.30")
        }

        assertTrue(events.any { it.startsWith(AlipayTrace.SOURCE_ACCEPTED) })
        assertTrue(events.any { it.startsWith(AlipayTrace.RECEIVED) })
        assertTrue(events.any { it.startsWith(AlipayTrace.PARSER_DISPATCHED) })
        assertTrue(events.any { it.startsWith(AlipayTrace.PARSE_CONFIRMED) })
        assertTrue(events.any { it.startsWith(AlipayTrace.PERSISTED) })
    }

    @Test fun alipayTraceNeverCarriesNotificationContent() = runBlocking {
        processor.process(AlipayParser.PACKAGE, AppSettings()) {
            alipayNotification("私人商户名称 付款成功 ¥12.30")
        }

        // trace 的 detail 只允许字段名 / 哈希 / 长度，正文与商户绝不能出现。
        assertTrue(events.none { it.contains("私人商户名称") })
    }

    @Test fun alipayPreFilterRejectionIsTracedWhenToggleOff() = runBlocking {
        processor.process(AlipayParser.PACKAGE, AppSettings(alipayListeningEnabled = false)) {
            error("must not read notification")
        }

        assertTrue(
            events.any {
                it.startsWith(AlipayTrace.PRE_FILTER_REJECTED) && it.contains(AlipayTrace.SOURCE_TOGGLE_OFF)
            },
        )
        assertTrue(events.none { it.startsWith(AlipayTrace.RECEIVED) })
    }

    @Test fun weChatNotificationsLeaveNoAlipayTrace() = runBlocking {
        processor.process(sample.packageName, AppSettings()) { sample }

        assertTrue(events.none { it.startsWith("ALIPAY_") })
    }

    @Test fun alipayGroupSummaryWithoutChildrenIsTraced() = runBlocking {
        processor.process(AlipayParser.PACKAGE, AppSettings()) {
            alipayNotification(
                "[3条]支付宝",
                flags = NotificationData.FLAG_GROUP_SUMMARY,
                groupKey = "0|${AlipayParser.PACKAGE}|-1|null|10002",
            )
        }

        assertTrue(
            events.any {
                it.startsWith(AlipayTrace.GROUP_SUMMARY) && it.contains(AlipayTrace.GROUP_SUMMARY_EMPTY)
            },
        )
        assertEquals(0, writes)
    }

    @Test fun duplicateAlipayPersistIsTracedAsDedupDrop() = runBlocking {
        outcome = SaveOutcome.DUPLICATE
        processor.process(AlipayParser.PACKAGE, AppSettings()) {
            alipayNotification("付款成功 ¥12.30")
        }

        assertTrue(
            events.any {
                it.startsWith(AlipayTrace.DEDUP_DROPPED) && it.contains(AlipayTrace.DEDUP_MATCH)
            },
        )
        assertTrue(events.none { it.startsWith(AlipayTrace.PERSISTED) })
    }

    // ── 聚合：读取失败 / 被筛掉 / 稍晚到达 ──

    private fun groupedSummary() = NotificationData(
        packageName = AlipayParser.PACKAGE,
        notificationKey = "alipay-summary",
        notificationId = 3001,
        postTime = 1790064000000,
        flags = NotificationData.FLAG_GROUP_SUMMARY,
        group = null,
        groupKey = "0|${AlipayParser.PACKAGE}|-1|null|10003",
        channelId = null,
        title = "支付宝",
        text = "[3条]支付宝",
        subText = null, bigText = null, summaryText = null, infoText = null, template = null,
        textLines = emptyList(), extras = emptyMap(),
    )

    private fun groupedProcessor(
        siblings: (NotificationData) -> SiblingSnapshot,
        retries: Int = 0,
    ) = NotificationProcessor(
        record = { data, _, _, _ -> raw += data },
        save = { _, _ -> writes++; SaveOutcome.SAVED },
        savePending = { _, _ -> true },
        event = { title, detail, _ -> events += "$title $detail" },
        reportFailure = {},
        activeSiblings = siblings,
        childRetries = retries,
    )

    @Test fun aSystemReadFailureIsNotReportedAsMissingChildren() = runBlocking {
        // 「同组里没有别的通知」和「这次没读到」是两件事，排查方向完全不同。
        groupedProcessor({ SiblingSnapshot.failed() }).process(AlipayParser.PACKAGE, AppSettings()) { groupedSummary() }

        assertTrue(events.any { it.contains("读取同组通知失败") })
        assertTrue(
            events.any {
                it.startsWith(AlipayTrace.GROUP_SUMMARY) && it.contains(AlipayTrace.GROUP_SUMMARY_READ_FAILED)
            },
        )
        assertTrue(events.none { it.contains("同组里没有可用的支付子通知") })
    }

    @Test fun existingButFilteredChildrenAreReportedWithTheirReason() = runBlocking {
        val child = alipayNotification("领取优惠券立减5元", flags = 0, groupKey = groupedSummary().groupKey)
        groupedProcessor({ SiblingSnapshot.ok(listOf(child)) }).process(AlipayParser.PACKAGE, AppSettings()) { groupedSummary() }

        assertTrue(events.any { it.contains("同组子通知被筛掉") })
        // 数字必须对得上：兄弟 1 条、保留 0 条、筛掉的原因与数量都要写进诊断。
        val line = events.first { it.contains("同组子通知=1") }
        assertTrue(line.contains("保留=0"))
        assertTrue("筛掉的原因必须写进诊断", line.contains(GroupedNotificationResolver.REJECT_NOISE))
        assertTrue(
            events.any {
                it.startsWith(AlipayTrace.GROUP_SUMMARY) && it.contains(AlipayTrace.GROUP_SUMMARY_CHILDREN_FILTERED)
            },
        )
    }

    @Test fun childrenArrivingLateAreRetriedButOnlyWithinTheLimit() = runBlocking {
        // 子通知可能比摘要晚到：重试能救回来；同时必须**有上限**，不能变成轮询。
        val child = alipayNotification(
            "付款成功 ¥12.30",
            flags = 0,
            groupKey = groupedSummary().groupKey,
        )
        var calls = 0
        val late = groupedProcessor({ SiblingSnapshot.ok(if (calls++ == 0) emptyList() else listOf(child)) }, retries = 2)
        late.process(AlipayParser.PACKAGE, AppSettings()) { groupedSummary() }

        assertEquals("只有一条子通知 → 只入账一次", 1, writes)
        assertEquals("读了两次：第一次空、第二次补上", 2, calls)
    }

    @Test fun anAlwaysEmptyGroupNeverPollsForever() = runBlocking {
        var calls = 0
        val never = groupedProcessor({ SiblingSnapshot.ok(emptyList()); calls++ ; SiblingSnapshot.ok() }, retries = 3)
        never.process(AlipayParser.PACKAGE, AppSettings()) { groupedSummary() }

        // 首次读取 + 至多 retries 次 → 读取次数有上界。
        assertTrue("读了 ${calls} 次，超出了上限", calls <= 1 + 3)
        assertTrue(events.any { it.contains("同组里没有可用的支付子通知") })
    }


}
