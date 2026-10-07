package com.autoledger.capture

import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.local.PendingTransactionEntity
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal

/**
 * 通知账单 ↔ 无障碍事件的关联。
 *
 * ## 为什么是「补字段」而不是「先建后并」
 *
 * 架构上比较过两条路：
 *
 * - **A：通知先落待确认，等 2–5 秒无障碍补全，再入账。** 问题是无障碍要用户手动开启、
 *   还要恰好停在结果页——绝大多数情况下根本不会触发。把入账押在它身上，
 *   等于每笔微信支付都可能永远停在待确认。参考项目把待确认放在内存里的教训就在眼前。
 * - **B（本实现）：通知先正常入账，无障碍事后补一个缺失的商户。**
 *   失败模式是**降级而不是丢数据**：无障碍没来，账单照样是金额正确的未分类支出。
 *
 * ## 匹配条件（全部满足，宁缺勿错）
 *
 * 1. 来源一致；
 * 2. **方向一致**（支付结果页读到的是支出，不能补到同额收入/转账上）；
 * 3. **金额完全相等**（[BigDecimal.compareTo]，不是 `equals`——`27.50` 与 `27.5` 是同一笔钱）；
 * 4. 时间差在 [windowMillis] 内；
 * 5. 那笔账单**当前没有商户**，而且商户位**没有被用户动过**——绝不覆盖用户已经填过或清空的；
 * 6. **候选唯一**。同一来源、同一金额、同窗口里有两笔都没有商户时，无法判断页面属于哪一笔，
 *    这时什么都不做。
 *
 * **没有订单号可用，也不假设它有。** 真实页面上的单号既不一定有、也不一定能读到，
 * 更不一定与通知里的字段对得上；靠一个拿不到的东西做匹配，只会在真机上静默失效。
 * 所以匹配就停在上面的六条上，多义时交给「候选唯一」这一条来兜底。
 *
 * 与 [TransferCompletionCorrelator] 的关系：那个负责「转账待确认项补金额」，
 * 这个负责「已入账交易补商户」。两条路径处理的记录状态不同，互不重叠。
 */
object PaymentEventCorrelator {

    data class Match(val transactionId: Long, val merchant: String)

    /**
     * @param candidates 同来源、时间窗内的候选账单。**由调用方按窗口查询后传入**，
     *   这样这层逻辑是纯函数，可以在 JVM 上单测，不需要 Room。
     */
    fun match(
        event: CapturedFinancialEvent,
        candidates: List<TransactionEntity>,
        windowMillis: Long = DEFAULT_WINDOW_MILLIS,
    ): Match? {
        val merchant = event.merchantCandidate() ?: return null
        val amount = event.amount ?: return null

        val sameAmount = candidates.filter { candidate ->
            candidate.sourcePackage == event.sourcePackage &&
                candidate.transactionType == event.transactionType &&
                candidate.merchant.isNullOrBlank() &&
                !candidate.merchantEditedByUser &&
                candidate.amount.compareTo(amount) == 0 &&
                kotlin.math.abs(candidate.occurredAt - event.occurredAt) <= windowMillis
        }
        // 两笔同额交易都没有商户时，页面上的商户属于哪一笔无从判断。
        val only = sameAmount.singleOrNull() ?: return null
        return Match(only.id, merchant)
    }

    /**
     * 无障碍事件里的商户候选。
     *
     * 复用 [CapturedFinancialEvent.counterparty] 而不新加字段：那一列本来就是
     * 「这笔钱给了谁」，转账页读出来是联系人、支付结果页读出来就是商户。
     */
    private fun CapturedFinancialEvent.merchantCandidate(): String? =
        counterparty?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * 关联时间窗。
     *
     * 支付结果页在付款完成后立刻出现，无障碍事件与通知的时间差通常只有几秒。
     * 给到 5 分钟是为了容纳「用户切出去又切回来」这种真实操作，
     * 再宽就会开始和「同一天另一笔同额消费」撞上。
     */
    const val DEFAULT_WINDOW_MILLIS: Long = 5L * 60_000L
}

/**
 * 页面证据与**已有账单**的关系判定。
 *
 * 抽成纯函数是因为它决定三件后果完全不同的事：补字段、什么都不做、还是生成一条待确认补记。
 * 放在服务里就没法在 JVM 上单测，而这三件事都是「做错了不会报错、只会静静地记错账」。
 *
 * 判据里最容易被写漏的一条是**方向**：一笔同额的收入账单与一笔页面上的支出**不是同一笔**。
 * 只看金额的话，退款页 / 收款页会去认领一笔方向相反的支出。
 */
object PaymentPageCorrelator {

    /** 窗口里与页面证据**金额与方向都相同**的账单。 */
    fun sameAsPage(
        candidates: List<TransactionEntity>,
        amount: BigDecimal,
        transactionType: TransactionType,
    ): List<TransactionEntity> = candidates.filter {
        it.transactionType == transactionType && it.amount.compareTo(amount) == 0
    }

    /**
     * 页面与正式账单能否被认为是同一笔。
     *
     * 五分钟窗口只适合“找候选”，不能直接当身份：两分钟内连续转两次相同金额非常常见。
     * 这里再收紧到一分钟，并要求候选唯一；否则宁可留下待确认，也不能吞掉第二笔交易。
     */
    fun uniqueLikelyBill(
        candidates: List<TransactionEntity>,
        amount: BigDecimal,
        transactionType: TransactionType,
        occurredAt: Long,
        identityWindowMillis: Long = IDENTITY_WINDOW_MILLIS,
    ): TransactionEntity? = sameAsPage(candidates, amount, transactionType)
        .filter { kotlin.math.abs(it.occurredAt - occurredAt) <= identityWindowMillis }
        .singleOrNull()

    /**
     * 通知后到时只收掉一条能唯一对应的页面补记。多条同额补记并存时全部保留，
     * 避免一条通知把另一笔真实转账一起删掉。
     */
    fun uniquePendingSupersededByNotification(
        pending: List<PendingTransactionEntity>,
        amount: BigDecimal,
        transactionType: TransactionType,
        occurredAt: Long,
        identityWindowMillis: Long = IDENTITY_WINDOW_MILLIS,
    ): PendingTransactionEntity? = pending.filter {
        it.amount?.compareTo(amount) == 0 &&
            it.transactionType == transactionType &&
            kotlin.math.abs(it.occurredAt - occurredAt) <= identityWindowMillis
    }.singleOrNull()

    /**
     * 上面那些里**还允许被补商户**的：商户位为空，而且没有被用户改过或清空过。
     *
     * 「用户清空过」与「还没人补过」都是 `merchant IS NULL`，只看得不到区分——
     * 见 `TransactionEntity.merchantEditedByUser`。
     */
    fun fillable(rows: List<TransactionEntity>): List<TransactionEntity> =
        rows.filter { it.merchant.isNullOrBlank() && !it.merchantEditedByUser }

    const val IDENTITY_WINDOW_MILLIS: Long = 60_000L
}
