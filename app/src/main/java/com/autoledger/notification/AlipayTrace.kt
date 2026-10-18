package com.autoledger.notification

import com.autoledger.data.model.NotificationData
import com.autoledger.util.Fingerprint
import com.autoledger.util.MoneyParser

/**
 * 支付宝捕获链路的分阶段追踪。**只在调试模式开启时记录，只写本机调试库，不上传。**
 *
 * 为什么要有它：真机出现过「支付宝完成支付，App 完全无痕」——通知可能死在捕获、过滤、
 * 聚合展开、解析、落库的任何一层，而现有诊断只覆盖其中几步，漏了就只能瞎猜。
 * 每个决策点留下**不含通知内容**的痕迹（阶段 / 原因码 / 字段存在清单 / 文本长度 /
 * 金额候选数 / key 哈希前缀），真机 trace 一出就能定位到具体 stage，下一轮只修那一层。
 *
 * 隐私边界（刻意不做）：不记录正文、商户、卡号、账号，也不记录金额值（只记候选数量）；
 * key 只留哈希前缀，用于把同一条通知的多条 trace 串起来。
 */
object AlipayTrace {

    // ── 阶段 ──
    const val RECEIVED = "ALIPAY_NOTIFICATION_RECEIVED"
    const val SOURCE_ACCEPTED = "ALIPAY_SOURCE_ACCEPTED"
    const val PRE_FILTER_REJECTED = "ALIPAY_PRE_FILTER_REJECTED"
    const val GROUP_SUMMARY = "ALIPAY_GROUP_SUMMARY"
    const val CHILD_RESOLVED = "ALIPAY_CHILD_RESOLVED"
    const val PARSER_DISPATCHED = "ALIPAY_PARSER_DISPATCHED"
    const val PARSE_CONFIRMED = "ALIPAY_PARSE_CONFIRMED"
    const val PARSE_NEEDS_REVIEW = "ALIPAY_PARSE_NEEDS_REVIEW"
    const val PARSE_REJECTED = "ALIPAY_PARSE_REJECTED"
    const val PARSE_IGNORED = "ALIPAY_PARSE_IGNORED"
    const val DEDUP_DROPPED = "ALIPAY_DEDUP_DROPPED"
    const val PERSISTED = "ALIPAY_PERSISTED"

    // ── 原因码（失败必带其一）──
    const val OK = "OK"
    const val NO_USABLE_TEXT = "NO_USABLE_TEXT"
    const val NO_PAYMENT_SIGNAL = "NO_PAYMENT_SIGNAL"
    const val NEGATIVE_STATE = "NEGATIVE_STATE"
    const val NO_AMOUNT = "NO_AMOUNT"
    const val AMBIGUOUS_AMOUNT = "AMBIGUOUS_AMOUNT"
    const val GROUP_SUMMARY_EMPTY = "GROUP_SUMMARY_EMPTY"
    const val PARSER_NOT_SELECTED = "PARSER_NOT_SELECTED"
    const val UNSUPPORTED_TEMPLATE = "UNSUPPORTED_TEMPLATE"
    const val DEDUP_MATCH = "DEDUP_MATCH"
    const val AUTO_LEDGER_OFF = "AUTO_LEDGER_OFF"
    const val SOURCE_TOGGLE_OFF = "SOURCE_TOGGLE_OFF"
    const val TEMPLATE_MATCH = "TEMPLATE_MATCH"
    const val GATES_PASS = "GATES_PASS"

    /**
     * v3 新增：具体**被哪一类规则过滤掉的**。
     *
     * 少了它们，「通知没记账」只能回答「被忽略了」，回答不了「被当成广告还是被当成汇总」——
     * 而这两种判断要修的地方完全不同。
     */
    const val PROMOTION_FILTERED = "PROMOTION_FILTERED"
    const val SUMMARY_FILTERED = "SUMMARY_FILTERED"
    const val NO_COMPLETION_EVIDENCE = "NO_COMPLETION_EVIDENCE"

