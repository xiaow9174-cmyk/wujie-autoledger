package com.autoledger.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.autoledger.AutoLedgerApp
import com.autoledger.BuildConfig
import com.autoledger.capture.AlipayPaymentFlowTracker
import com.autoledger.capture.AlipayPaymentPageExtractor
import com.autoledger.capture.CapturedFinancialEvent
import com.autoledger.capture.CaptureMethod
import com.autoledger.capture.MerchantEvidenceStore
import com.autoledger.capture.NodeSnapshot
import com.autoledger.capture.PageAmounts
import com.autoledger.capture.PageReadClassifier
import com.autoledger.capture.PageReadGate
import com.autoledger.capture.PageReadState
import com.autoledger.capture.PageStatus
import com.autoledger.capture.PaymentEventCorrelator
import com.autoledger.capture.PaymentPageCorrelator
import com.autoledger.capture.PaymentPageEvidence
import com.autoledger.capture.TextNode
import com.autoledger.capture.TransferCompletionCorrelator
import com.autoledger.capture.WeChatPaymentResultExtractor
import com.autoledger.capture.WeChatTransferExtractor
import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.TransactionType
import com.autoledger.diagnostics.DiagnosticEvent
import com.autoledger.diagnostics.PageReadResult
import com.autoledger.notification.AlipayTrace
import com.autoledger.notification.PaymentSignal
import com.autoledger.notification.SourceName
import com.autoledger.settings.AppSettings
import com.autoledger.util.Fingerprint
import com.autoledger.util.MoneyParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 增强识别服务（无障碍）。Android 系统授权是唯一启用状态：服务被系统绑定后自动工作，
 * 不再叠加 App 内部的第二层启用状态。
 *
 * 只做只读 UI 文本识别：**微信与支付宝**的支付详情页 / 账单详情页打开时读出金额、方向、
 * 状态、交易时间与商户，补到已有账单上；找不到对应账单且证据完整时生成**待确认补记**，
 * 由用户确认后入账。明确不做：模拟点击 / 自动收款付款 / 读输入框密码 / 截屏 / Hook /
 * 读任何应用的私有数据库。
 *
 * ## 读取是一次「有调度的过程」，不是一次事件回调（2026-10-02 重写）
 *
 * 旧实现在事件回调里直接读一次树，读到什么算什么，而且**读取期间到达的事件被直接丢弃**。
 * 真机日志证明这会稳定地读到加载窗口：那一页先出现的是「微信支付 + 进度条」，
 * 正文是后来的，而最后那次事件恰好落在丢弃窗口里，于是永远读不到正文。
 *
 * 现在的结构是**一个读取工作者 + 一个合并通道**：
 *
 * - [readRequests] 是 `CONFLATED` 通道：读取期间到达的更新**合并成一条保留下来**，
 *   而不是丢掉。读取一结束就取最新那一条继续（受 [readGate] 限流，不是死循环）。
 * - [PageReadGate] 保证同一时刻只有一次读取，并给一阵读取定下**总次数与总时长上限**。
 * - 每次读取都**重新获取根节点、重新核对包名**，绝不持有旧节点反复解析。
 *
 * ## 读到什么状态，就说清是什么状态
 *
 * [settle] 把一次读取分成七种结果（见 [PageReadState] 与 [Settled]）：
 * 根节点不存在 / 没有可读文字 / 仍在加载 / 有交易内容 / 普通页面 / 已离开目标应用 / 读取出错。
 * 前三种做**有界重试**（[SETTLE_ATTEMPTS] × [SETTLE_DELAY_MS] ≈ 2 秒），
 * 跨不过去就按实际状态记诊断——不再用「窗口节点存在但没有任何可读文本」一句话概括所有情况。
 *
 * **端到端待真机验证**：真实微信 / 支付宝页面 UI 树结构目前没有样本（只有一张截图转录，
 * 见 `samples/2026-10-02-wechat-qr-payment-detail.txt`），提取逻辑靠合成树单测保证语义。
 */
