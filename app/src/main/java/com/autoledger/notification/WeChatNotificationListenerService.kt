package com.autoledger.notification

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.autoledger.AutoLedgerApp
import com.autoledger.diagnostics.DiagnosticEvent
import com.autoledger.diagnostics.LogPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 通知监听服务。
 *
 * 职责边界：接收通知 → 转成 [com.autoledger.data.model.NotificationData] → 交给
 * [NotificationProcessor]。
 *
 * 本类**不含任何业务规则**：既不知道哪些包名要处理（由 [ParserRegistry] 决定），
 * 也不做解析、不做去重、不碰数据库。它只负责把系统回调转成处理管线能吃的东西。
 *
 * 记账**不受调试模式开关影响**——调试模式只控制日志，不该控制是否记账。
 *
 * ## 回调之后的第一件事不是读配置（2026-10-02 改）
 *
 * 配置来自 DataStore 与 Room 里的恢复设置行，所以**数据库不可用时连配置都读不出来**。
 * 旧实现在这种情况下整条链路直接落进 `onFailure`，只留一行 logcat：事后既看不出
 * 「通知到底有没有到」，也看不出「卡在哪一步」。
 *
 * 现在顺序是：**先写一条不依赖数据库的轻量标识（收到时间 + 来源）**，再读配置；
 * 配置读不出来时，失败原因写进同一处状态存储并落到 logcat，导出与界面都能看到。
 */
class WeChatNotificationListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        ListenerHealth.markConnected()
        LogPolicy.event(TAG, DiagnosticEvent.LISTENER_CONNECTED.title)
        scope.launch {
            writeStatus("写入监听连接事件失败") { app ->
                app.serviceStatusRepository.onListenerConnected()
                if (app.settingsRepository.settings.first().debugModeEnabled) {
                    val settings = app.settingsRepository.settings.first()
                    app.diagnosticSink.record(
                        DiagnosticEvent.LISTENER_CONNECTED.title,
                        "自动记账=${settings.autoLedgerEnabled}；微信监听=${settings.wechatListeningEnabled}；" +
                            "调试=${settings.debugModeEnabled}；记录全部微信通知=${settings.logAllWeChatNotifications}；" +
                            "连接不代表已收到支付通知",
                    )
                }
            }
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        ListenerHealth.markDisconnected()
        LogPolicy.event(TAG, DiagnosticEvent.LISTENER_DISCONNECTED.title)
        val app = application as? AutoLedgerApp
        scope.launch {
            runCatching {
                app?.serviceStatusRepository?.onListenerDisconnected()
                if (app != null && app.settingsRepository.settings.first().debugModeEnabled) {
                    app.diagnosticSink.record(
                        DiagnosticEvent.LISTENER_DISCONNECTED.title,
                        "系统已解绑本应用的通知监听；随后会进行**有次数上限**的重新绑定尝试",
                    )
                }
            }.onFailure { LogPolicy.failure(TAG, "写入断开事件失败", it) }

            // 明确断开 → 有界重绑。次数与退避见 NotificationRebindPolicy。
            if (app != null) {
                runCatching {
                    ListenerRebinder.rebind(this@WeChatNotificationListenerService, app.serviceStatusRepository, "监听已断开")
                        ?.let { note ->
                            app.diagnosticSink.record(DiagnosticEvent.LISTENER_REBIND_REQUESTED.title, note)
                        }
                }.onFailure { LogPolicy.failure(TAG, "请求重新绑定失败", it) }
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val posted = sbn ?: return
        // 只处理已注册解析器的来源，其它 App 的通知在读取内容之前就丢弃。
        if (posted.packageName !in SUPPORTED_PACKAGES) return

        scope.launch {
            val app = application as? AutoLedgerApp ?: return@launch
            val receivedAt = System.currentTimeMillis()

            // 1) **尽早**留下轻量标识：不读配置、不碰 Room。
            //    后面无论哪一步失败，都仍然能回答「系统当时有没有把通知交给应用」。
            runCatching { app.serviceStatusRepository.onNotificationReceived(posted.packageName, receivedAt) }

            // 2) 再读配置。读不出来是一个**明确原因**，不能只进 logcat。
            val settings = try {
                app.settingsRepository.settings.first()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = "通知处理配置读取失败；异常类型=${e.javaClass.simpleName}"
                runCatching { app.serviceStatusRepository.onOutcome(reason) }
                runCatching {
                    app.diagnosticSink.record(DiagnosticEvent.CONFIG_READ_FAILED.title, reason)
                }
                LogPolicy.failure(TAG, "读取通知处理配置失败", e)
                return@launch
            }

            try {
                NotificationProcessor(
                    record = { normalized, hints, captureId, parentId ->
                        app.debugLogRepository.record(normalized, hints, captureId, parentId)
                    },
                    save = app.transactionRepository::save,
                    savePending = app.transactionRepository::savePending,
                    // 诊断统一走有界出口：数据库不可用时它转入冷却，不会递归刷日志。
                    event = { title, detail, captureId ->
                        app.diagnosticSink.record(title, detail, captureId)
                    },
                    recordOutcome = { captureId, stage, outcome ->
                        app.debugLogRepository.recordOutcome(captureId, stage, outcome)
                    },
                    reportFailure = { LogPolicy.failure(TAG, "处理通知失败", it) },
                    // 只在聚合摘要且正文无金额时才会被调用（处理管线里是惰性的），
                    // 所以正常每条通知不会为此多读一次系统通知列表。
                    activeSiblings = { summary -> activeSiblingsOf(summary.packageName) },
                ).process(posted.packageName, settings) { NotificationExtractor.extract(posted) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 走到这里说明处理管线本身抛了（它内部已经各自保护过）。
                // 留痕到不依赖数据库的一处，再落 logcat。
                runCatching {
                    app.serviceStatusRepository.onOutcome("通知处理异常：${e.javaClass.simpleName}")
                }
                LogPolicy.failure(TAG, "处理通知失败", e)
            }
        }
    }

    private suspend fun writeStatus(label: String, block: suspend (AutoLedgerApp) -> Unit) {
        runCatching {
            val app = application as AutoLedgerApp
            block(app)
        }.onFailure { LogPolicy.failure(TAG, label, it) }
    }

    /**
     * 当前系统里同来源的通知快照。
     *
     * `activeNotifications` 是跨进程调用，系统可能抛异常（服务正在断开），
     * 失败时返回空列表——**聚合补全拿不到证据时应当什么都不做**，
     * 而不是退回「最近一条同包通知」（那会把别的交易的金额安到这笔上）。
     */
    private fun activeSiblingsOf(packageName: String): SiblingSnapshot = runCatching {
        SiblingSnapshot.ok(
            activeNotifications.orEmpty()
                .filter { it.packageName == packageName }
                .map { NotificationExtractor.extract(it) },
        )
    }.getOrElse {
        // 跨进程调用在服务断开时会抛：这不是「同组没有子通知」，而是**这次没读到**。
        // 让处理管线据此记成 READ_FAILED，而不是误报成「没有可用子通知」。
        SiblingSnapshot.failed()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "AutoLedgerListener"

        /**
         * 会被交给处理管线的来源。
         *
         * **从 [ParserRegistry] 派生，不在这里维护第二份包名列表**——两份列表迟早会不一致，
         * 而那份不一致会表现为「某个渠道的通知永远不记账」这种难查的问题。
         * 这层过滤的作用只是「在读取通知内容之前」先丢掉无关 App 的通知，
         * 「谁来解析」仍然只由 [ParserRegistry] 决定。
         */
        val SUPPORTED_PACKAGES: Set<String> by lazy { ParserRegistry.default().supportedPackages() }
    }
}
