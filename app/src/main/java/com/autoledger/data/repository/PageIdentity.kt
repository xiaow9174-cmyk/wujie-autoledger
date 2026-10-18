package com.autoledger.data.repository

import com.autoledger.capture.PaymentPageEvidence
import com.autoledger.util.Fingerprint

/**
 * 一条**页面补记**的身份：同一页反复打开只会留一条待确认。
 *
 * ## 为什么不能只用「金额 + 当前时间」
 *
 * 页面没有交易单号时，旧实现拿 `金额 + 交易时间` 当身份。这在「页面标注了交易时间」的
 * 详情页上成立，但付款完成页**经常不显示交易时间**，于是调用方只能拿读取时刻凑数——
 * 每次无障碍事件都是一个新的毫秒，同一页读 6 次就会攒出 6 条待确认。
 *
 * 所以身份分两种，取决于**时间是怎么来的**：
 *
 * 1. [Page]：页面**自己标注**了交易时间（或显式单号）。身份 = 单号，否则金额 + 那个时间。
 *    反复打开同一页得到同一个时间，天然幂等。
 * 2. [LiveFlow]：页面没标注时间，但它是**刚刚这次付款流程**的完成页。
 *    身份 = **流程的稳定 id** + 金额 + 方向——不包含会变的观察时刻，
 *    所以同一页连续触发多少个事件都只对应一条待确认。
 *
 * 两种身份都带来源包名，避免两个应用的同额补记撞在一起。
 */
sealed interface PageIdentity {

    /** 组成 `notificationKey` 的稳定字符串。**同一笔付款必须每次得到同一个值。** */
    fun key(sourcePackage: String): String

    /**
     * 页面自己给出了可用的身份（单号或标注的交易时间）。
     *
     * @param occurredAt 页面标注的交易时间解析结果。
     */
    data class Page(
        val orderId: String?,
        val amountText: String,
        val occurredAt: Long,
    ) : PageIdentity {
        override fun key(sourcePackage: String): String = Fingerprint.of(
            "page",
            sourcePackage,
            orderId ?: amountText,
            occurredAt.toString(),
        )
    }

    /**
     * 页面没有交易时间，身份来自**这一次实时付款流程**。
     *
     * @param stableFlowId 流程 id，在流程存活期间不变（见 `AlipayPaymentFlowTracker`）。
     * @param amountText 金额文本（`15.87`）。流程 id 理论上已唯一，金额进身份是为了
     *   让「同一条流程被两笔不同金额认领」这种不可能的情况也能被唯一索引挡住。
     */
    data class LiveFlow(
        val stableFlowId: String,
        val amountText: String,
    ) : PageIdentity {
        override fun key(sourcePackage: String): String = Fingerprint.of(
            "page-live",
            sourcePackage,
            stableFlowId,
            amountText,
        )
    }

    companion object {
        /**
         * 按页面证据推导身份：**有单号用单号，否则用金额 + 页面标注的交易时间**。
         * 页面没有标注时间时不要调用它——那种情况属于 [LiveFlow]，由调用方显式构造。
         */
        fun of(payment: PaymentPageEvidence, occurredAt: Long): Page {
            // 方向也进身份：同额反向是两笔不同的账，不该共享一条补记。
            val amount = "${payment.transactionType}|${payment.amount.toPlainString()}"
            return Page(orderId = payment.orderId, amountText = amount, occurredAt = occurredAt)
        }
    }
}