    /**
     * v4 新增：**未支持的文本**（不是已确认的广告）。
     *
     * `59元/年起，保意外、医疗、重疾，全方位守护` 这类报价既没读出交易证据、
     * 也没有被推广词表命中——如实记成「未支持」，而不是硬说它是广告：
     * 把所有未知文本都声称为广告，等于让这份日志在真正出问题时撒谎。
     */
    const val UNSUPPORTED_TEXT = "UNSUPPORTED_TEXT"

    /**
     * 待领取 / 待使用 / 即将失效的红包、券、积分权益。
     *
     * 与 [PROMOTION_FILTERED] 分开：那类是「劝你花钱」的广告，这类是「你有个权益没用」的提醒。
     * 两者都不该入账，但**排查时要知道是哪一种**——权益提醒里出现金额是常态
     * （`你有淘宝闪购5元红包今晚失效`），把它归成广告会掩盖「金额从哪来」这个问题。
     */
    const val BENEFIT_FILTERED = "BENEFIT_FILTERED"

    /** 命中交易句式，但处于条件句 / 示例 / 未来扣款 / 失败语境。 */
    const val NON_COMPLETED_CONTEXT = "NON_COMPLETED_CONTEXT"

    /** 同一条通知里出现两条金额不同的交易句式。 */
    const val AMBIGUOUS_TRANSACTION = "AMBIGUOUS_TRANSACTION"

    /** 有完成态交易证据，但读不出收支方向。 */
    const val NO_DIRECTION = "NO_DIRECTION"

    // 以下四个是 NeedsReview 的字段级原因（自由文本路径）。
    const val DIRECTION_CONFLICT = "DIRECTION_CONFLICT"
    const val AMOUNT_NOT_BOUND = "AMOUNT_NOT_BOUND"
    const val NO_COMPLETION = "NO_COMPLETION"

    // 聚合展开阶段的三种结局：没找到同组、系统读取失败、找到了但被筛掉。
    const val GROUP_SUMMARY_READ_FAILED = "GROUP_SUMMARY_READ_FAILED"
    const val GROUP_SUMMARY_CHILDREN_FILTERED = "GROUP_SUMMARY_CHILDREN_FILTERED"

    // ── 页面链路的实时付款流程（2026-10-09 真机漏记） ──────────────
    //
    // 这七个码是**给下一份真机日志用的**：一眼看出「为什么采用了观察时间」、
    // 「为什么没有采用」、「有没有生成待确认」、「是不是因为重复而没有新增」。
    // 复用的既有码：重复时看 DEDUP_MATCH，已有账单时看 BILL_ALREADY_EXISTS。

    /** 看到付款前页面（订单页 / 确认页），只建立短时流程，不记账。 */
    const val ALIPAY_PRE_PAYMENT_OBSERVED = "ALIPAY_PRE_PAYMENT_OBSERVED"

    /** 完成页与刚刚的流程唯一对应。 */
    const val ALIPAY_LIVE_FLOW_MATCHED = "ALIPAY_LIVE_FLOW_MATCHED"

    /** 完成页缺交易时间，但流程唯一对应 → 已生成待确认补记。 */
    const val ALIPAY_LIVE_COMPLETION_PENDING_SAVED = "ALIPAY_LIVE_COMPLETION_PENDING_SAVED"

    /** 完成页缺交易时间，且没有任何还活着的流程可对应（过期 / 历史页面）。 */
    const val ALIPAY_LIVE_FLOW_EXPIRED = "ALIPAY_LIVE_FLOW_EXPIRED"

    /** 完成页同时匹配到多条流程——不猜、也不记账。 */
    const val ALIPAY_LIVE_FLOW_AMBIGUOUS = "ALIPAY_LIVE_FLOW_AMBIGUOUS"

    /** 历史页面缺交易时间：**没有**用当前时间补记。 */
    const val ALIPAY_HISTORICAL_PAGE_TIME_MISSING = "ALIPAY_HISTORICAL_PAGE_TIME_MISSING"

