package com.autoledger.capture

import com.autoledger.data.model.TransactionType
import java.math.BigDecimal

/**
 * 「页面先到、通知后到」时暂存的商户证据。
 *
 * ## 为什么需要它
 *
 * 增强识别（无障碍）只在**页面已经打开**时读得到商户，而通知什么时候来由系统决定：
 * 用户点了付款、支付结果页先出现在眼前，通知可能几秒后才被投递，甚至在聚合摘要里排队。
 * 页面先到的那一次如果只做「查已有账单」，就会**什么也查不到**，然后证据随之丢失——
 * 通知到账时再没人知道页面上写着「遇见小面」。
 *
 * 所以反过来也要能补：页面读到商户时先把它记在这里，账单入库后再来认领。
 *
 * ## 边界（都是刻意的）
 *
 * - **只在内存里**。证据的价值只在「页面比通知早几秒」这个窗口内；进程重启就丢，
 *   这是明确的取舍而不是缺陷：把支付结果页的内容落盘，代价（隐私面、迁移、清理责任）
 *   远大于它可能挽回的那一次补全。**重启后的行为就是丢弃**。
 * - **有上限、有有效期**。[capacity] 与 [ttlMillis] 之外的一律丢弃，
 *   不给「无限重试」留后门。
 * - **认领即消费**（[claim]）：同一条证据不可能补到第二笔账上。
 * - **候选不唯一就不补**：同一来源、同一金额、同一时间窗里有两条证据时，
 *   无从判断哪条属于哪一笔，宁可都不补。
 */
class MerchantEvidenceStore(
    private val capacity: Int = DEFAULT_CAPACITY,
    private val ttlMillis: Long = DEFAULT_TTL_MILLIS,
) {

    /**
     * 一条页面证据。**只有商户名、金额、时间与来源**——不保存页面原文，
     * 也不保存订单号之类的东西（本来也拿不到，见类注释）。
     */
    data class Evidence(
        val sourcePackage: String,
        val amount: BigDecimal,
        val merchant: String,
        /** 页面标注的交易时间；页面没写就是读取时刻。用于与账单发生时间比对。 */
        val occurredAt: Long,
        /** 读到这一页的时刻。有效期按它算——按交易时间算会让一笔旧页面立刻失效。 */
        val observedAt: Long = System.currentTimeMillis(),
        /** 页面证据天然是「一笔支付」，所以方向是支出。 */
        val transactionType: TransactionType = TransactionType.EXPENSE,
        /** 已验证的页身份/实时流程身份，仅内存保留。 */
        val identity: String? = null,
    )

    private val entries = ArrayDeque<Evidence>()

    /** 记下一条页面证据。同来源同金额同商户的重复事件只留一条，不会把容量挤爆。 */
    @Synchronized
    fun record(evidence: Evidence, now: Long = System.currentTimeMillis()) {
        purge(now)
        entries.removeAll {
            it.sourcePackage == evidence.sourcePackage &&
                it.amount.compareTo(evidence.amount) == 0 &&
                it.merchant == evidence.merchant &&
                it.transactionType == evidence.transactionType &&
                it.identity == evidence.identity &&
                it.occurredAt == evidence.occurredAt
        }
        entries.addLast(evidence)
        while (entries.size > capacity) entries.removeFirst()
    }

    /**
     * 账单入库后认领证据：命中就**取走**（消费掉），不命中返回 null。
     *
     * 返回 null 有两种情况，调用方无需区分：没有证据，或者候选不唯一。
     * 后者**不消耗**任何证据——猜错一笔比不补更糟，那些证据留到过期自然消失。
     */
    @Synchronized
    fun claim(
        sourcePackage: String,
        amount: BigDecimal,
        transactionType: TransactionType,
        now: Long = System.currentTimeMillis(),
        occurredAt: Long = now,
        windowMillis: Long = 60_000L,
    ): Evidence? {
        purge(now)
        val matches = entries.filter {
            it.sourcePackage == sourcePackage &&
                kotlin.math.abs(it.occurredAt - occurredAt) <= windowMillis &&
                it.transactionType == transactionType &&
                it.amount.compareTo(amount) == 0
        }
        val only = matches.singleOrNull() ?: return null
        entries.remove(only)
        return only
    }

    /** 丢弃过期证据。每次读写都顺手做一次，不依赖定时任务。 */
    @Synchronized
    fun purge(now: Long = System.currentTimeMillis()) {
        entries.removeAll { now - it.observedAt > ttlMillis }
    }

    @Synchronized
    fun size(): Int = entries.size

    /** 只读快照，给诊断用：数量与来源，不含商户名。 */
    @Synchronized
    fun pendingSources(): List<String> = entries.map { it.sourcePackage }

    @Synchronized
    fun clear() = entries.clear()

    companion object {
        /**
         * 上限 16 条。真实场景里「页面先到」的窗口只有几秒，够不着这个数；
         * 触到它说明证据没有在被消费，继续堆下去只会让匹配变得越来越不确定。
         */
        const val DEFAULT_CAPACITY = 16

        /**
         * 有效期 10 分钟。
         *
         * 比反方向（通知先到、页面后到）的 5 分钟宽一些：那是用户主动去看结果页，
         * 而这里是**通知延迟**才用得上，系统省电策略能把通知压后几分钟。
         * 再宽就会开始和「同一天另一笔同额消费」撞上。
         */
        const val DEFAULT_TTL_MILLIS = 10L * 60_000L
    }
}
