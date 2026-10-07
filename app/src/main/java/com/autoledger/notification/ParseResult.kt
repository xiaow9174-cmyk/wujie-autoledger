package com.autoledger.notification

import com.autoledger.data.model.TransactionType
import java.math.BigDecimal

/** 解析置信度。只有三档——档位太多会让「该不该让用户确认」这件事失去可操作性。 */
enum class ParseConfidence {
    /** 格式完全匹配已验证的样本，可以直接入账。 */
    HIGH,

    /** 能读出金额，但有字段缺失或存在歧义，入账前应让用户看一眼。 */
    MEDIUM,

    /** 只看出「像一笔交易」，关键信息不足。 */
    LOW,
}

/**
 * 解析结果。**取代原来「返回 null 表示失败」的做法。**
 *
 * 返回 null 的问题是所有失败长得一样：格式不认识、不是支付、营销噪声、字段缺失全都变成同一个
 * null，于是既没法给用户解释，也没法积累未知样本。分成四种之后，每一类的后续动作都不同：
 *
 * - [Success] → 进入正式账单流程
 * - [NeedsReview] → 落待确认表，由用户判断，**不进入统计**
 * - [Ignore] → 明确不是该记的事件，只留计数
 * - [Unknown] → 值得研究但当前判不了，保存样本供解析器升级
 *
 * 四个分支都带 [reason]：界面要能用中文说明「为什么没记账」，而不是只显示「失败」。
 *
 * **不携带通知原文**：调用方本来就持有 `NormalizedNotification`，把正文塞进每个分支只会
 * 让同一份文本在内存里出现多份。原文的引用由调用方与持久层负责。
 */
sealed interface ParseResult {

    /** 产出该结果的解析器标识，例如 `wechat`。用于统计「哪条规则命中了」。 */
    val parserId: String

    /** 解析器版本。规则改了要能被追溯，否则没法判断旧账单是哪版规则解析出来的。 */
    val parserVersion: Int

    /** 人类可读的判定理由，界面与诊断日志都用它。 */
    val reason: String

    data class Success(
        override val parserId: String,
        override val parserVersion: Int,
        override val reason: String,
        val amount: BigDecimal,
        val transactionType: TransactionType,
        /** 商户名。微信通知里没有这个信息，所以当前恒为 null。 */
        val merchant: String?,
        val occurredAt: Long,
        val confidence: ParseConfidence,
    ) : ParseResult

    data class NeedsReview(
        override val parserId: String,
        override val parserVersion: Int,
        override val reason: String,
        /**
         * 机器可读的判定原因码。**不依赖对中文 reason 的子串匹配。**
         *
         * 留空表示该解析器没有给原因码，此时 [com.autoledger.notification.AlipayTrace]
         * 才退回按 reason 关键字归类——那是给历史构造留的降级路径，不是新代码该走的路。
         */
        val code: String = "",
        /** 金额没读出来时为 null——**不猜**。宁可让用户填，也不写一个可能错的数。 */
        val amount: BigDecimal?,
        /** 方向不明时为 null。**不默认成支出**。 */
        val transactionType: TransactionType?,
        val merchant: String?,
        val occurredAt: Long,
        val confidence: ParseConfidence,
    ) : ParseResult

    data class Ignore(
        override val parserId: String,
        override val parserVersion: Int,
        override val reason: String,
        /** 机器可读的原因码，理由同 [NeedsReview.code]。 */
        val code: String = "",
    ) : ParseResult

    data class Unknown(
        override val parserId: String,
        override val parserVersion: Int,
        override val reason: String,
    ) : ParseResult
}