    /** 完成页有完成态、却读不出唯一金额——补记录不了，但**不是**普通页面。 */
    const val ALIPAY_LIVE_COMPLETION_AMOUNT_MISSING = "ALIPAY_LIVE_COMPLETION_AMOUNT_MISSING"

    /** 通知里各文本字段的存在清单——只有字段名，没有内容。 */
    fun presentFields(data: NotificationData): String =
        listOfNotNull(
            "title".takeIf { !data.title.isNullOrBlank() },
            "text".takeIf { !data.text.isNullOrBlank() },
            "bigText".takeIf { !data.bigText.isNullOrBlank() },
            "textLines".takeIf { data.textLines.isNotEmpty() },
            "subText".takeIf { !data.subText.isNullOrBlank() },
            "summaryText".takeIf { !data.summaryText.isNullOrBlank() },
            "infoText".takeIf { !data.infoText.isNullOrBlank() },
            "ticker".takeIf { !data.ticker.isNullOrBlank() },
            "messages".takeIf { data.messages.isNotEmpty() },
        ).joinToString(",").ifEmpty { "none" }

    /** 通知的隐私安全描述；key 只以哈希前缀出现。 */
    fun describe(data: NotificationData): String = buildString {
        append("keyHash=").append(Fingerprint.of(data.notificationKey).take(8))
        append(";notificationId=").append(data.notificationId)
        append(";isGroupSummary=").append(data.isGroupSummary)
        append(";groupKey=").append(if (data.groupKey.isNullOrBlank()) "无" else "有")
        append(";fields=").append(presentFields(data))
        append(";textLength=").append(data.searchableText.length)
        append(";amountCandidates=").append(MoneyParser.candidates(data.searchableText).size)
    }

    /**
     * 解析结果 → (阶段, 原因码)。
     *
     * **优先读 [ParseResult.code]**：那是解析器给的机器可读原因。
     * 没有 code 时才退回按 reason 关键字归类——微信/银行解析器与旧构造走这条降级路径，
     * 对它们来说 reason 仍然是唯一来源。
     * [text] 只用于归类，不进 trace。
     */
    fun parseOutcome(result: ParseResult, text: String): Pair<String, String> = when (result) {
        is ParseResult.Success ->
            PARSE_CONFIRMED to if (
                result.reason.contains("模板") || result.reason.contains("句式")
            ) TEMPLATE_MATCH else GATES_PASS
        is ParseResult.NeedsReview -> PARSE_NEEDS_REVIEW to (result.code.ifEmpty {
            when {
                result.reason.contains("多个金额") -> AMBIGUOUS_AMOUNT
                result.amount == null -> NO_AMOUNT
                AlipayRules.looksLikeAutoPayFamily(text) -> UNSUPPORTED_TEMPLATE
                else -> NO_PAYMENT_SIGNAL
            }
        })
        is ParseResult.Unknown -> PARSE_REJECTED to PARSER_NOT_SELECTED
        is ParseResult.Ignore -> {
            val code = result.code.ifEmpty { reasonFallback(result.reason, text) }
            // 非完成语境是「拒绝」而不是「忽略」：它说明这条通知确实谈到了钱，只是还没完成。
            // NEGATIVE_STATE 是历史 code，与 NON_COMPLETED_CONTEXT 同义。
            if (code == NON_COMPLETED_CONTEXT || code == NEGATIVE_STATE) {
                PARSE_REJECTED to code
            } else {
                PARSE_IGNORED to code
            }
        }
    }

    /** code 为空时的归类降级：只对不给 code 的解析器（微信 / 银行）生效。 */
    private fun reasonFallback(reason: String, text: String): String = when {
        // 理由串是历史契约，顺序从具体到笼统。
        reason.contains("非完成语境") -> NEGATIVE_STATE
        reason.contains("推广") -> PROMOTION_FILTERED
        reason.contains("汇总") || reason.contains("提醒") -> SUMMARY_FILTERED
        reason.contains("完成态证据") -> NO_COMPLETION_EVIDENCE
        text.isBlank() -> NO_USABLE_TEXT
        else -> NO_PAYMENT_SIGNAL
    }
}
