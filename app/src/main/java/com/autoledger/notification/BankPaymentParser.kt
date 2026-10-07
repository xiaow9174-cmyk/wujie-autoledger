package com.autoledger.notification

import com.autoledger.data.model.NormalizedNotification
import com.autoledger.util.MoneyParser

/**
 * 银行卡 / 银行 App 通知解析器。**不绑定任何一家银行。**
 *
 * ## 通用机制，不是逐家适配
 *
 * 各家银行的短信 / App 推送在句式上高度一致：`消费`、`支出`、`扣款`、`入账`、`收入`、
 * `转入`、`转出` + `人民币 X 元`。所以这里只写一份**按词形判断**的规则，
 * 银行差异全部压进两处可编辑的常量：
 *
 * - [PREAMBLE]：哪些包名算银行卡来源；
 * - [EXTRA_COMPLETION]：银行特有的完成态短语（`消费`、`扣款`…）。
 *
 * 换一家银行 / 接一家新银行，改常量即可，不用新写解析器。
 *
 * ## 三道闸（和支付宝同一套）
 *
 * 1. **必须像账户交易**：出现 `尾号` / `账户` / `卡号` / `人民币` 之一，
 *    否则当 [ParseResult.Ignore]——银行 App 的理财推广、活动推送不该进待确认。
 * 2. **金额必须唯一**，且紧前面是完成态短语；卡号、单号、时间过不了这道闸。
 * 3. **方向必须唯一**，否则待确认，**绝不默认成支出**。
 *
 * 例：`您尾号1234账户消费人民币35.60元` → EXPENSE + 35.60。
 * 例：`您尾号1234账户入账人民币100.00元` → INCOME + 100.00。
 */
class BankPaymentParser(
    override val packages: Set<String> = PREAMBLE,
) : PaymentParser {

    override val id: String = ID
    override val version: Int = VERSION

    /**
     * 九家银行共用一个解析器，所以这里只说「银行」不说具体行名——
     * 界面上的来源名要能被验证，而包名白名单并没有核对过每一家的真机通知。
     */
    override val displayName: String = "银行"

    override fun isEnabled(settings: com.autoledger.settings.AppSettings): Boolean =
        settings.bankListeningEnabled

    override fun parse(notification: NormalizedNotification): ParseResult {
        val text = notification.searchableText

        if (!looksLikeAccountActivity(text)) {
            return ParseResult.Ignore(
                parserId = id,
                parserVersion = version,
                reason = "银行卡来源，但通知里没有账户标识与人民币金额，不是账户交易",
            )
        }

        val direction = PaymentVerbs.detect(text)
        if (direction == PaymentVerbs.Signal.NONE) {
            return ParseResult.Ignore(
                parserId = id,
                parserVersion = version,
                reason = "账户通知里没有交易动词，不是一笔资金变动",
            )
        }

        val scan = MoneyParser.scan(text)
        val candidate = (scan as? MoneyParser.Scan.Unique)?.candidate
        val amountBound = candidate != null &&
            PaymentVerbs.hasTransactionVerb(candidate.markers) &&
            bankCompletionBound(text, candidate)
        val amount = candidate?.takeIf { amountBound }?.amount
        val transactionType = PaymentVerbs.transactionType(direction)

        if (amount != null && transactionType != null) {
            return ParseResult.Success(
                parserId = id,
                parserVersion = version,
                reason = "账户通知同时读到完成态短语、唯一金额与单一方向",
                amount = amount,
                transactionType = transactionType,
                merchant = TransactionPatterns.merchant(text),
                occurredAt = notification.source.postTime,
                // 句式稳定但没有真机样本入库为已验证，落中档：能入账，仍标为待核对来源。
                confidence = ParseConfidence.MEDIUM,
            )
        }

        return ParseResult.NeedsReview(
            parserId = id,
            parserVersion = version,
            reason = explain(scan, direction, candidate),
            amount = candidate?.takeIf { PaymentVerbs.hasTransactionVerb(it.markers) }?.amount,
            transactionType = transactionType,
            merchant = TransactionPatterns.merchant(text),
            occurredAt = notification.source.postTime,
            confidence = ParseConfidence.LOW,
        )
    }

    /** 账户标识或人民币字样，至少要有一个，否则这是条新闻 / 活动推送。 */
    private fun looksLikeAccountActivity(text: String): Boolean =
        ACCOUNT_MARK.containsMatchIn(text) || text.contains("人民币")

    /**
     * 银行完成态判定：共用短语直接放行；银行特有的动词（`消费`、`扣款`…）只在金额是
     * **`X 元` 写法**时放行。
     *
     * 这个不对称是刻意的：银行交易几乎都写「人民币 X 元」，而营销文案「消费立减 ¥10」
     * 用的是 `¥`。用写法区分，就能让银行特有的宽词不至于把活动推送一起放进来。
     */
    private fun bankCompletionBound(text: String, candidate: MoneyParser.Candidate): Boolean {
        if (TransactionPatterns.completionBound(text, candidate.start)) return true
        if ("元" !in candidate.markers) return false
        val context = TransactionPatterns.contextBefore(text, candidate.start)
        return EXTRA_COMPLETION.any { context.contains(it) }
    }

    private fun explain(
        scan: MoneyParser.Scan,
        direction: PaymentVerbs.Signal,
        candidate: MoneyParser.Candidate?,
    ): String = when {
        // 方向矛盾放在最前：它是「这条通知在说什么」的问题，比金额歧义更根本。
        direction == PaymentVerbs.Signal.CONFLICT ->
            "账户通知同时出现收支信号，方向无法判断"
        scan is MoneyParser.Scan.Ambiguous ->
            "账户通知里有多个金额，无法判断哪一个是本笔交易金额"
        candidate == null ->
            "账户通知里没有读到金额"
        !PaymentVerbs.hasTransactionVerb(candidate.markers) ->
            "读到的金额没有挨着交易动词，不能确定是本笔交易的金额"
        else ->
            "金额前面没有完成态交易短语，无法确认这是一笔已完成交易"
    }

    companion object {
        const val ID = "bank"
        const val VERSION = 1

        /**
         * 银行卡来源包名。
         *
         * **这是「允许读取哪些 App 通知」的白名单，写错的代价只是匹配不上**（那条通知根本
         * 进不了解析），不是读错数据；解析本身完全按文本判断，与银行无关。
         * 包名未经真机确认过——接入前请对照实际安装的银行 App 核对，新增银行只改这里。
         */
        val PREAMBLE: Set<String> = setOf(
            "com.icbc",                 // 工商银行
            "com.chinamworld.main",     // 建设银行
            "com.android.bankabc",      // 农业银行
            "com.boc.mobilebanking",    // 中国银行
            "com.bankcomm.Bankcomm",    // 交通银行
            "com.citiccard.mobile",     // 中信银行
            "com.psbc.mobilebanking",   // 邮储银行
            "com.pingan.pacescc",       // 平安银行
            "com.cmb.mobileBank",       // 招商银行
        )

        private val ACCOUNT_MARK = Regex("""尾号|账户|账号|卡号|储蓄卡|信用卡|账单|借记卡""")

        private val EXTRA_COMPLETION = listOf("消费", "支出", "扣款", "取现", "转出", "汇出", "还款")
    }
}