class EnhancedCaptureService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val transferExtractor = WeChatTransferExtractor()
    private val weChatPaymentExtractor = WeChatPaymentResultExtractor()
    private val alipayExtractor = AlipayPaymentPageExtractor()
    private val readGate = PageReadGate()

    /**
     * 读取请求。**`CONFLATED` 是这套调度能成立的关键**：读取期间到达的多次更新合并成
     * 一条待处理请求，读取结束时取到的就是**最新**那一次，既不并发读，也不丢最后状态。
     */
    private val readRequests = Channel<CaptureSource>(Channel.CONFLATED)

    @Volatile
    private var worker: Job? = null

    private val app: AutoLedgerApp? get() = applicationContext as? AutoLedgerApp

    override fun onServiceConnected() {
        super.onServiceConnected()
        ensureWorker()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val packageName = event.packageName?.toString() ?: return
        // 事件回调只做一件事：把「这个来源需要读一次」放进合并通道。
        // 真正的读树前还要重新核对活动窗口的包名（见 [activeRoot]），
        // 因为事件到达时用户可能已经切走。
        val source = CaptureSource.of(packageName) ?: return
        if (app == null) return
        ensureWorker()
        readRequests.trySend(source)
    }

    private fun ensureWorker() {
        if (worker?.isActive == true) return
        synchronized(this) {
            if (worker?.isActive == true) return
            worker = scope.launch { runReadLoop() }
        }
    }

    /**
     * 唯一的读取工作者。
     *
     * 「同时只允许一个读取任务」在这里是**结构上成立**的：只有一个消费者协程。
     * [PageReadGate] 再叠一层限流与配额，两层各自都能独立测试。
     */
    private suspend fun runReadLoop() {
        for (first in readRequests) {
            var source = first
            var decision = readGate.request()
            while (true) {
                when (decision) {
                    PageReadGate.Decision.Stop -> break

                    is PageReadGate.Decision.Wait -> {
                        delay(decision.ms)
                        decision = readGate.request()
                    }

                    PageReadGate.Decision.Start -> {
                        try {
                            readOnce(source)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // 一次读取的异常绝不能打死工作者：它还要处理下一页。
                            reportReadFailure(source, e)
                        } finally {
                            readGate.finish()
                        }
                        // 读取期间到达的更新（已被通道合并成一条）在这里接手。
                        val newer = readRequests.tryReceive().getOrNull() ?: break
                        source = newer
                        decision = readGate.request()
                    }
                }
            }
        }
    }

    /** 一次读取的完整决策。每一步都留下独立诊断，见类文档。 */
    private suspend fun readOnce(source: CaptureSource) {
        val container = app ?: return
        val readId = readIdOf(source, System.currentTimeMillis())

        // 配置可能正好在这一刻被改（关掉自动记账、关掉这个来源），所以每次重新读一次。
        val settings = readSettings(container, readId) ?: return
        if (!EnhancedCapturePolicy.shouldProcessServiceEvent(settings.autoLedgerEnabled)) return
        if (!settings.listensTo(source)) return

        when (val settled = settle(source)) {
            Settled.Left -> {
                // 用户在正常操作（切走了），不是错误。静默停止。
                runCatching { container.serviceStatusRepository.onPageRead(PageReadResult.LEFT_APP) }
            }

            Settled.Failed -> {
                runCatching { container.serviceStatusRepository.onPageRead(PageReadResult.READ_FAILED) }
                diagnose(container, settings, readId, DiagnosticEvent.PAGE_READ_FAILED, "读取窗口节点时抛异常")
            }

            is Settled.Unsettled -> {
                val result = when (settled.state) {
                    PageReadState.ROOT_MISSING -> PageReadResult.ROOT_MISSING
                    PageReadState.NO_TEXT -> PageReadResult.NO_TEXT
                    else -> PageReadResult.LOADING
                }
                runCatching { container.serviceStatusRepository.onPageRead(result) }
                val attempts = "重试 $SETTLE_ATTEMPTS 次、共约 ${SETTLE_ATTEMPTS * SETTLE_DELAY_MS} 毫秒后"
                when (settled.state) {
                    PageReadState.ROOT_MISSING ->
                        diagnose(container, settings, readId, DiagnosticEvent.PAGE_ROOT_MISSING, "${attempts}仍没有属于该来源的窗口根节点")
                    PageReadState.NO_TEXT ->
                        diagnose(container, settings, readId, DiagnosticEvent.PAGE_EMPTY, "${attempts}窗口节点存在但没有任何可读文本")
                    else ->
                        diagnose(container, settings, readId, DiagnosticEvent.PAGE_LOADING, "${attempts}页面仍只有加载内容：${settled.evidence}")
                }
                settled.lastRoot?.let { root ->
                    // 加载态的转储也带摘要：它同样会出现在导出里，来源与阶段必须写清楚。
                    dumpNodes(
                        container = container,
                        settings = settings,
                        readId = readId,
                        source = source,
                        root = root,
                        summary = PageEvidenceSummary.unrecognised(
                            pageKind = AlipayPaymentPageExtractor.PageKind.OTHER,
                            outcome = "仍在加载，未做任何记账判断",
                        ),
                    )
                }
            }

            is Settled.Ready -> {
                runCatching {
                    container.serviceStatusRepository.onPageRead(
                        if (settled.state == PageReadState.TRANSACTION) PageReadResult.TRANSACTION
                        else PageReadResult.NOT_RECOGNISED,
                    )
                }
                handleRoot(container, settings, source, settled, readId)
            }
        }
    }

    // ── 读取窗口 ────────────────────────────────────────────────

    /** 当前活动窗口的读取结果。四种情况必须分开——排查方向完全不同。 */
    private sealed interface RootScan {
        data class Found(val node: AccessibilityNodeInfo) : RootScan

        /** 根节点暂时不存在（窗口正在切换、页面还没挂上）。 */
        data object Missing : RootScan

        /** 活动窗口属于别的应用——用户已经切走。 */
        data object Left : RootScan

        /** 跨进程读取抛异常（服务正在断开时会发生）。 */
        data object Failed : RootScan
    }

    /** 一次读取最后停在哪一步。 */
    private sealed interface Settled {
        data class Ready(val root: com.autoledger.capture.PageSnapshot, val state: PageReadState) : Settled
        data class Unsettled(
            val state: PageReadState,
            val lastRoot: com.autoledger.capture.PageSnapshot?,
            /** 加载态的现场证据（例如「只有微信支付」），写进诊断便于下次一眼看懂。 */
            val evidence: String,
        ) : Settled
        data object Left : Settled
        data object Failed : Settled
    }

    /**
     * 拿到**属于 [expectedPackage] 的**根节点。**每次调用都重新取**，不缓存、不复用旧节点。
     *
     * 包名不是目标来源时立即返回「已切走」：事件可能来自微信，但用户此刻已经切到别的应用，
     * 继续读既没有意义，也会在 App 切换时用旧事件读到别人的窗口。
     */
    private fun activeRoot(expectedPackage: String): RootScan {
        val node = try {
            rootInActiveWindow
        } catch (_: Exception) {
            return RootScan.Failed
        } ?: return RootScan.Missing
        val pkg = try {
            node.packageName?.toString()
        } catch (_: Exception) {
            return RootScan.Failed
        }
        return when {
            pkg == expectedPackage -> RootScan.Found(node)
            pkg == null -> RootScan.Missing
            else -> RootScan.Left
        }
    }

    /**
     * 有界地把页面「等出来」。
     *
     * 加载态 / 空文本 / 根节点没出现都属于**暂时**状态，隔几百毫秒再读一次通常就有了；
     * 但等多久必须有上限——真正的失败模式是「这一页永远读不出来」，那要如实报告，
     * 而不是无限等下去。
     */
    private suspend fun settle(source: CaptureSource): Settled {
        var state = PageReadState.ROOT_MISSING
        var lastRoot: com.autoledger.capture.PageSnapshot? = null
        var evidence = ""
        repeat(SETTLE_ATTEMPTS) { attempt ->
            when (val scan = activeRoot(source.packageName)) {
                RootScan.Left -> return Settled.Left
                RootScan.Failed -> return Settled.Failed
                RootScan.Missing -> Unit
                is RootScan.Found -> {
                    val tree = com.autoledger.capture.PageSnapshot.capture(AccessibilityNodeAdapter(scan.node))
                    lastRoot = tree
                    state = PageReadClassifier.classify(tree)
                    if (state == PageReadState.TRANSACTION || state == PageReadState.NON_TRANSACTION) {
                        return Settled.Ready(tree, state)
                    }
                    evidence = PageTextLinesBrief.describe(tree)
                }
            }
            if (attempt < SETTLE_ATTEMPTS - 1) delay(SETTLE_DELAY_MS)
        }
        return Settled.Unsettled(state, lastRoot, evidence)
    }

    // ── 认出页面之后 ────────────────────────────────────────────

    private suspend fun handleRoot(
        container: AutoLedgerApp,
        settings: AppSettings,
        source: CaptureSource,
        settled: Settled.Ready,
        readId: String,
    ) {
        val tree = settled.root
        if (tree.truncated) {
            diagnose(container, settings, readId, DiagnosticEvent.PAGE_EVIDENCE_INCOMPLETE, "页面快照已截断，未根据不完整内容补商户或记账")
            return
        }

        // 订单元数据独立于资金完成状态：只能补同来源已有的唯一支出。
        com.autoledger.capture.OrderMerchantExtractor.extract(tree)?.let { order ->
            val paymentSource = order.paymentPackage ?: source.packageName
            val filled = container.transactionRepository.enrichMerchantFromOrder(paymentSource, order)
            diagnose(container, settings, readId,
                if (filled) DiagnosticEvent.MERCHANT_FILLED else DiagnosticEvent.MERCHANT_UNMATCHED,
                "模板=order_detail_metadata；已有账单补全=" + filled + "；未创建账单或待确认")
            return
        }

        // 0) 支付宝**付款前**页面（订单页 / 付款确认页）：只建立一条短时流程，**绝不记账**。
        //
        // 真机 2026-10-09 12:13 那笔点餐付款走的是
        // 「订单页（有去支付）→ 确认页（实付 15.87、有极速付款）→ 完成页」，
        // 而完成页**没有显示交易时间**。这条流程就是几秒后完成页能证明
        // 「这是刚刚这一笔」的唯一依据。
        if (source == CaptureSource.ALIPAY &&
            alipayExtractor.pageKindOf(tree) == AlipayPaymentPageExtractor.PageKind.PRE_PAYMENT
        ) {
            noteAlipayPrePayment(container, settings, source, tree, readId)
            return
        }

        // 1) 支付结果页 / 交易详情页：两个来源共用一条补全路径，只是提取器不同。
        val evidence = when (source) {
            CaptureSource.WECHAT -> weChatPaymentExtractor.extract(tree)
            CaptureSource.ALIPAY -> alipayExtractor.extract(tree).also { result ->
                if (result is AlipayPaymentPageExtractor.Result.Unrecognized) {
                    diagnoseAlipayUnrecognised(container, settings, readId, result.reason)
                }
            }.page
        }
        if (evidence != null) {
            if (evidence.merchant == null) {
                dumpNodes(container, settings, readId, source, tree,
                    PageEvidenceSummary(
                        stage = "已识别交易页面", completed = evidence.status == PageStatus.COMPLETED,
                        amountRead = true, merchantRead = false, pageTimePresent = evidence.paymentTimeHint != null,
                        outcome = "金额已识别；${evidence.merchantDiagnostic ?: "商户缺失或冲突"}；待补商户",
                    ))
            }
            handlePaymentPage(container, settings, source, evidence, readId)
            return
        }

        // 2) 微信转账详情页：优先补通知产生的待确认；通知没到时也生成页面待确认补记。
        if (source == CaptureSource.WECHAT) {
            transferExtractor.extract(tree)?.let { extracted ->
                if (extracted.status == PageStatus.FAILED) {
                    handlePaymentPage(
                        container,
                        settings,
                        source,
                        transferExtractor.asPageEvidence(extracted),
                        readId,
                    )
                    return
                }
                val candidate = CapturedFinancialEvent(
                    sourcePackage = source.packageName,
                    captureMethod = CaptureMethod.ACCESSIBILITY,
                    eventType = "TRANSFER",
                    amount = extracted.amount,
                    counterparty = extracted.counterparty,
                    // 页面上标注了交易时间就用它：转账待确认是按时间窗配对的，
                    // 拿「现在」去配一笔几分钟前的转账，窗口对不上就白白错过。
                    occurredAt = extracted.occurredAt ?: System.currentTimeMillis(),
                    rawText = extracted.rawText.take(300),
                    transactionType = TransactionType.TRANSFER,
                )
                val pendings = container.transactionRepository.observePending().first()
                val match = TransferCompletionCorrelator.match(candidate, pendings)
                if (match != null) {
                    val completed = if (extracted.status == PageStatus.COMPLETED) {
                        container.transactionRepository.completeTransferPendingFromPage(
                            id = match.pendingId,
                            amount = match.amount,
                            counterparty = extracted.counterparty,
                            occurredAt = extracted.occurredAt,
                        )
                    } else {
                        null
                    }
                    if (completed != null) {
                        diagnose(
                            container,
                            settings,
                            readId,
                            if (completed == com.autoledger.data.repository.SaveOutcome.SAVED) {
                                DiagnosticEvent.TRANSACTION_SAVED
                            } else {
                                DiagnosticEvent.TRANSACTION_DUPLICATE
                            },
                            "微信转账通知与完成态详情页唯一对应；类型=TRANSFER；结果=$completed",
                        )
                        return
                    }
                    container.transactionRepository.fillPendingAmount(match.pendingId, match.amount)
                    diagnose(
                        container,
                        settings,
                        readId,
                        DiagnosticEvent.PENDING_SAVED,
                        "微信转账详情页已补全待确认金额；仍等待用户确认",
                    )
                    return
                }

                // 若通知已经留下多个无法区分的空金额转账，不能再造一条补记，也不能随便挑一条。
                val unresolved = pendings.filter {
                    it.transactionType == TransactionType.TRANSFER &&
                        it.amount == null &&
                        it.sourcePackage == source.packageName &&
                        kotlin.math.abs(it.occurredAt - candidate.occurredAt) <=
                        TransferCompletionCorrelator.DEFAULT_WINDOW_MILLIS
                }
                if (unresolved.isNotEmpty()) {
                    diagnose(
                        container,
                        settings,
                        readId,
                        DiagnosticEvent.PAGE_EVIDENCE_INCOMPLETE,
                        "窗口内有 ${unresolved.size} 条空金额转账待确认，但对象或时间不足以唯一配对；未猜测",
                    )
                    return
                }

                // 没有通知待确认时，转账详情页本身就是唯一证据。沿用支付页流程：
                // 有对应账单只补字段；没有则按交易时间/单号生成一条待确认补记。
                handlePaymentPage(
                    container,
                    settings,
                    source,
                    transferExtractor.asPageEvidence(extracted),
                    readId,
                )
                return
            }
        }

        // 3) 都没认出来。**普通非交易页面不写诊断**——给每条聊天都写一条会把支付证据冲掉；
        //    真正要看的只有「页面看起来像交易，但两个提取器都没接住」这一种。
        if (source == CaptureSource.WECHAT && settled.state == PageReadState.TRANSACTION) {
            diagnose(
                container,
                settings,
                readId,
                DiagnosticEvent.PAGE_UNSUPPORTED,
                weChatDiagnosis(tree),
            )
        }
        if (settled.state != PageReadState.TRANSACTION) return
        val pageKind = if (source == CaptureSource.ALIPAY) {
            alipayExtractor.pageKindOf(tree)
        } else {
            if (settled.state == PageReadState.TRANSACTION) {
                AlipayPaymentPageExtractor.PageKind.COMPLETED
            } else {
                AlipayPaymentPageExtractor.PageKind.OTHER
            }
        }
        dumpNodes(
            container = container,
            settings = settings,
            readId = readId,
            source = source,
            root = settled.root,
            summary = PageEvidenceSummary.unrecognised(
                pageKind = pageKind,
                outcome = "提取器未识别这一页；未记账、未生成待确认",
            ),
        )
    }

    /**
     * 认不出的**微信**页面到底缺什么。
     *
     * 旧文案是「没有可用的金额或商户」——把「一个金额都没读到」和「读到了好几个分不出」
     * 混成了一句，也说不清是金额的问题还是商户的问题。这里**逐字段**报告。
     */
    private fun weChatDiagnosis(tree: TextNode): String {
        val text = weChatPaymentExtractor.readableText(tree)
        val amount = when {
            MoneyParser.candidates(text).isNotEmpty() -> "金额：读到带货币符号的候选，但没能确定为唯一一个"
            PageAmounts.bareSigned(text) != null -> "金额：读到无货币符号的小数，但没能确定为唯一一个"
            else -> "金额：一个候选都没有读到"
        }
        val merchant = "商户：没有唯一候选（缺失，或互相冲突）"
        val kind = weChatPaymentExtractor.pageKindOf(text)
        return "页面类型=$kind；$amount；$merchant；" +
            "完成态短语=${if (PaymentSignal.hasStrongSignal(text)) "有" else "无"}"
    }

    /**
     * 支付宝页面认不出时，按**卡住的环节**记一条诊断。
     *
     * 「普通页面认不出」不记：首页、聊天、营销页本来就不是支付页，给它们写诊断会把真正的
     * 支付证据冲掉。真正要看的只有「像支付页却读不出金额 / 方向」这几种。
     */
    private suspend fun diagnoseAlipayUnrecognised(
        container: AutoLedgerApp,
        settings: AppSettings,
        readId: String,
        reason: AlipayPaymentPageExtractor.Reason,
    ) {
        when (reason) {
            AlipayPaymentPageExtractor.Reason.DIRECTION_UNKNOWN ->
                diagnose(container, settings, readId, DiagnosticEvent.PAGE_DIRECTION_UNKNOWN, "支付宝支付页读不出收支方向")

            AlipayPaymentPageExtractor.Reason.AMOUNT_AMBIGUOUS ->
                diagnose(container, settings, readId, DiagnosticEvent.PAGE_AMOUNT_AMBIGUOUS, "支付宝页面有多个分不出高下的金额")

            AlipayPaymentPageExtractor.Reason.AMOUNT_NOT_FOUND ->
                diagnose(container, settings, readId, DiagnosticEvent.PAGE_UNSUPPORTED, "支付宝支付页一个金额都没读到")

            // 完成页有完成态、却读不出唯一金额：这是**完成页金额缺失**，不是「与支付无关」。
            // 单独一条原因码，真机上才分得清该补提取器还是该补流程。
            AlipayPaymentPageExtractor.Reason.PRE_PAYMENT_OR_AMOUNT_MISSING ->
                diagnose(
                    container,
                    settings,
                    readId,
                    DiagnosticEvent.PAGE_EVIDENCE_INCOMPLETE,
                    "支付宝付款完成页：有完成态、但没有唯一可信金额，未生成补记；" +
                        "原因码=${AlipayTrace.ALIPAY_LIVE_COMPLETION_AMOUNT_MISSING}",
                )

            // 付款前页面在 handleRoot 里就被接走了（那里会读金额并建立实时流程）。
            // 走到这里说明它连金额都读不出来——记一条，但不记账、不生成待确认。
            AlipayPaymentPageExtractor.Reason.PRE_PAYMENT_PAGE ->
                diagnose(
                    container,
                    settings,
                    readId,
                    DiagnosticEvent.PAGE_EVIDENCE_INCOMPLETE,
                    "支付宝付款前页面：读不出唯一金额，未建立实时流程；不记账",
                )

            AlipayPaymentPageExtractor.Reason.NOT_A_PAYMENT_PAGE,
            AlipayPaymentPageExtractor.Reason.MARKETING_NOISE -> Unit
        }
    }

    /**
     * **付款前**页面：只记一条短时流程，不生成账单，也不生成待确认。
     *
     * 为什么必须读金额：完成页与流程是靠**金额一致 + 两分钟内 + 唯一**对上的
     * （见 [com.autoledger.capture.AlipayPaymentFlowTracker.observeCompletion]）。
     * 读不出金额就什么都不记——一条只有商户的流程会让之后所有同商户的付款都来抢它。
     *
     * 商户能读到就一起记（付款确认页上常常没有商户标签，没有标签就是 null，不猜）。
     */
    private suspend fun noteAlipayPrePayment(
        container: AutoLedgerApp,
        settings: AppSettings,
        source: CaptureSource,
        tree: TextNode,
        readId: String,
    ) {
        val amount = alipayExtractor.payableAmountOf(tree)
        if (amount == null) {
            diagnose(
                container,
                settings,
                readId,
                DiagnosticEvent.PAGE_EVIDENCE_INCOMPLETE,
                "支付宝付款前页面：读不出唯一金额，未建立实时流程；不记账",
            )
            return
        }
        container.alipayPaymentFlow.observePrePayment(
            sourcePackage = source.packageName,
            amount = amount,
            merchant = alipayExtractor.merchantOf(tree),
            transactionType = TransactionType.EXPENSE,
        )
        diagnose(
            container,
            settings,
            readId,
            DiagnosticEvent.ALIPAY_PRE_PAYMENT_OBSERVED,
            "来源=${source.packageName}；页面阶段=付款前；结果=只记录实时流程，未记账、未生成待确认；" +
                "候选流程数=${container.alipayPaymentFlow.pendingCount()}",
        )
    }

    /**
     * 支付详情页 / 交易详情页：按**页面交易时间**对齐，先补已有账单，再决定要不要生成补记。
     *
     * 关键的三件事：
     *
     * 1. **时间锚点优先用页面上标注的交易时间**。付款完成页常常**不显示**交易时间——
     *    那种情况下只有在「它是刚刚这次付款流程的完成页」时才允许拿观察时间当临时交易时间
     *    （见 [livePageIdentity]）。历史页面永远拿不到这个依据，所以不会被记成今天。
     * 2. **有对应账单就只补字段**——只补空、不覆盖用户改过的商户、不动已确认分类。
     *    「有对应账单」必须**方向也一致**：同额反向是两笔不同的账，
     *    只看金额会把一笔退款页当成一笔支出账的补全来源。
     * 3. **没有对应账单且证据完整**才生成待确认补记；
     *    同时把商户证据存下来，等通知到账时认领。三种到达顺序都不会重复记账。
     */
    private suspend fun handlePaymentPage(
        container: AutoLedgerApp,
        settings: AppSettings,
        source: CaptureSource,
        pagePayment: PaymentPageEvidence,
        readId: String,
    ) {
        val now = System.currentTimeMillis()
        val window = PaymentEventCorrelator.DEFAULT_WINDOW_MILLIS

        if (pagePayment.status != PageStatus.COMPLETED) {
            diagnose(container, settings, readId, DiagnosticEvent.PAGE_NOT_COMPLETED, "状态=${pagePayment.status}")
            return
        }

        // 页面没标注交易时间时，先向实时付款流程要一个**有依据**的临时时间。
        // 要不到（流程过期 / 是历史页面 / 多条都能匹配）就当作没有，绝不用「现在」凑数。
        val observation = livePageIdentity(container, settings, source, pagePayment, readId, now)
        val payment = com.autoledger.capture.PaymentEvidenceResolver.withFlowMerchant(pagePayment, observation?.merchant)
        val anchor = payment.paymentTimeHint ?: observation?.occurredAt ?: now
        val identity = if (payment.paymentTimeHint != null) {
            com.autoledger.data.repository.PageIdentity.of(payment, anchor)
        } else observation?.identity ?: com.autoledger.data.repository.PageIdentity.of(payment, anchor)

        val repository = container.transactionRepository
        val candidates = repository.candidatesInWindow(
            source = source.packageName,
            from = anchor - window,
            to = anchor + window,
        )
        // 方向必须一致：支出页只可能与支出账是同一笔。同额反向是两笔不同的账，
        // 把它们当成同一笔会去认领一笔方向相反的账单（退款页认领支出账）。
        val sameAmount = PaymentPageCorrelator.sameAsPage(candidates, payment.amount, payment.transactionType)
        val likelyBill = PaymentPageCorrelator.uniqueLikelyBill(
            candidates = candidates,
            amount = payment.amount,
            transactionType = payment.transactionType,
            occurredAt = anchor,
        )

        if (likelyBill != null) {
            // 页面上标注了时间 → 那条路不需要流程，顺手把它标记成已消费，
            // 免得它被另一笔同额付款认领。
            if (payment.paymentTimeHint != null) {
                container.alipayPaymentFlow.markConsumed(
                    sourcePackage = source.packageName,
                    amount = payment.amount,
                    transactionType = payment.transactionType,
                )
            }
            fillFieldsOfExistingBill(container, settings, source, payment, candidates, listOf(likelyBill), readId, anchor)
            return
        }
        if (sameAmount.isNotEmpty()) {
            diagnose(
                container,
                settings,
                readId,
                DiagnosticEvent.PAGE_EVIDENCE_INCOMPLETE,
                "窗口内有 ${sameAmount.size} 笔同额同向账单，但没有一分钟内唯一候选；保留为独立待确认",
            )
        }

        // —— 窗口里没有这笔账 ——
        // 1) 商户证据留给「通知后到」时认领；历史页不会等到通知，就不存了。
        if (payment.merchant != null && kotlin.math.abs(now - anchor) <= window) {
            container.merchantEvidence.record(
                MerchantEvidenceStore.Evidence(
                    sourcePackage = source.packageName,
                    amount = payment.amount,
                    merchant = payment.merchant,
                    occurredAt = anchor,
                    observedAt = now,
                    transactionType = payment.transactionType,
                    identity = identity.toString(),
                ),
            )
            diagnose(container, settings, readId, DiagnosticEvent.MERCHANT_EVIDENCE_STORED, "候选账单=0")
        }

        // 2) 补记需要**能确认同一笔的身份与一个有依据的时间**。
        if (payment.paymentTimeHint == null && identity !is com.autoledger.data.repository.PageIdentity.LiveFlow) {
            diagnose(
                container,
                settings,
                readId,
                DiagnosticEvent.ALIPAY_HISTORICAL_PAGE_TIME_MISSING,
                "页面没有标注交易时间，也没有可对应的近期付款流程；" +
                    "不使用当前时间补记（那会把历史页面记成今天的支出）",
            )
            return
        }
        if (repository.hasPageBackedPending(source.packageName, payment.amount, anchor, identity)) {
            payment.merchant?.let {
                if (repository.fillPagePendingMerchant(source.packageName, identity, it)) {
                    diagnose(container, settings, readId, DiagnosticEvent.MERCHANT_FILLED, "同页身份的待确认账单已补空商户")
                }
            }
            diagnose(
                container,
                settings,
                readId,
                DiagnosticEvent.BILL_ALREADY_EXISTS,
                "已有同身份的待确认补记，未重复生成；原因码=${AlipayTrace.DEDUP_MATCH}",
            )
            return
        }
        if (repository.savePendingFromPage(payment, source.packageName, anchor, identity)) {
            diagnose(
                container,
                settings,
                readId,
                if (identity is com.autoledger.data.repository.PageIdentity.LiveFlow) {
                    DiagnosticEvent.ALIPAY_LIVE_COMPLETION_PENDING_SAVED
                } else {
                    DiagnosticEvent.PENDING_FROM_PAGE
                },
                pagePendingDetail(payment, identity),
            )
        }
    }

    /**
     * 缺交易时间的完成页：向**实时付款流程**要一个有依据的身份与时间。
     *
     * 三种结果都要说出来（下一份真机日志要靠它判断「为什么采用 / 为什么不采用」）：
     * 唯一对应 → 采用这次流程的观察时间；没有流程 → 历史页面，不补记；
     * 多条都能匹配 → 不猜。
     *
     * 只有支付宝走这条路：微信侧的补记一直要求页面标注交易时间，
     * 本轮不改它的行为（见 `WeChatTransferExtractor` 与 `PaymentPageCorrelationDbTest`）。
     */
    private suspend fun livePageIdentity(
        container: AutoLedgerApp,
        settings: AppSettings,
        source: CaptureSource,
        payment: PaymentPageEvidence,
        readId: String,
        now: Long,
    ): LiveObservation? {
        if (source != CaptureSource.ALIPAY) return null
        return when (
            val resolution = container.alipayPaymentFlow.observeCompletion(
                sourcePackage = source.packageName,
                amount = payment.amount,
                merchant = payment.merchant,
                transactionType = payment.transactionType,
                pageTimeHint = payment.paymentTimeHint,
            )
        ) {
            is AlipayPaymentFlowTracker.Resolution.Matched -> {
                val flow = resolution.flow
                diagnose(
                    container,
                    settings,
                    readId,
                    DiagnosticEvent.ALIPAY_LIVE_FLOW_MATCHED,
                    "来源=${source.packageName}；页面阶段=付款完成；" +
                        "唯一金额=有；商户=${if (payment.merchant != null) "有" else "无"}；" +
                        "交易时间=${if (payment.paymentTimeHint != null) "页面标注" else "无"}；" +
                        "采用=这次付款流程的观察时间；原因码=${AlipayTrace.ALIPAY_LIVE_FLOW_MATCHED}",
                )
                LiveObservation(
                    identity = com.autoledger.data.repository.PageIdentity.LiveFlow(
                        stableFlowId = flow.stableFlowId,
                        amountText = "${payment.transactionType}|${payment.amount.toPlainString()}",
                    ),
                    occurredAt = flow.provisionalOccurredAt ?: now,
                    merchant = flow.merchant,
                )
            }

            AlipayPaymentFlowTracker.Resolution.Ambiguous -> {
                diagnose(
                    container,
                    settings,
                    readId,
                    DiagnosticEvent.ALIPAY_LIVE_FLOW_AMBIGUOUS,
                    "来源=${source.packageName}；有多条近期付款流程都能匹配这一页；" +
                        "结果=不猜、不生成补记；原因码=${AlipayTrace.ALIPAY_LIVE_FLOW_AMBIGUOUS}",
                )
                null
            }

            AlipayPaymentFlowTracker.Resolution.None -> {
                diagnose(
                    container,
                    settings,
                    readId,
                    DiagnosticEvent.ALIPAY_LIVE_FLOW_EXPIRED,
                    "来源=${source.packageName}；没有任何还活着的近期付款流程能对应这一页" +
                        "（流程过期或这是历史页面）；原因码=${AlipayTrace.ALIPAY_LIVE_FLOW_EXPIRED}",
                )
                null
            }
        }
    }

    /** 一次实时流程给出来的临时身份与时间。 */
    private data class LiveObservation(
        val identity: com.autoledger.data.repository.PageIdentity.LiveFlow,
        val occurredAt: Long,
        val merchant: String?,
    )

    /** 补记说明：把「时间是怎么来的」与身份口径写进去，用户与排查者都要看得懂。 */
    private fun pagePendingDetail(
        payment: PaymentPageEvidence,
        identity: com.autoledger.data.repository.PageIdentity,
    ): String = when (identity) {
        is com.autoledger.data.repository.PageIdentity.LiveFlow ->
            "页身份=实时付款流程；方向=${payment.transactionType}；" +
                "时间=这次流程的观察时刻（页面没有标注交易时间）；等待用户确认"
        is com.autoledger.data.repository.PageIdentity.Page ->
            "页身份=${if (payment.orderId != null) "交易单号" else "金额+交易时间"}；" +
                "方向=${payment.transactionType}；等待用户确认"
    }

    /**
     * 窗口里已经有这笔账：**只补缺失字段，绝不新增**。
     *
     * 三种情况分开说清楚，因为要修的东西不一样：
     * - 页面没读出商户 → 缺的是页面侧的提取，不是匹配；
     * - 读出了商户但有**多笔**同额同向且都没有商户的账 → 分不出是哪一笔，保留冲突交给用户；
     * - 那一笔的商户位已经有值、或被用户改过 / 清空过 → 什么都不做（弱证据不推翻强证据）。
     */
    private suspend fun fillFieldsOfExistingBill(
        container: AutoLedgerApp,
        settings: AppSettings,
        source: CaptureSource,
        payment: PaymentPageEvidence,
        candidates: List<TransactionEntity>,
        sameAmount: List<TransactionEntity>,
        readId: String,
        occurredAt: Long,
    ) {
        if (payment.merchant == null) {
            diagnose(
                container,
                settings,
                readId,
                DiagnosticEvent.MERCHANT_NOT_EXTRACTED,
                "窗口内有 ${sameAmount.size} 笔同额同向账单；${payment.merchantDiagnostic ?: "页面没有唯一商户候选"}；未补字段",
            )
            return
        }

        val fillable = PaymentPageCorrelator.fillable(sameAmount)
        if (fillable.isEmpty()) {
            diagnose(
                container,
                settings,
                readId,
                DiagnosticEvent.BILL_ALREADY_EXISTS,
                "账单已有商户、或商户位被用户改过 / 清空过，不覆盖",
            )
            return
        }
        if (fillable.size > 1) {
            // 同额不是同一笔：两笔都没商户时，页面上的名字属于哪一笔无从判断。
            diagnose(
                container,
                settings,
                readId,
                DiagnosticEvent.BILL_ALREADY_EXISTS,
                "窗口内有 ${fillable.size} 笔同额同向且都没有商户的账单，分不出是哪一笔；保留冲突，不替用户挑",
            )
            return
        }

        val event = CapturedFinancialEvent(
            sourcePackage = source.packageName,
            captureMethod = CaptureMethod.ACCESSIBILITY,
            eventType = "PAYMENT",
            amount = payment.amount,
            counterparty = payment.merchant,
            occurredAt = occurredAt,
            rawText = payment.rawText.take(300),
            transactionType = payment.transactionType,
        )
        val match = PaymentEventCorrelator.match(event, candidates)
        if (match == null) {
            diagnose(container, settings, readId, DiagnosticEvent.BILL_ALREADY_EXISTS, "候选账单无法唯一确定，未补字段")
            return
        }
        val filled = container.transactionRepository.fillMerchant(match.transactionId, match.merchant)
        diagnose(
            container,
            settings,
            readId,
            if (filled) DiagnosticEvent.MERCHANT_FILLED else DiagnosticEvent.BILL_ALREADY_EXISTS,
            if (filled) "候选账单=${candidates.size}；按页面交易时间对齐" else "账单已有商户或商户被用户改过，不覆盖",
        )
    }

    // ── 诊断 ────────────────────────────────────────────────────

    /**
     * 写一条增强识别的诊断。
     *
     * 只写**类型 + 数量 + 阶段**，不含页面文本与商户名，所以可以跟通知链路一样按
     * 「调试模式」开关控制，而不必限制在 Debug 构建里——否则真机上根本看不到
     * 「哪一层把这次补全吃掉了」，而这正是要查的问题。
     *
     * 写入统一经过 [com.autoledger.diagnostics.DiagnosticSink]：数据库不可用时它会
     * 转入冷却，而不是「写失败 → 记一条失败 → 又失败」地递归下去。
     */
    private suspend fun diagnose(
        container: AutoLedgerApp,
        settings: AppSettings,
        readId: String,
        event: DiagnosticEvent,
        detail: String,
    ) {
        if (!settings.debugModeEnabled) return
        container.diagnosticSink.record(event.title, detail, readId)
    }

    /**
     * 读配置失败时的诊断。**同步**写进不依赖数据库的状态存储，并落到 logcat。
     *
     * 为什么不用上面那条路：配置本身就来自 Room（恢复设置行），读不出来时数据库多半也不可用，
     * 再往数据库里写诊断只会一起失败——那正是「导出的应用日志无法定位」的成因。
     */
    private suspend fun readSettings(container: AutoLedgerApp, readId: String): AppSettings? = try {
        container.settingsRepository.settings.first()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        runCatching {
            container.serviceStatusRepository.onOutcome(
                "增强识别读取配置失败：${e.javaClass.simpleName}",
            )
        }
        runCatching {
            container.diagnosticSink.record(
                DiagnosticEvent.CONFIG_READ_FAILED.title,
                "增强识别读取配置失败；异常类型=${e.javaClass.simpleName}；请保留对应原始通知",
                readId,
            )
        }
        null
    }

    /** 工作者自己捕获到异常时用：此时没有可用的 settings，只能写不依赖数据库的那两处。 */
    private fun reportReadFailure(source: CaptureSource, e: Exception) {
        val container = app ?: return
        val readId = readIdOf(source, System.currentTimeMillis())
        scope.launch {
            runCatching { container.serviceStatusRepository.onPageRead(PageReadResult.READ_FAILED) }
            runCatching {
                container.diagnosticSink.record(
                    DiagnosticEvent.PAGE_READ_FAILED.title,
                    "读取过程中的异常；异常类型=${e.javaClass.simpleName}；未影响其它页面",
                    readId,
                )
            }
        }
    }

    /**
     * 把当前窗口的节点树写进本机调试日志。
     *
     * **只在 [BuildConfig.DEBUG] 下可达**，Release 构建里整段代码不会执行，
     * 交易页内容不会落到任何持久化存储。
     *
     * 详情块是**先结构化摘要、再跟节点转储**：摘要是来源中立的（微信 / 支付宝都走这里），
     * 并逐项回答「哪个来源、哪一页、什么阶段、有没有完成态、有没有唯一金额、有没有商户、
     * 有没有交易时间、有没有用实时流程时间、最终结果」。少了它，收件人只能从节点转储里
     * 自己拼结论——2026-10-09 那份日志正是因为标题写死「微信」而把排查方向带偏了。
     */
    private fun dumpNodes(
        container: AutoLedgerApp,
        settings: AppSettings,
        readId: String,
        source: CaptureSource,
        root: TextNode,
        summary: PageEvidenceSummary,
    ) {
        if (!(BuildConfig.DEBUG && settings.debugModeEnabled)) return
        val lines = transferExtractor.snapshot(root, 800).joinToString("\n") { it.render() }
        val detail = buildString {
            appendLine(SUMMARY_HEAD)
            appendLine("来源=${SourceName.of(source.packageName)}；sourcePackage=${source.packageName}")
            appendLine("页面阶段=${summary.stage}")
            appendLine("是否完成=${if (summary.completed) "是" else "否"}")
            appendLine(
                "是否有唯一金额=${if (summary.amountRead) "是" else "否"}；" +
                    "是否有商户=${if (summary.merchantRead) "是" else "否"}；" +
                    "是否有交易时间=${if (summary.pageTimePresent) "是" else "否"}",
            )
            appendLine("最终结果=${summary.outcome}")
            appendLine(
                "是否使用实时流程时间：由本组的 ALIPAY_LIVE_FLOW_MATCHED / " +
                    "ALIPAY_LIVE_FLOW_EXPIRED 事件回答（本条转储只描述这一页读到了什么）",
            )
            appendLine(SUMMARY_TAIL)
            append(lines)
        }
        scope.launch {
            runCatching {
                container.diagnosticSink.record(DiagnosticEvent.ACCESSIBILITY_DUMP.title, detail, readId)
            }
        }
    }

    /**
     * 一次读取的**结构化摘要**：节点转储前面的那几行。
     *
     * 只放判断结果与存在性，**不放金额、商户名与页面原文**——那些在 Debug 转储里本来就有，
     * 而这一块要能在不看节点树的情况下回答「哪一层把这次识别吃掉了」。
     */
    private data class PageEvidenceSummary(
        val stage: String,
        val completed: Boolean,
        val amountRead: Boolean,
        val merchantRead: Boolean,
        val pageTimePresent: Boolean,
        val outcome: String,
    ) {
        companion object {
            fun unrecognised(pageKind: AlipayPaymentPageExtractor.PageKind, outcome: String) =
                PageEvidenceSummary(
                    stage = when (pageKind) {
                        AlipayPaymentPageExtractor.PageKind.PRE_PAYMENT -> "付款前"
                        AlipayPaymentPageExtractor.PageKind.COMPLETED -> "付款完成"
                        AlipayPaymentPageExtractor.PageKind.OTHER -> "其他"
                    },
                    completed = false,
                    amountRead = false,
                    merchantRead = false,
                    pageTimePresent = false,
                    outcome = outcome,
                )
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        readRequests.close()
        scope.cancel()
        super.onDestroy()
    }

    /**
     * 把系统节点树包成 [TextNode]，让提取逻辑可以在 JVM 上用合成树做单测。
     *
     * [AccessibilityNodeInfo.getChild] 跨进程可能返回 null 或抛异常，逐个保护：
     * 一个坏节点不该让整棵树读不出来。
     */
    private class AccessibilityNodeAdapter(private val node: AccessibilityNodeInfo) : TextNode {
        override val text: String? get() = node.text?.toString()
        override val contentDescription: String? get() = node.contentDescription?.toString()
        override val className: String? get() = node.className?.toString()
        override val viewIdResourceName: String? get() = node.viewIdResourceName
        override val boundsInScreen: String?
            get() = runCatching { Rect().let { node.getBoundsInScreen(it); it.toShortString() } }.getOrNull()

        override val children: List<TextNode>
            get() = (0 until node.childCount).mapNotNull { index ->
                runCatching { node.getChild(index) }.getOrNull()?.let(::AccessibilityNodeAdapter)
            }
    }

    companion object {
        const val WECHAT_PACKAGE = "com.tencent.mm"

        /** 支付宝。与通知侧 `AlipayParser.PACKAGE` 同一个值。 */
        const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"

        /**
         * 一次读取里「把页面等出来」的上下限。
         *
         * 6 × 400ms ≈ 2.4 秒：真机上从「微信支付 + 进度条」到正文出现是秒级，
         * 这个总量够跨过去；同时它**有界**，页面真的读不出来时会如实报「仍在加载」而不是一直等。
         */
        private const val SETTLE_ATTEMPTS = 6
        private const val SETTLE_DELAY_MS = 400L

        /** 单行截断：一个节点的文本不该把整条日志撑爆。 */
        private const val MAX_FIELD = 60

        /** 结构化摘要块的首尾标记：收件人据此把「判断结果」与「节点转储」分开读。 */
        private const val SUMMARY_HEAD = "--- 页面判断（不含金额 / 商户 / 原文）---"
        private const val SUMMARY_TAIL = "--- 节点转储 ---"

        /** 一次读取的关联标识：这条读取的诊断与节点转储共用它，导出时归到同一组。 */
        private fun readIdOf(source: CaptureSource, at: Long): String =
            Fingerprint.of("read", source.packageName, at.toString())

        private fun NodeSnapshot.render(): String {
            fun String?.clip(): String = this?.take(MAX_FIELD)?.replace('\n', ' ') ?: "∅"
            return "node=$nodeId | parent=$parentId | text=${text.clip()} | desc=${contentDescription.clip()} | " +
                "cls=${className.clip()} | id=${viewIdResourceName.clip()} | bounds=${boundsInScreen.clip()}"
        }
    }
}

