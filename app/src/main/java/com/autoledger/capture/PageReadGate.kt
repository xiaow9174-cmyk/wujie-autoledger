package com.autoledger.capture

/**
 * 无障碍「读一次页面」的调度闸门。
 *
 * ## 为什么需要它
 *
 * 一个支付详情页在渲染过程中会连发多个无障碍事件（窗口变化、内容变化、焦点移动），
 * 而且**先出现的是加载窗口**：真机日志里那一页先读到的是「微信支付 + 进度条」，
 * 正文是一秒后才有的。不加节制地并发读树，轻则互相踩，重则同一页的重复诊断把日志刷满。
 *
 * ## 三条约束
 *
 * 1. **同一时刻只允许一个读取**（`inFlight`）——读取期间到达的事件由调用方合并成
 *    「需要再读一次」，读取一结束就处理**最新**那一次，而不是丢弃。
 * 2. **两次读取至少间隔 [minIntervalMs]**——把一次连续渲染合成一次读。
 *    限流窗口内到达的请求返回 [Decision.Wait]，等窗口过去再读，**不是丢掉**。
 * 3. **一阵之内有总次数与总时长上限**（[maxReadsPerBurst] / [burstWindowMs]）——
 *    页面持续变化时也不能变成无限后台轮询。
 *
 * 这不是「限流后丢数据」：这里是**补全链路**（读到就补、读不到不影响记账），
 * 而真正需要完整性的通知链路走的是 `NotificationListenerService`，与本闸无关。
 *
 * 时钟可注入，因此整套时序能在 JVM 上确定性地复现，不靠真实睡眠。
 */
class PageReadGate(
    private val minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS,
    private val maxReadsPerBurst: Int = DEFAULT_MAX_READS_PER_BURST,
    private val burstWindowMs: Long = DEFAULT_BURST_WINDOW_MS,
    private val now: () -> Long = System::currentTimeMillis,
) {

    sealed interface Decision {
        /** 可以读，配额已占用。**读完（无论成败）必须调用 [finish]**。 */
        data object Start : Decision

        /** 还没到最小间隔：[ms] 毫秒之后再 [request] 一次。 */
        data class Wait(val ms: Long) : Decision

        /** 现在不该读：正在读，或这一阵已经读够了。 */
        data object Stop : Decision
    }

    private var inFlight = false
    private var burstStartAt = 0L
    private var burstReads = 0
    private var lastStartedAt = 0L

    /**
     * 请求读一次。
     *
     * 读取进行中再请求 → [Decision.Stop]：调用方本就该把「读取期间又变了」记成
     * 待处理状态，等 [finish] 之后再请求，而不是并发起第二次读取。
     */
    @Synchronized
    fun request(at: Long = now()): Decision {
        if (inFlight) return Decision.Stop
        resetBurstIfExpired(at)
        if (burstReads >= maxReadsPerBurst) return Decision.Stop
        val sinceLast = at - lastStartedAt
        if (lastStartedAt > 0L && sinceLast < minIntervalMs) {
            return Decision.Wait(minIntervalMs - sinceLast)
        }
        start(at)
        return Decision.Start
    }

    /** 一次读取结束（无论成败）。**必须调用**，否则闸门会永远关着。 */
    @Synchronized
    fun finish() {
        inFlight = false
    }

    @Synchronized
    fun busy(): Boolean = inFlight

    /** 这一阵已经读了几次。诊断用，也便于测试断言「有界」。 */
    @Synchronized
    fun readsInBurst(): Int = burstReads

    private fun start(at: Long) {
        if (burstReads == 0) burstStartAt = at
        burstReads++
        lastStartedAt = at
        inFlight = true
    }

    /** 一「阵」是有界的：超过 [burstWindowMs] 就重新开一阵，于是页面再次变化时还能读。 */
    private fun resetBurstIfExpired(at: Long) {
        if (burstReads > 0 && at - burstStartAt > burstWindowMs) {
            burstReads = 0
        }
    }

    companion object {
        /** 300ms：够合并一次连续的渲染事件，又不会让人觉得页面在「卡顿」。 */
        const val DEFAULT_MIN_INTERVAL_MS = 300L

        /**
         * 一阵最多读几次。
         *
         * 真机证据：从「只有微信支付和进度条」到正文出现，期间会连续发若干事件；
         * 6 次 × 300ms 起，足以跨过加载窗口，又不至于把一次页面停留变成持续读取。
         */
        const val DEFAULT_MAX_READS_PER_BURST = 6

        /** 一阵的总时长上限。超过它，下一阵重新计数——**不是**无休止重试。 */
        const val DEFAULT_BURST_WINDOW_MS = 15_000L
    }
}
