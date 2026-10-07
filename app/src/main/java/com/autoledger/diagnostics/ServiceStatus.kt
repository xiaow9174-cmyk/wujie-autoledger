package com.autoledger.diagnostics

import com.autoledger.notification.SourceName

/**
 * 采集链路的可观测状态。
 *
 * ## 为什么每一项都必须带时间
 *
 * 「服务是否已连接」单独一个布尔值是**谎言的来源**：它可能是上个进程写下的，
 * 而这个进程里监听服务早就没了。真机日志已经暴露过这一点——10-01 的连接事件之后，
 * 10-02 一整天没有任何通知回调，事后完全无法判断当时监听是不是还活着。
 *
 * 所以这里的状态全部是**带时间戳的观测**，界面与导出按「最近一次观测」表述，
 * 而不是断言一个没有时间依据的当前值。
 *
 * ## 反过来也不许乱推断
 *
 * **「一段时间没有通知」不等于「服务已断开」**——用户可能只是没收到支付通知。
 * 所以这里没有「多久没回调就算掉线」这种字段，只有「最近一次回调发生在什么时候」。
 */
data class ServiceStatus(
    /** 最近一次 `onListenerConnected`（本机时钟）。 */
    val listenerConnectedAt: Long? = null,

    /** 最近一次 `onListenerDisconnected`。 */
    val listenerDisconnectedAt: Long? = null,

    /** 最近一次**允许来源**的通知回调时间。 */
    val lastNotificationAt: Long? = null,

    /** 上面那条通知来自哪个包名。 */
    val lastNotificationSource: String? = null,

    /** 最近一次页面读取时间（无论读成没读成）。 */
    val lastPageReadAt: Long? = null,

    /** 最近一次页面读取的结果（[PageReadResult] 的文字）。 */
    val lastPageReadResult: String? = null,

    /** 最近一次「已成功识别」或「处理失败」的时间。 */
    val lastOutcomeAt: Long? = null,

    /** 上面那条结果本身。成功与失败都写在这里，**失败不静默**。 */
    val lastOutcome: String? = null,

    /** 最近一次请求重新绑定监听的时间。 */
    val lastRebindAt: Long? = null,

    /** 当前这一段时间窗内已经重试过几次。 */
    val rebindAttemptsInWindow: Int = 0,

    /** 上面那个计数的时间窗起点。 */
    val rebindWindowStartedAt: Long? = null,
)

/** 一次页面读取的结论，写进 [ServiceStatus.lastPageReadResult]。 */
enum class PageReadResult(val text: String) {
    ROOT_MISSING("窗口根节点未出现"),
    NO_TEXT("页面没有任何可读文字"),
    LOADING("页面仍在加载"),
    READ_FAILED("读取页面时出错"),
    LEFT_APP("已离开目标应用"),
    NOT_RECOGNISED("有可读文字但认不出是哪种页面"),
    TRANSACTION("读到交易页面"),
}

/**
 * 通知监听「重新绑定」的**有界**策略。
 *
 * ## 为什么需要重绑
 *
 * `NotificationListenerService` 被系统解绑时通常会给一次 `onListenerDisconnected`，
 * 但真机上也出现过**一声不响就没了**的情况（系统回收进程后只把无障碍服务重新拉起）。
 * 这时只有主动 `requestRebind` 才能把监听要回来。
 *
 * ## 为什么必须是有界的
 *
 * 重绑是系统级操作。没有上限的重绑就是**循环重绑**：用户根本没授权、或者系统
 * 明确拒绝时，它会一直试下去，白耗电还刷日志。所以这里同时限制
 * **一个时间窗内的次数**与**两次之间的退避**。
 *
 * 明确不承诺的事：绕过用户的强制停止、或恢复强制停止期间错过的通知——
 * 那两件事在这个 API 层面就做不到，写在这里以免后来的人以为它做不到是本实现的缺陷。
 */
object NotificationRebindPolicy {

    /** 一个时间窗内最多重绑几次。 */
    const val MAX_ATTEMPTS_PER_WINDOW = 3

    /** 计数窗口长度。窗口过去之后重新计数——**不是**永久封顶。 */
    const val WINDOW_MS = 10L * 60_000L

    /** 第 1/2/3 次重绑前的等待。退避而不是立刻连打，避免和系统解绑/绑定的节奏打架。 */
    private val BACKOFF_MS = longArrayOf(2_000L, 10_000L, 60_000L)

    data class Decision(
        /** false 表示这一次不再重试。 */
        val allowed: Boolean,
        /** 请求重绑前等待的毫秒数。 */
        val delayMs: Long,
        /** 给日志与界面看的中文说明——**有界**这件事必须写出来，否则用户会以为它会一直试。 */
        val reason: String,
    )

    fun decide(status: ServiceStatus, at: Long): Decision {
        val windowStarted = status.rebindWindowStartedAt
        val attempts = if (windowStarted == null || at - windowStarted >= WINDOW_MS) {
            0
        } else {
            status.rebindAttemptsInWindow
        }
        if (attempts >= MAX_ATTEMPTS_PER_WINDOW) {
            return Decision(
                allowed = false,
                delayMs = 0L,
                reason = "本时段已重试 $MAX_ATTEMPTS_PER_WINDOW 次，不再重试；" +
                    "请检查通知使用权是否仍然有效",
            )
        }
        return Decision(
            allowed = true,
            delayMs = BACKOFF_MS[attempts.coerceIn(0, BACKOFF_MS.lastIndex)],
            reason = "第 ${attempts + 1}/$MAX_ATTEMPTS_PER_WINDOW 次重新绑定",
        )
    }
}

/**
 * 把采集状态写成人话。
 *
 * 抽成纯函数：界面卡片与**日志导出头**都要用它，两处各写一份必然漂移，
 * 而漂移的表现是「测试者截图里的状态和导出文件里的状态不一致」。
 */
object ServiceStatusText {

    fun lines(
        status: ServiceStatus,
        permissionGranted: Boolean,
        connectedInThisProcess: Boolean,
        format: (Long) -> String,
    ): List<String> = buildList {
        add("系统通知使用权：${if (permissionGranted) "已授予" else "未授予"}")
        add(
            "本进程监听连接：" + when {
                connectedInThisProcess -> "已连接"
                status.listenerDisconnectedAt != null -> "已断开"
                else -> "尚未观测到连接"
            },
        )
        add("最近一次连接：" + (status.listenerConnectedAt?.let(format) ?: "从未"))
        add("最近一次断开：" + (status.listenerDisconnectedAt?.let(format) ?: "无记录"))
        add(
            "最近一次来源通知回调：" + (status.lastNotificationAt?.let {
                "${format(it)}（${SourceName.of(status.lastNotificationSource.orEmpty())}）"
            } ?: "从未"),
        )
        add("最近一次页面读取：" + (status.lastPageReadAt?.let {
            "${format(it)}（${status.lastPageReadResult ?: "无结论"}）"
        } ?: "从未"))
        add("最近一次识别或失败：" + (status.lastOutcomeAt?.let {
            "${format(it)}（${status.lastOutcome ?: "无说明"}）"
        } ?: "从未"))
        add(
            "最近一次重新绑定：" + (status.lastRebindAt?.let {
                "${format(it)}（本时段已试 ${status.rebindAttemptsInWindow}/" +
                    "${NotificationRebindPolicy.MAX_ATTEMPTS_PER_WINDOW} 次）"
            } ?: "未重试过"),
        )
        add("没有通知回调**不代表**服务已断开：这一栏只说明最近一次回调是什么时候。")
    }
}
