package com.autoledger.notification

import com.autoledger.data.model.TransactionType

/**
 * 交易方向的文本信号。
 *
 * 支付宝与银行通知没有「已支付¥9.00」这种固定句式，方向只能从动词里读。
 * 抽出来共用是因为两边的词汇表本来就高度重合，而**方向判错的代价是一样的**：
 * 把收入记成支出，一笔变两笔错账。
 */
object PaymentVerbs {

    enum class Signal {
        /** 一个方向词都没有——这条通知大概率不是交易。 */
        NONE,

        /** 只出现支出方向的词。 */
        EXPENSE,

        /** 只出现收入方向的词。 */
        INCOME,

        /** 只出现「转账」这类不带方向的词。 */
        TRANSFER_ONLY,

        /** 收支词同时出现，方向自相矛盾——必须交给人判断。 */
        CONFLICT,
    }

    /** 支出方向。 */
    private val EXPENSE = listOf(
        "消费", "支出", "扣款", "付款", "支付", "转出", "取现", "提现",
        "缴费", "代扣", "网购", "偿还",
    )

    /** 收入方向。 */
    private val INCOME = listOf(
        "入账", "收入", "收款", "到账", "退款", "返现", "工资",
        "转入", "退回", "红包",
    )

    /** 只说明「发生了资金转移」，不说明方向。 */
    private val TRANSFER_ONLY = listOf("转账", "转帐", "汇款")

    /**
     * 不是方向信号、却包含方向词的片段。
     *
     * `支付宝` 三个字里就有「支付」——不剥掉的话**每一条支付宝通知都会被判成支出**，
     * 连营销推送都躲不掉；`收款方：某某` 是字段标签，不是「收到钱」的意思，
     * 留着它会让一条普通付款被判成收支冲突。
     */
    private val NOT_A_SIGNAL = Regex("""支付宝|收款方|付款方|收款人|付款人|收款账号|付款账号|收款账户|付款账户""")

    fun detect(text: String): Signal {
        val sanitized = text.replace(NOT_A_SIGNAL, " ")
        val expense = EXPENSE.any { sanitized.contains(it) }
        val income = INCOME.any { sanitized.contains(it) }
        val transfer = TRANSFER_ONLY.any { sanitized.contains(it) }
        return when {
            expense && income -> Signal.CONFLICT
            expense -> Signal.EXPENSE
            income -> Signal.INCOME
            transfer -> Signal.TRANSFER_ONLY
            else -> Signal.NONE
        }
    }

    fun transactionType(signal: Signal): TransactionType? = when (signal) {
        Signal.EXPENSE -> TransactionType.EXPENSE
        Signal.INCOME -> TransactionType.INCOME
        Signal.TRANSFER_ONLY -> TransactionType.TRANSFER
        Signal.CONFLICT, Signal.NONE -> null
    }

    /**
     * 金额候选的上下文里有没有交易动词——只有这样才能确认「这个数是这笔交易的钱」。
     *
     * `¥` / `元` 这类纯货币标记不算：它们只说明这是个钱数，不说明这是不是一笔消费。
     */
    fun hasTransactionVerb(markers: List<String>): Boolean = markers.any { marker ->
        when (marker) {
            "¥", "元" -> false
            else -> EXPENSE.any { marker.contains(it) } ||
                INCOME.any { marker.contains(it) } ||
                TRANSFER_ONLY.any { marker.contains(it) } ||
                marker.contains("金额") ||
                marker.contains("实付") ||
                marker.contains("交易")
        }
    }
}
