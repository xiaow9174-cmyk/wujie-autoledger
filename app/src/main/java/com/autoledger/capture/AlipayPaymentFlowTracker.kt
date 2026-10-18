package com.autoledger.capture

import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import java.util.concurrent.atomic.AtomicLong

/**
 * 支付宝**实时付款流程**的短时证据。
 *
 * ## 为什么需要它
 *
 * 真机日志（2026-10-09 12:13）里，一笔点餐付款走完了
 * 「订单页（有金额、有『去支付』）→ 付款确认页（实付 15.87、有『极速付款』）→ 付款完成页」，
 * 但**付款完成页没有显示交易时间**。旧实现把「页面标注的交易时间」当成生成待确认补记的**前提**，
 * 于是这一页被记成「页面证据不完整，未生成补记」并丢弃——一笔真实付款彻底漏记。
 *
 * 不能简单地把 `payment.paymentTimeHint ?: System.currentTimeMillis()` 用在所有页面上：
 * 用户打开昨天、上个月的历史订单详情页时，那会把它记成**今天**的一笔支出。
 *
 * 所以「用观察时间当临时交易时间」这件事必须有依据：**必须是刚刚发生的这一条付款流程**。
 * 这个类是那份依据——它只记录**刚刚看到过的**付款前页面与确认页，并在几分钟后自然过期。
 *
 * ## 三条边界
 *
 * 1. **只在内存里。** 进程重启后不恢复任何旧流程——「几个小时前的那一页」永远不会认领成功。
 *    （这与 [MerchantEvidenceStore] 的取舍一致：页面原文与流程状态都不落盘。）
 * 2. **自动过期。** 超过 [retainWindowMillis]（默认 2 分钟）的流程一律丢弃。
 *    时间从**第一次看到那一页**算起，而不是每次事件刷新——否则停在付款页上会把它无限续期。
 * 3. **不唯一就不猜。** 同时匹配到两条流程时返回 null（[Resolution.Ambiguous]），
 *    调用方既不生成补记，也不拿一个模棱两可的时间去记账。
 *
 * 纯逻辑、可注入时钟与 id 生成器，因此能在 JVM 上完整测试，不需要设备。
 */
