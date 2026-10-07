package com.autoledger.notification

import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.model.NotificationData
import com.autoledger.data.repository.DebugLogRepository
import com.autoledger.data.repository.SaveOutcome
import com.autoledger.diagnostics.DiagnosticEvent
import com.autoledger.settings.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * 一条通知从「收到」到「记成账」的编排。
 *
 * ## 为什么要有这一层
 *
 * 2026-09-23 的 OPPO 真机只留下一条「监听已连接」事件，没有任何一条微信通知——事后无法判断
 * 是系统没投递、还是投递了但被应用自己弄丢了。根因是当时的记账路径排在原文日志之前，
 * 一旦保存失败就把日志一起跳过。
 *
 * 所以三条链路——**原文日志**、**记账**、**诊断事件**——必须各自失败、各自留痕：
 * 任何一条抛异常都不能吞掉另外两条的证据。
 *
 * ## 来源判断只看解析器注册表
 *
 * 「哪些包名要处理」由 [ParserRegistry] 决定，这里不再维护第二份包名列表——
 * 两份列表迟早会不一致，而那份不一致会表现为「某个渠道的通知永远不记账」这种难查的问题。
 * 未经注册的来源在**读取通知内容之前**就返回，不让别的 App 的通知进入本应用。
 *
 * ## 诊断行的隐私边界
 *
 * 没命中支付关键词的通知（绝大多数是聊天消息）**不保存内容**，只记**结构**：
 * flags、是否聚合摘要、有没有 groupKey、渠道名。这些是元数据，能回答「微信支付通知是不是
 * 被折叠了」「微信有没有单独的支付渠道」，而不会把用户的聊天记录收进来。
 */
