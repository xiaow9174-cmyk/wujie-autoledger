package com.autoledger.notification

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import com.autoledger.diagnostics.NotificationRebindPolicy
import com.autoledger.diagnostics.ServiceStatusRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * 本进程内的监听连接观测。
 *
 * 只记「这个进程里到底发生过什么」，**不推断当前状态**。进程被杀后它会重新归零，
 * 而那正是需要它的时刻：真机日志里出现过「进程还在、无障碍还在读页面、
 * 通知监听一整天没有任何回调」的情况，靠的就是这份观测去判断要不要重绑。
 */
object ListenerHealth {

    @Volatile
    private var connected = false

    fun markConnected() {
        connected = true
    }

    fun markDisconnected() {
        connected = false
    }

    /** 本进程内是否观测到连接。**不是**「系统层面现在是否连着」——那个 API 不存在。 */
    fun isConnectedInThisProcess(): Boolean = connected
}

/**
 * 通知监听的**有界**重新绑定。
 *
 * ## 什么时候会重绑
 *
 * 1. 系统明确回调了 `onListenerDisconnected`；
 * 2. 打开应用时，权限仍然有效、**以前连上过**、而这个进程里却还没有连接。
 *
 * 第 2 条刻意要求「以前连上过」：全新安装还没连过就重绑是瞎猜，只会制造噪音；
 * 而「曾经连上、这次却没有」是有依据的异常信号。
 *
 * ## 为什么必须这么小心
 *
 * 重绑是系统级操作，次数没有上限就是**循环重绑**：用户已经撤销权限、或系统明确拒绝时，
 * 它会一直试下去。次数与退避都由 [NotificationRebindPolicy] 限制，
 * 每一次都以「最近一次请求绑定的时间 + 本时段次数」持久化为准——
 * **进程重启不会把计数清零**，否则每次被系统拉起都会重来一轮。
 *
 * ## 明确做不到的事
 *
 * 不承诺绕过用户的强制停止，也不承诺补回强制停止期间错过的通知。
 * 这是该 API 层面的限制，不是本实现的缺陷——写在这里以免后来的人误以为补上就好。
 */
object ListenerRebinder {

    /**
     * 尝试一次重绑。**调用方负责放进协程**（内部有退避等待）。
     *
     * @param trigger 写进状态的那句中文原因，用于事后区分是哪条路径触发的。
     * @return 给日志看的说明；null 表示根本没有尝试（权限缺失 / 已恢复 / 超出上限）。
     */
    suspend fun rebind(
        context: Context,
        status: ServiceStatusRepository,
        trigger: String,
    ): String? {
        if (ListenerHealth.isConnectedInThisProcess()) return null

        val decision = try {
            NotificationRebindPolicy.decide(status.current(), System.currentTimeMillis())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        if (!decision.allowed) {
            runCatching { status.onOutcome("通知监听未连接：${decision.reason}") }
            return null
        }

        // 先等退避：解绑/绑定本身有节奏，立刻连打只会和系统打架。
        delay(decision.delayMs)
        // 等的过程中系统可能自己把它接回来了，那就什么都不用做。
        if (ListenerHealth.isConnectedInThisProcess()) return null

        runCatching { status.onRebindRequested() }
        val requested = runCatching {
            NotificationListenerService.requestRebind(
                ComponentName(context, WeChatNotificationListenerService::class.java),
            )
        }.isSuccess
        val note = if (requested) {
            "$trigger：${decision.reason}（系统受理，是否真的连上以「最近一次连接」为准）"
        } else {
            "$trigger：请求重新绑定被系统拒绝"
        }
        runCatching { status.onOutcome(note) }
        return note
    }
}
