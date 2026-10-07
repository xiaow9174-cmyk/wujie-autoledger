package com.autoledger.diagnostics

import kotlinx.coroutines.CancellationException

/**
 * 诊断写入的**有界**出口。
 *
 * ## 要解决的问题
 *
 * 诊断本身写在一个数据库里，而「诊断写入失败」最常见的原因恰恰是**数据库不可用**。
 * 不做任何处理时，这条链路会变成：
 *
 * ```
 * 写诊断失败 → 记一条「诊断写入失败」→ 又失败 → 再记一条 → …
 * ```
 *
 * 也就是**递归写日志 + 无限重试**，而且每一次都在跟那个已经坏掉的数据库较劲。
 *
 * ## 做法
 *
 * 连续失败达到 [failureLimit] 次就进入 [cooldownMs] 冷却：冷却期内**不再尝试写库**，
 * 只把「诊断写入已暂停」这件事交给一个**不依赖数据库**的出口（[onSuspended]，生产上写进
 * `ServiceStatusRepository`）。冷却结束后允许再试一次——一次探针，不是重试风暴。
 *
 * ## 边界
 *
 * 诊断写入**永远不影响记账**：[record] 不抛异常，调用方在记账路径上可以直接用，
 * 不需要再包一层 try。取消（协程被取消）照常抛出，否则协程的取消语义会被吞掉。
 */
class DiagnosticSink(
    private val write: suspend (title: String, detail: String, captureId: String?) -> Unit,
    /**
     * 冷却开始时的通告。**必须走不依赖数据库的通道**，否则这条通告会和它要报告的那件事
     * 一起失败。
     */
    private val onSuspended: suspend (String) -> Unit = {},
    private val failureLimit: Int = DEFAULT_FAILURE_LIMIT,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val now: () -> Long = System::currentTimeMillis,
) {

    private var consecutiveFailures = 0
    private var suspendedUntil = 0L
    private var notifiedSuspension = false

    /**
     * 写一条诊断。
     *
     * @return true 表示确实写出去了；false 表示写失败、或正处在冷却期内没有尝试。
     */
    suspend fun record(title: String, detail: String, captureId: String? = null): Boolean {
        if (now() < suspendedUntil) return false
        return try {
            write(title, detail, captureId)
            consecutiveFailures = 0
            notifiedSuspension = false
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            consecutiveFailures++
            if (consecutiveFailures >= failureLimit) {
                suspendedUntil = now() + cooldownMs
                consecutiveFailures = 0
                if (!notifiedSuspension) {
                    notifiedSuspension = true
                    // 通告本身也失败就算了：这里已经是最后的出口，再套一层只会变成新的递归。
                    runCatching { onSuspended("诊断写入连续失败 ${failureLimit} 次，已暂停 ${cooldownMs / 1000} 秒；${reasonOf(e)}") }
                }
            }
            false
        }
    }

    /** 当前是否处于冷却期。界面与测试用它解释「为什么这段时间没有新诊断」。 */
    fun suspended(): Boolean = now() < suspendedUntil

    private fun reasonOf(e: Exception): String = e.javaClass.simpleName

    companion object {
        const val DEFAULT_FAILURE_LIMIT = 3
        const val DEFAULT_COOLDOWN_MS = 60_000L
    }
}