class NotificationProcessor(
    private val record: suspend (NormalizedNotification, List<String>, String, String?) -> Unit,
    private val save: suspend (ParseResult.Success, NormalizedNotification) -> SaveOutcome,
    private val savePending: suspend (ParseResult.NeedsReview, NormalizedNotification) -> Boolean,
    /**
     * 写一条诊断。**第三个参数是这次处理过程的 captureId**——同一次捕获的阶段事件
     * 必须能与它的通知行挂到一起，否则「展开后查看各阶段」无从谈起。
     * 与通知无关的事件（服务连接）传 null，作为独立条目展示。
     */
    private val event: suspend (String, String, String?) -> Unit,
    /**
     * 解析出结果后，回填**这次捕获**的识别结果（阶段 + 原因码）。
     * 记录发生在解析之前，所以只能补一次写。
     */
    private val recordOutcome: suspend (String, String, String?) -> Unit = { _, _, _ -> },
    private val reportFailure: (Exception) -> Unit,
    private val registry: ParserRegistry = ParserRegistry.default(),
    /**
     * 取当前系统里同来源的通知，用于聚合摘要的子通知枚举。
     *
     * 做成 lambda 而不是直接持有 `NotificationListenerService`：处理管线不该依赖 Android 服务类，
     * 否则整条链路没法在 JVM 上单测。**默认返回「读取成功但没有兄弟通知」**——
     * 与升级前的行为一致。
     *
     * 返回 [SiblingSnapshot] 而不是裸 list，是为了把**「系统读取失败」**和
     * **「同组里确实没有别的通知」**分开：这两件事的排查方向完全不同。
     */
    private val activeSiblings: (NotificationData) -> SiblingSnapshot = { SiblingSnapshot.ok() },

    /**
     * 子通知可能比摘要**晚一点点**到达（系统先投递摘要位，再投递组内通知）。
     *
     * 只做**有上限**的短暂重试（[childRetries] 次 × [childRetryDelayMs] 毫秒），
     * 绝不无限轮询——聚合摘要会反复出现，一个看门狗循环会变成日志与电量的杀手。
     */
    private val childRetries: Int = DEFAULT_CHILD_RETRIES,
    private val childRetryDelayMs: Long = DEFAULT_CHILD_RETRY_DELAY_MS,
) {

    companion object {
        const val DEFAULT_CHILD_RETRIES = 2
        const val DEFAULT_CHILD_RETRY_DELAY_MS = 400L

        const val STAGE_SAVED = "已入账"
        const val STAGE_PENDING = "待确认"
        const val STAGE_IGNORED = "已忽略"
        const val STAGE_UNKNOWN = "未识别"
    }
    suspend fun process(packageName: String, settings: AppSettings, extract: () -> NotificationData) {
        // 未注册的来源在读取内容之前就放弃，别的 App 的通知不进本应用。
        val parser = registry.parserFor(packageName)
        if (parser == null) {
            traceAlipay(packageName, settings.debugModeEnabled, AlipayTrace.PRE_FILTER_REJECTED, AlipayTrace.PARSER_NOT_SELECTED, "注册表里没有该来源的解析器")
            return
        }

        // 每个来源各有各的开关（微信 / 支付宝 / 银行卡），由解析器自己认领，
        // 这里不再维护「包名 → 开关」的第二份映射。
        if (!settings.autoLedgerEnabled || !parser.isEnabled(settings)) {
            traceAlipay(
                packageName,
                settings.debugModeEnabled,
                AlipayTrace.PRE_FILTER_REJECTED,
                if (!settings.autoLedgerEnabled) AlipayTrace.AUTO_LEDGER_OFF else AlipayTrace.SOURCE_TOGGLE_OFF,
                "自动记账=${settings.autoLedgerEnabled}；来源=${parser.id} 监听=${parser.isEnabled(settings)}",
            )
            if (settings.debugModeEnabled) {
                diagnostic(
                    DiagnosticEvent.NOTIFICATION_SKIPPED.title,
                    "自动记账=${settings.autoLedgerEnabled}；来源=${parser.id} 监听=${parser.isEnabled(settings)}；未读取通知内容",
                )
            }
            return
        }

        val data = try {
            extract()
        } catch (e: Exception) {
            failure(e)
            if (settings.debugModeEnabled) diagnostic(DiagnosticEvent.EXTRACT_FAILED.title, "异常类型=${e.className()}")
            return
        }
        traceAlipay(packageName, settings.debugModeEnabled, AlipayTrace.SOURCE_ACCEPTED, AlipayTrace.OK, "parser=${parser.id}")
        traceAlipay(packageName, settings.debugModeEnabled, AlipayTrace.RECEIVED, AlipayTrace.OK, AlipayTrace.describe(data))

        // 聚合摘要：真实金额可能在同组子通知里。摘要自身**只有在它自己就能认出
        // 恰好一笔交易时**才直接按自身证据处理（见 GroupedNotificationResolver.needsChildren）。
        if (GroupedNotificationResolver.needsChildren(data)) {
            traceAlipay(
                packageName,
                settings.debugModeEnabled,
                AlipayTrace.GROUP_SUMMARY,
                AlipayTrace.OK,
                "摘要读不出单笔交易，展开同组子通知",
            )
            var snapshot = activeSiblings(data)
            var scan = GroupedNotificationResolver.scan(data, snapshot.items)
            // 子通知可能晚到：有上限的短暂重试，不无限轮询。
            var attempt = 0
            while (scan.children.isEmpty() && attempt < childRetries) {
                attempt++
                delay(childRetryDelayMs)
                snapshot = activeSiblings(data)
                scan = GroupedNotificationResolver.scan(data, snapshot.items)
            }

            val detail = "同组子通知=${scan.siblings}；保留=${scan.children.size}；" +
                "筛掉=${scan.rejected.entries.joinToString("/") { "${it.key}×${it.value}" }.ifEmpty { "无" }}；" +
                "${data.reference()}；${data.structure()}"
            // 摘要这次捕获的 id：它的阶段事件与展开出的子通知都挂到它下面，
            // 于是「展开后看到各阶段」有唯一的归属。
            val summaryCapture = DebugLogRepository.captureIdOf(data)
            val traceReason = when {
                !snapshot.readOk -> AlipayTrace.GROUP_SUMMARY_READ_FAILED
                scan.siblings == 0 -> AlipayTrace.GROUP_SUMMARY_EMPTY
                scan.children.isEmpty() -> AlipayTrace.GROUP_SUMMARY_CHILDREN_FILTERED
                else -> AlipayTrace.OK
            }
            traceAlipay(packageName, settings.debugModeEnabled, AlipayTrace.GROUP_SUMMARY, traceReason, detail, summaryCapture)
            if (settings.debugModeEnabled) {
                diagnostic(
                    when {
                        !snapshot.readOk -> DiagnosticEvent.GROUP_READ_FAILED.title
                        scan.siblings == 0 -> DiagnosticEvent.GROUP_EMPTY.title
                        scan.children.isEmpty() -> DiagnosticEvent.GROUP_CHILDREN_FILTERED.title
                        else -> DiagnosticEvent.GROUP_EXPANDED.title
                    },
                    detail,
                    summaryCapture,
                )
            }
            if (scan.children.isEmpty()) {
                // 读取失败、同组没有子通知、或子通知都被筛掉——**都不等于「摘要自身没有证据」**。
                // 交给解析器按它自己的字段判一次：可能是 Ignore（`[3条]支付宝`），
                // 也可能是两条句式的歧义；静默什么都不做才是最坏的结果。
                parseAndPersist(data, settings, parentCaptureId = null)
                return
            }
            // 每条子通知各自走一遍完整解析：它们金额不同、方向可能不同，不能共用一次解析结果。
            scan.children.forEach { child ->
                traceAlipay(packageName, settings.debugModeEnabled, AlipayTrace.CHILD_RESOLVED, AlipayTrace.OK, AlipayTrace.describe(child), summaryCapture)
                parseAndPersist(child, settings, parentCaptureId = summaryCapture)
            }
            return
        }

        parseAndPersist(data, settings, parentCaptureId = null)
    }

    /**
     * 归一化 → 解析 → 落库 / 待确认。
     *
     * 抽成独立方法是因为聚合展开要对**每条子通知**各跑一遍，而它必须与主通知走同一条路径——
     * 两条路径分叉的话，子通知迟早会漏掉某个闸门（比如调试日志的隐私边界）。
     */
    private suspend fun parseAndPersist(data: NotificationData, settings: AppSettings, parentCaptureId: String?) {
        val normalized = NotificationNormalizer.normalize(data)
        val hints = PaymentHint.match(normalized.searchableText)
        val reference = "${data.reference()}；${data.structure()}"
        // 这次捕获的标识：本条通知行与它自己的全部阶段事件共用它。
        val captureId = DebugLogRepository.captureIdOf(data)

        // 是否保存**正文**：
        // - 微信：未命中支付关键词时只留结构与一条提示——微信同时承载私人聊天，
        //   默认保存正文等于把聊天记录收进日志（这条隐私边界不能因为「加诊断」而松动）；
        // - 支付宝 / 银行：整个来源就是支付应用，没有可混淆的私人对话，全部保存——
        //   否则「推广通知为什么被忽略」这类问题在日志里根本查不到。
        val parserId = registry.parserFor(data.packageName)?.id
        val storeContent = settings.logAllWeChatNotifications ||
            hints.isNotEmpty() ||
            parserId != WeChatParser.ID
        if (settings.debugModeEnabled) {
            if (storeContent) {
                try {
                    record(normalized, hints, captureId, parentCaptureId)
                } catch (e: Exception) {
                    failure(e)
                    diagnostic(DiagnosticEvent.LOG_WRITE_FAILED.title, "$reference；异常类型=${e.className()}", captureId)
                }
            } else {
                // 不记录普通聊天内容，仍能判断微信回调确实到达了应用，并留下聚合结构证据。
                diagnostic(DiagnosticEvent.NOTIFICATION_RECEIVED_NO_KEYWORD.title, "$reference；未保存通知内容", captureId)
            }
        }

        val result = try {
            registry.parse(normalized)
        } catch (e: Exception) {
            failure(e)
            if (settings.debugModeEnabled) {
                diagnostic(DiagnosticEvent.PARSE_FAILED.title, "$reference；异常类型=${e.className()}；请保留对应原始通知")
            }
            return
        }
        traceAlipay(data.packageName, settings.debugModeEnabled, AlipayTrace.PARSER_DISPATCHED, AlipayTrace.OK, "parser=${registry.parserFor(data.packageName)?.id ?: "无"}", captureId)
        val (traceStage, traceReason) = AlipayTrace.parseOutcome(result, normalized.searchableText)
        traceAlipay(data.packageName, settings.debugModeEnabled, traceStage, traceReason, "reason=${result.reason}", captureId)
        // 识别结果回填到**这次捕获**的行上：日志页的「识别结果」列就是它。
        if (settings.debugModeEnabled) {
            try {
                recordOutcome(captureId, stageOf(result), codeOf(result))
            } catch (e: Exception) {
                failure(e)
            }
        }

        // 记账与调试模式无关：调试模式只控制日志与诊断，绝不能控制是否记这笔账。
        val debugging = settings.debugModeEnabled
        when (result) {
            is ParseResult.Success -> handleSuccess(result, normalized, reference, debugging)
            is ParseResult.NeedsReview -> handleNeedsReview(result, normalized, reference, debugging)
            is ParseResult.Unknown -> if (debugging) {
                diagnostic(DiagnosticEvent.PARSE_UNKNOWN.title, "${result.reason}；$reference")
            }
            // Ignore 明确不是交易。为每条聊天消息都写一条诊断会把日志冲掉，
            // 而「收到了一条不是支付的通知」这件事上面的接收记录已经覆盖了。
            is ParseResult.Ignore -> Unit
        }
    }

    private suspend fun handleSuccess(
        success: ParseResult.Success,
        notification: NormalizedNotification,
        reference: String,
        debugging: Boolean,
    ) {
        try {
            val outcome = save(success, notification)
            traceAlipay(
                notification.source.packageName,
                debugging,
                if (outcome == SaveOutcome.SAVED) AlipayTrace.PERSISTED else AlipayTrace.DEDUP_DROPPED,
                if (outcome == SaveOutcome.SAVED) AlipayTrace.OK else AlipayTrace.DEDUP_MATCH,
                "outcome=$outcome",
            )
            if (!debugging) return
            diagnostic(
                when (outcome) {
                    SaveOutcome.SAVED -> DiagnosticEvent.TRANSACTION_SAVED.title
                    SaveOutcome.DUPLICATE -> DiagnosticEvent.TRANSACTION_DUPLICATE.title
                },
                reference,
            )
        } catch (e: Exception) {
            failure(e)
            if (debugging) {
                diagnostic(DiagnosticEvent.TRANSACTION_SAVE_FAILED.title, "$reference；异常类型=${e.className()}；请保留对应原始通知")
            }
        }
    }

    /**
     * 解析不完整 → 落待确认，**不进正式账单、不进统计**。
     *
     * 待确认必须落库而不是留在内存里：进程被杀就丢，用户还没来得及看这笔账就消失了。
     */
    private suspend fun handleNeedsReview(
        review: ParseResult.NeedsReview,
        notification: NormalizedNotification,
        reference: String,
        debugging: Boolean,
    ) {
        try {
            val added = savePending(review, notification)
            if (!added) {
                traceAlipay(notification.source.packageName, debugging, AlipayTrace.DEDUP_DROPPED, AlipayTrace.DEDUP_MATCH, "同一通知已有一条待确认")
            }
            if (!debugging) return
            diagnostic(
                if (added) DiagnosticEvent.PENDING_SAVED.title else DiagnosticEvent.PENDING_ALREADY_KNOWN.title,
                "${review.reason}；$reference",
            )
        } catch (e: Exception) {
            failure(e)
            if (debugging) {
                diagnostic(DiagnosticEvent.PENDING_SAVE_FAILED.title, "$reference；异常类型=${e.className()}；请保留对应原始通知")
            }
        }
    }

    /**
     * 支付宝链路分阶段追踪（[AlipayTrace]）。只对支付宝来源、且只在调试模式开启时写事件；
     * 细节只含阶段 / 原因码 / 字段存在清单等**不含通知内容**的信息，隐私边界见 [AlipayTrace]。
     */
    private suspend fun traceAlipay(
        packageName: String,
        enabled: Boolean,
        stage: String,
        reason: String,
        detail: String,
        captureId: String? = null,
    ) {
        if (!enabled || packageName != AlipayParser.PACKAGE) return
        try {
            event(stage, "$reason；$detail", captureId)
        } catch (e: Exception) {
            failure(e)
        }
    }

    private suspend fun diagnostic(title: String, detail: String, captureId: String? = null) {
        try {
            event(title, detail, captureId)
        } catch (e: Exception) {
            failure(e)
        }
    }

    /** 识别结果的阶段名（日志页「识别结果」列显示它）。 */
    private fun stageOf(result: ParseResult): String = when (result) {
        is ParseResult.Success -> STAGE_SAVED
        is ParseResult.NeedsReview -> STAGE_PENDING
        is ParseResult.Ignore -> STAGE_IGNORED
        is ParseResult.Unknown -> STAGE_UNKNOWN
    }

    /** 原因码；不给 code 的解析器（微信 / 银行）留 null。 */
    private fun codeOf(result: ParseResult): String? = when (result) {
        is ParseResult.NeedsReview -> result.code.ifEmpty { null }
        is ParseResult.Ignore -> result.code.ifEmpty { null }
        else -> null
    }

    private fun failure(e: Exception) {
        if (e is CancellationException) throw e
        reportFailure(e)
    }

    private fun NotificationData.reference(): String =
        "notificationId=$notificationId；postTime=$postTime"

    /**
     * 只描述结构，不含任何通知正文。
     *
     * `groupKey` 只记「有/无」而不记值：它内含通知 id 与 uid，对定位聚合问题没有额外帮助，
     * 却是不必要的细节。`channelId` 记值，因为它本身就是渠道名，正是要找的答案之一。
     */
    private fun NotificationData.structure(): String =
        "flags=0x${flags.toString(16)}；聚合摘要=$isGroupSummary；" +
            "groupKey=${if (groupKey.isNullOrBlank()) "无" else "有"}；" +
            "channelId=${channelId ?: "无"}"

    private fun Exception.className(): String = javaClass.simpleName

}

/**
 * 一次「读当前同组通知」的结果。
 *
 * [readOk] 为 false 表示**系统读取失败**（跨进程调用在服务断开时会抛），
 * 它和「读成功但同组里没有别的通知」是两回事：前者要查服务状态，
 * 后者说明这条摘要本来就该自己解释自己。
 */
data class SiblingSnapshot(val readOk: Boolean, val items: List<NotificationData>) {
    companion object {
        fun ok(items: List<NotificationData> = emptyList()) = SiblingSnapshot(true, items)
        fun failed() = SiblingSnapshot(false, emptyList())
    }
}
