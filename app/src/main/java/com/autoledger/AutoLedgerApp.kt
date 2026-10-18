package com.autoledger

import android.app.Application
import androidx.room.withTransaction
import com.autoledger.budget.BudgetRepository
import com.autoledger.data.local.AppDatabase
import com.autoledger.data.repository.DebugLogRepository
import com.autoledger.data.repository.CustomCategoryRepository
import com.autoledger.data.repository.TransactionRepository
import com.autoledger.classify.CategoryLearningRepository
import com.autoledger.diagnostics.BudgetAlertNotifier
import com.autoledger.diagnostics.DiagnosticEvent
import com.autoledger.diagnostics.DiagnosticSink
import com.autoledger.diagnostics.ServiceStatusRepository
import com.autoledger.notification.ListenerHealth
import com.autoledger.notification.ListenerRebinder
import com.autoledger.settings.AppSettingsRepository
import com.autoledger.util.NotificationAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 手动依赖容器。仓库数量还很少，用 Hilt 反而增加复杂度。
 */
class AutoLedgerApp : Application() {

    val database: AppDatabase by lazy { AppDatabase.get(this) }

    val debugLogRepository: DebugLogRepository by lazy {
        DebugLogRepository(
            dao = database.debugNotificationDao(),
            metaDao = database.debugLogMetaDao(),
            // 导出的一致性快照靠它：一次事务内读完筛选范围，外部文件写入在事务之外。
            transaction = { block -> database.withTransaction { block() } },
        )
    }

    val settingsRepository: AppSettingsRepository by lazy { AppSettingsRepository(this) }

    /**
     * 采集链路的状态（连接 / 回调 / 页面读取 / 最近一次识别或失败）。
     *
     * 存在**独立于 Room** 的 DataStore 上：它要回答的第一个问题恰恰是「数据库还活着吗」，
     * 放进那个可能已经坏掉的数据库里就等于没记（见 [ServiceStatusRepository]）。
     */
    val serviceStatusRepository: ServiceStatusRepository by lazy { ServiceStatusRepository(this) }

    /**
     * 诊断写入的统一出口。数据库不可用时它会转入冷却，避免
     * 「写诊断失败 → 记一条失败诊断 → 又失败」的递归与重试风暴（见 [DiagnosticSink]）。
     */
    val diagnosticSink: DiagnosticSink by lazy {
        DiagnosticSink(
            write = { title, detail, captureId ->
                debugLogRepository.recordSystemEvent(title, detail, captureId)
            },
            // 通告必须走不依赖数据库的那条路，否则它会和它要报告的那件事一起失败。
            onSuspended = { detail ->
                serviceStatusRepository.onOutcome(DiagnosticEvent.DIAGNOSTIC_SUSPENDED.title + "：$detail")
            },
        )
    }

    val budgetRepository: BudgetRepository by lazy {
        BudgetRepository(
            budgetDao = database.budgetDao(),
            ruleDao = database.budgetAlertRuleDao(),
            triggerDao = database.alertTriggerDao(),
            transactionDao = database.transactionDao(),
            settings = settingsRepository,
        )
    }

    val transactionRepository: TransactionRepository by lazy {
        TransactionRepository(
            dao = database.transactionDao(),
            ruleDao = database.categoryRuleDao(),
            pendingDao = database.pendingTransactionDao(),
            learningDao = database.categoryLearningDao(),
            autoRuleDao = database.autoCategoryRuleDao(),
            write = { block -> database.withTransaction { block() } },
            // 关掉开关就既不学也不用——每次分类前读一次当前设置，改了立刻生效，不用重启。
            learningEnabled = { settingsRepository.settings.first().categoryLearningEnabled },
            // 预算评估挂在统一业务入口上：三种正式写入路径共享同一份规则与历史。
            onExpenseSaved = { context, amount ->
                budgetRepository.onTransactionSaved(context, amount)
            },
            // 页面比通知先到时，商户证据由账单落库这一步认领（见 MerchantEvidenceStore）。
            merchantEvidence = merchantEvidence,
            // 页面链路的诊断与通知链路共用同一个出口：调试模式开着才落库，关了就安静——
            // 记账本身永远不受日志开关影响。出口统一走 DiagnosticSink，数据库坏掉时
            // 两条链路一起进入冷却，而不是各自去撞那堵墙。
            onPageDiagnostic = { title, detail ->
                if (settingsRepository.settings.first().debugModeEnabled) {
                    diagnosticSink.record(title, detail)
                }
            },
        )
    }

    val customCategoryRepository: CustomCategoryRepository by lazy {
        CustomCategoryRepository(database)
    }

    /**
     * 「页面先到、通知后到」的商户证据仓库（进程内）。
     *
     * 无障碍服务写、仓库读，所以两边共用同一个实例。**刻意不落库**：它的有效期只有
     * 十分钟，进程重启后丢弃是明确取舍，理由见 `MerchantEvidenceStore`。
     */
    val merchantEvidence = com.autoledger.capture.MerchantEvidenceStore()

    /**
     * 支付宝**实时付款流程**的短时证据（进程内）。
     *
     * 付款前页面（订单页 / 确认页）被看到时记一条，付款完成页出现时用它证明
     * 「这是刚刚这一笔」——**只有这样才允许拿观察时间当临时交易时间**。
     * 超过两分钟自动过期，进程重启后不恢复：所以用户打开昨天或上个月的历史订单详情页时，
     * 永远不会认领到一条几个小时前的流程（见 `AlipayPaymentFlowTracker`）。
     */
    val alipayPaymentFlow = com.autoledger.capture.AlipayPaymentFlowTracker()

    val categoryLearningRepository: CategoryLearningRepository by lazy {
        CategoryLearningRepository(database.categoryLearningDao())
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * 打开应用时确认一次通知监听还在。
     *
     * 只在**有依据**时才去重绑：权限仍然有效、以前确实连上过、而这个进程里却还没有连接。
     * 全新安装还没连过就重绑是瞎猜（见 [ListenerRebinder]）。真正的绑定仍由系统完成，
     * 这里只是把「被系统悄悄解绑」这种情况要回来，而且**有次数上限**。
     */
    fun ensureNotificationListenerBound() {
        if (!NotificationAccess.isGranted(this)) return
        if (ListenerHealth.isConnectedInThisProcess()) return
        appScope.launch {
            runCatching {
                val status = serviceStatusRepository.current()
                // 「曾经连上过」是这里唯一的依据：没有它就不动。
                if (status.listenerConnectedAt == null) return@runCatching
                ListenerRebinder.rebind(this@AutoLedgerApp, serviceStatusRepository, "打开应用时通知监听未连接")
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            budgetRepository.ensureDefaultRule()
            val notifier = BudgetAlertNotifier(this@AutoLedgerApp)
            notifier.ensureChannel()
            budgetRepository.alertEvents.collect { message -> notifier.post(message) }
        }
    }
}
