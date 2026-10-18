package com.autoledger.capture

import com.autoledger.data.model.TransactionType
import java.math.BigDecimal

/**
 * 页面证据：无障碍从**一个页面**读到的一笔交易，微信与支付宝两个提取器共同的产出。
 *
 * ## 为什么必须是同一个类型
 *
 * 补全链路（[com.autoledger.data.repository.TransactionRepository.savePendingFromPage] /
 * `hasPageBackedPending`）对「页身份」有一套判据（有单号用单号，没有就用金额 + 交易时间）。
 * 如果微信与支付宝各有一个证据类型，这两套判据就会分叉——同一页面反复打开算不算同一笔、
 * 补记要不要被随后到达的通知收掉，都会在两个来源上表现不一致。所以证据只有这一个形状，
 * 差异全部留在各自的提取器里。
 *
 * ## 刻意不含的东西
 *
 * [rawText] 是唯一的内容字段，且只用于「生成待确认补记」时的追溯，入库有上限
 * （[com.autoledger.data.repository.TransactionRepository.RAW_TEXT_LIMIT]）。
 * 其余字段都是**已收敛的判断结果**（金额、方向、状态、商户），不是页面原文。
 */
data class PaymentPageEvidence(
    /** 始终为**正数**：符号是方向线索，不属于金额本身。 */
    val amount: BigDecimal,
    /** 商户 / 收款方 / 付款对象。没有唯一可信候选时为 null——**不猜**。 */
    val merchant: String?,
    val rawText: String,
    /**
     * 页面上**显式标注**的交易时间（`交易时间 2026-09-27 14:30`）解析结果，没有就是 null。
     *
     * 只认带标签的时间：状态栏时钟不能当交易时间，用它会把一笔旧交易的时间安到刚发生的同额账单上。
     */
    val paymentTimeHint: Long? = null,
    /** 支付状态。**只有 [PageStatus.COMPLETED] 才允许补字段或生成补记。** */
    val status: PageStatus = PageStatus.COMPLETED,
    /** 页面上显式标注的交易单号；有就用它做同一笔的身份，没有就不假设订单号存在。 */
    val orderId: String? = null,
    /** 金额来自详情页的**带符号数字**（`-36.80`，没有货币符号），已取绝对值。 */
    val amountFromSignedDecimal: Boolean = false,
    /**
     * 这笔交易的方向。关联时账单方向必须与它一致，否则不许补——同额反向是两笔不同的账。
     *
     * 默认支出，因为绝大多数页面读的是付款/消费；支付宝收款这类收入页由提取器显式给出收入。
     */
    val transactionType: TransactionType = TransactionType.EXPENSE,
    /** 不含具体商户/金额的字段取证摘要，仅供本机诊断。 */
    val merchantDiagnostic: String? = null,
)

/** 页面上读到的支付状态。**只有 [PageStatus.COMPLETED] 才允许补字段或生成补记。** */
enum class PageStatus { COMPLETED, FAILED, PENDING }