/** 加载态现场的一句话描述：让诊断本身就能说明「当时页面上到底有什么」。 */
private object PageTextLinesBrief {
    fun describe(root: TextNode): String {
        val text = com.autoledger.capture.PageTextLines.read(root).joinToString(" / ") { it.text }
        val clipped = if (text.length > 80) text.take(80) + "…" else text
        val progress = if (PageReadClassifier.hasProgressIndicator(root)) "有进度控件" else "无进度控件"
        return if (clipped.isEmpty()) progress else "$progress；可读文本=$clipped"
    }
}

/**
 * 增强识别支持的来源。把**包名**与「按来源遵守的监听开关」绑在一起，
 * 避免出现「处理了支付宝，却去查微信开关」这种错配。
 */
private enum class CaptureSource(val packageName: String) {
    WECHAT(EnhancedCaptureService.WECHAT_PACKAGE),
    ALIPAY(EnhancedCaptureService.ALIPAY_PACKAGE);

    companion object {
        fun of(packageName: String): CaptureSource? = entries.firstOrNull { it.packageName == packageName }
    }
}

/** 该来源是否被用户允许监听。**按来源各查各的开关**，不是一刀切。 */
private fun AppSettings.listensTo(source: CaptureSource): Boolean = when (source) {
    CaptureSource.WECHAT -> wechatListeningEnabled
    CaptureSource.ALIPAY -> alipayListeningEnabled
}
