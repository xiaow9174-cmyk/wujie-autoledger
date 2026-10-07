package com.autoledger.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal

/**
 * 待确认交易。
 *
 * ## 为什么必须落库
 *
 * 参考项目 SmartLedger 把待确认项放在进程内的 `ConcurrentHashMap`（上限 20 条），
 * 进程一被杀就全没了——它自己的确认页里还留着「确认信息已失效」的分支，说明作者知道会丢。
 * 用户还没来得及看，待确认的账就消失了，那等于漏账。
 * **待确认是数据，不是临时状态，必须和账单一样持久化。**
 *
 * ## 为什么不复用 `transactions` 表
 *
 * 「这是不是一笔交易」和「交易确定但分类没确认」是两件事。
 * 后者在 `transactions` 表里由 `userConfirmed` / `categoryOrigin` 表达；
 * 前者是这笔账**根本还不该进统计**。混成一个 boolean 会让「待确认金额」这类统计无从计算。
 *
 * ## 确认或忽略后这一行就删掉
 *
 * 表里只保留未处理项。确认 → 写入 `transactions` 并删除；忽略 → 直接删除。
 * 需要「忽略过什么」的审计信息时，看调试日志（`debug_notification`），
 * 不用把已决项长期堆在这张表里。
 */
@Entity(
    tableName = "pending_transactions",
    indices = [
        Index(value = ["fingerprint"], unique = true),
        Index(value = ["occurredAt"]),
    ],
)
data class PendingTransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,

    /**
     * 与账单同一套指纹算法。唯一索引让同一条通知的重复投递只留一行待确认，
     * 否则用户会看到两条一模一样的待确认。
     */
    val fingerprint: String,

    /** 金额。**解析器读不出时为 null**——不猜一个数让用户去改。 */
    val amount: BigDecimal?,

    /** 方向。判不出时为 null。**不默认成支出**。 */
    val transactionType: TransactionType?,

    val merchant: String?,

    val occurredAt: Long,

    /**
     * 为什么需要确认。给用户看的中文说明，例如「金额被截断」「收支方向不明」。
     * 不写原因的话，用户面对一笔待确认只能猜系统想问什么。
     */
    val reason: String,

    /** 产出这条待确认的解析器，便于判断是哪条规则需要改进。 */
    val parserId: String,
    val parserVersion: Int,

    val sourcePackage: String,
    val sourceNotificationKey: String,
    val sourceNotificationId: Int,

    /** 通知原文。用户确认时要能看到原始信息，否则没法判断这笔到底是什么。 */
    val rawNotificationText: String,

    val createdAt: Long,
)