class AlipayPaymentFlowTracker(
    private val now: () -> Long = System::currentTimeMillis,
    private val newFlowId: () -> String = defaultFlowId(),
    /**
     * 流程保留窗口（毫秒）。默认 [RETAIN_WINDOW_MILLIS]；测试注入更小的值来验证过期，
     * 就不必真等两分钟。
     */
    private val retainWindowMillis: Long = RETAIN_WINDOW_MILLIS,
) {

    /** 流程走到哪一步。**只有完成页能让流程进入 [COMPLETED]。** */
    enum class FlowState {
        /** 付款前页面：订单页（`去支付`）或付款确认页（`极速付款`）。**绝不能记账。** */
        PRE_PAYMENT,

        /** 已经看到完成页并认领了这条流程。 */
        COMPLETED,
    }

    /** 一次付款流程在内存里的全部证据。**不含页面原文，也不含订单号。** */
    data class LivePaymentFlow(
        /**
         * 这次流程的稳定标识。
         *
         * 「同一页连续触发多个 AccessibilityEvent 只生成一条待确认」靠它：
         * 每次读取的 `readId` 都带时间戳，会变；这个 id 在流程存活期间不变。
         */
        val stableFlowId: String,
        val sourcePackage: String,
        /** 页面上读到的商户（可能为 null——确认页上商户常常没有标签）。 */
        val merchant: String?,
        /** 页面上的**实际支付金额**（确认页的实付，不是订单原价）。 */
        val payableAmount: BigDecimal,
        val transactionType: TransactionType,
        /** **第一次**看到这条流程的时刻。保留窗口从它算起。 */
        val firstObservedAt: Long,
        val lastObservedAt: Long,
        val state: FlowState,
        /** 完成页首次被认领的时刻；此后不再变，保证 `provisionalOccurredAt` 稳定。 */
        val provisionalOccurredAt: Long?,
        /**
         * 这条流程已经被**页面自带交易时间**的那条路径用掉了。
         *
         * 与「完成页认领过」必须分开：完成页认领后还要能被**同一页**的后续事件复用（幂等），
         * 而页面自带时间记过的那一笔已经落到待确认里了，不该再被另一页认领。
         */
        val consumedByPageTime: Boolean = false,
    )

    /** 匹配结果。三态分开是刻意的：**「没匹配上」与「匹配到两条」都要能说出来**。 */
    sealed interface Resolution {
        data class Matched(val flow: LivePaymentFlow) : Resolution
        data object None : Resolution
        data object Ambiguous : Resolution
    }

    private val lock = Any()
    private val flows = LinkedHashMap<String, LivePaymentFlow>()

    /**
     * 记下/更新一次**付款前**观察（订单页或付款确认页）。**不产生任何账单**。
     *
     * 同一来源、同一金额、同一商户的连续观察会归到同一条流程：用户在订单页停留时
     * 无障碍会读出多次，那是一条流程，不是多条。
     */
    fun observePrePayment(
        sourcePackage: String,
        amount: BigDecimal,
        merchant: String?,
        transactionType: TransactionType,
        supersedes: Int = PRE_PAYMENT_LOOKBACK,
    ): LivePaymentFlow = synchronized(lock) {
        val at = now()
        purgeLocked(at)
        val existing = flows.values
            .filter { it.state == FlowState.PRE_PAYMENT && sameFlow(it, sourcePackage, amount, merchant, transactionType) }
            .takeLast(supersedes.coerceAtLeast(1))
            .lastOrNull()
        if (existing != null) {
            val updated = existing.copy(
                lastObservedAt = at,
                // 商户后补上有价值（确认页才有商户），但**不**因此改变流程身份。
                merchant = merchant ?: existing.merchant,
            )
            flows[updated.stableFlowId] = updated
            return@synchronized updated
        }
        val created = LivePaymentFlow(
            stableFlowId = newFlowId(),
            sourcePackage = sourcePackage,
            merchant = merchant,
            payableAmount = amount,
            transactionType = transactionType,
            firstObservedAt = at,
            lastObservedAt = at,
            state = FlowState.PRE_PAYMENT,
            provisionalOccurredAt = null,
        )
        flows[created.stableFlowId] = created
        created
    }

    /**
     * 完成页认领一条**刚刚**的付款流程。
     *
     * 判据（全部满足）：
     *
     * - 同一来源；方向一致；
     * - **金额完全相等**（[BigDecimal.compareTo]——`15.87` 与 `15.870` 是同一个数）；
     * - **流程还活着**：距第一次观察不超过 [retainWindowMillis]；
     * - 页面上读到商户时，流程里的商户（如果有）必须一致；
     * - **只剩一条**。两条都能匹配时返回 [Resolution.Ambiguous]，绝不挑一条。
     *
     * 命中之后流程被标记为 [FlowState.COMPLETED] 并冻结 `provisionalOccurredAt`——
     * 同一页反复触发时拿到的是同一条流程、同一个时间、同一个身份。
     */
    fun observeCompletion(
        sourcePackage: String,
        amount: BigDecimal,
        merchant: String?,
        transactionType: TransactionType,
        pageTimeHint: Long? = null,
    ): Resolution = synchronized(lock) {
        val at = now()
        purgeLocked(at)
        val matching = flows.values
            // 历史详情页不能领取刚刚付款的商户；页面时间与实时流程分别核对。
            .filter { pageTimeHint == null || pageTimeHint in (it.firstObservedAt - 5_000L)..(at + 5_000L) }
            .filter { it.sourcePackage == sourcePackage && it.transactionType == transactionType }
            .filter { it.payableAmount.compareTo(amount) == 0 }
            .filter { it.merchant == null || merchant == null || it.merchant == merchant }

        // **还没被认领的流程优先**：它才是「刚刚这一次付款」。
        // 与此同时，同一页反复触发时命中的是已经认领过的那一条（见下），
        // 于是「新流程优先」不会让重复事件变成两条补记。
        val fresh = matching.filter { it.state == FlowState.PRE_PAYMENT }.distinctBy { it.stableFlowId }
        if (fresh.size > 1) return@synchronized Resolution.Ambiguous

        val claimed = fresh.singleOrNull()?.let { flow ->
            flow.copy(
                lastObservedAt = at,
                state = FlowState.COMPLETED,
                provisionalOccurredAt = flow.provisionalOccurredAt ?: at,
                merchant = flow.merchant ?: merchant,
            )
        } ?: matching
            .filter { it.state == FlowState.COMPLETED && !it.consumedByPageTime }
            .distinctBy { it.stableFlowId }
            .singleOrNull()
            ?.let { flow -> flow.copy(lastObservedAt = at, merchant = flow.merchant ?: merchant) }
            ?: return@synchronized Resolution.None

        // 已经认领过的流程直接复用：**流程 id 与临时交易时间都不变**，
        // 于是同一页连续触发 6 次事件只会对应同一条待确认（幂等由唯一索引再兜一层）。
        flows[claimed.stableFlowId] = claimed
        Resolution.Matched(claimed)
    }

    /**
     * 页面上**标注了**交易时间时不需要流程：那条时间是比观察时间更强的证据。
     * 这里只把流程记成已完成、不再参与后续匹配，避免它被另一笔同额付款认领。
     */
    fun markConsumed(
        sourcePackage: String,
        amount: BigDecimal,
        transactionType: TransactionType,
    ) = synchronized(lock) {
        val at = now()
        purgeLocked(at)
        flows.values
            .filter { it.state == FlowState.PRE_PAYMENT }
            .filter { it.sourcePackage == sourcePackage && it.transactionType == transactionType }
            .filter { it.payableAmount.compareTo(amount) == 0 }
            .toList()
            .forEach { flow ->
                flows[flow.stableFlowId] = flow.copy(
                    state = FlowState.COMPLETED,
                    provisionalOccurredAt = flow.provisionalOccurredAt ?: at,
                    lastObservedAt = at,
                    consumedByPageTime = true,
                )
            }
    }

    /** 只读快照，给诊断用：数量与状态，**不含商户名与金额**。 */
    fun pendingCount(): Int = synchronized(lock) {
        purgeLocked(now())
        flows.values.count { it.state == FlowState.PRE_PAYMENT }
    }

    /** 清掉全部流程（进程重启 / 清空数据时用）。 */
    fun clear() = synchronized(lock) { flows.clear() }

    private fun purgeLocked(at: Long) {
        flows.entries.removeAll { at - it.value.firstObservedAt > retainWindowMillis }
    }

    /**
     * 两次付款前观察是不是**同一条流程**。
     *
     * 商户按**精确相等**比较（两个都为空也算相等）：付款前页面上的商户常常读不出来，
     * 若把「有商户」与「没商户」当成同一条，两笔同额付款就会被并成一条流程，
     * 完成页到时就无从判断它属于哪一笔——那正是「不唯一就不猜」要拦的情况。
     */
    private fun sameFlow(
        flow: LivePaymentFlow,
        sourcePackage: String,
        amount: BigDecimal,
        merchant: String?,
        transactionType: TransactionType,
    ): Boolean = flow.sourcePackage == sourcePackage &&
        flow.transactionType == transactionType &&
        flow.payableAmount.compareTo(amount) == 0 &&
        flow.merchant == merchant

    companion object {
        /**
         * 流程的保留窗口：**2 分钟**。
         *
         * 从订单页到付款完成通常只有几秒；2 分钟足够容纳「点开确认页犹豫一下再付」，
         * 又短到昨天的历史订单详情页永远匹配不上（于是它不会被记成今天的支出）。
         */
        const val RETAIN_WINDOW_MILLIS: Long = 2L * 60_000L

        /** 同一流程连续的付款前观察最多回看几条——用于把「同一次停留」归到一条流程。 */
        private const val PRE_PAYMENT_LOOKBACK = 4

        /**
         * 默认的流程 id 生成器。
         *
         * 只是**进程内的稳定标识**，不是交易身份，也不会落盘成账单指纹的一部分；
         * 所以「进程内自增 + 进程启动时刻」就够，不需要随机数或设备信息。
         */
        private fun defaultFlowId(): () -> String {
            val sequence = AtomicLong()
            val boot = System.currentTimeMillis().toString(36)
            return { "alipay-flow-$boot-${sequence.incrementAndGet()}" }
        }
    }
}
