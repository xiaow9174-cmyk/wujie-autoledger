package com.autoledger.notification

import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.model.TransactionType
import com.autoledger.util.MoneyParser
import java.math.BigDecimal

/**
 * 支付宝通知解析器（v5）。
 *
 * ## 判定顺序（从最强证据到最弱）
 *
 * 1. **已验证交易句式白名单**（[AlipayRules.transactions]）——金额只从句式内部取，
 *    命中就入账。这是唯一能把「真实付款 + 推广尾文」修对的路径：
 *    「你有一笔12.70元的支出，领最高2.7元满5元提现」里有三个金额，
 *    按整条文本猜金额必然歧义，而句式内部只有 12.70。
 * 2. **权益到账 / 领取**（[AlipayNoise] 的 `UNCLAIMED_BENEFIT`）→ Ignore。
 *    「已到账」「已领取」的宾语是券还是钱，决定了这条通知是不是一笔交易。
 *    **必须在方向判断之后、入账之前**，否则「有完成态 + 有方向」会直接放行。
 * 3. **非完成态拒绝**（签约 / 授权 / 未来扣款 / 失败）。
 * 4. **自由文本闸门**：完成态短语 + 唯一金额 + 单一方向 → 入账。
 * 5. **推广 / 历史汇总**（[AlipayNoise]）→ Ignore。
 * 6. **没有任何交易证据** → Ignore，**不再进待确认**。
 * 7. **有交易证据但字段不完整或冲突**（方向矛盾、金额歧义、截断的完成回执）→ 待确认。
 *
 * ## v5 的行为变化
 *
 * **「到账 / 领取」的对象也要看。** v4 只按字面判断完成态词，于是合成边界用例
 * `已到账5元优惠券，今晚失效` 被判成 INCOME 5.00 直接入账、`你已领取5元红包，今晚失效`
 * 进了待确认。修的不是「把某些词拉黑」，而是**动作＋对象＋金额的对应关系**：
 * 动词旁边挨着券 / 红包本体、且没有余额 / 账户这类资金证据时，那是**权益到账**，不是资金到账。
 * 真实现金收款（`支付宝到账 ¥50.00`、`红包到账，余额增加50.00元`）不受影响。
 *
 * ## v4 的两处行为变化
 *
 * **一、删掉「有唯一金额就进待确认」的宽泛兜底。**
 * 旧逻辑在「没有交易动词、但有唯一金额」时一律 NeedsReview，于是
 * `59元/年起，保意外、医疗、重疾，全方位守护`（报价）这种消息变成了待确认，
 * 让用户去补一笔根本不存在的账。**没有交易证据就是 Ignore。**
 * 只有 `hasCompletedTransaction` 为真（这条通知确实在宣告一笔已完成交易）
 * 才保留「方向读不出」这一种待确认。
 *
 * **二、Ignore 的原因码分层。**
 * 推广、历史汇总、未支持文本、非完成语境各自有独立 code，
 * 不能把所有未知文本都说成广告——`59元/年起` 就不是已确认的广告，只是**未支持的文本**。
 *
 * ## 支持的支付宝交易能力（回归基线）
 *
 * | 能力 | 证据 | 结果 |
 * |---|---|---|
 * | 免密/自动扣款支付 | 真机样本 | Success HIGH |
 * | 「你有一笔X元的支出」 | 截图样本 | Success HIGH |
 * | 现金到账（`支付宝到账 ¥50.00`） | 合成 | Success MEDIUM |
 * | 完成态短语 + 唯一金额 + 单一方向 | 无样本，闸门 | Success MEDIUM |
 * | 转账给某人（缺完成态） | 合成 | NeedsReview |
 * | 截断的完成回执（有完成证据、没金额） | 合成 | NeedsReview |
 * | 方向矛盾 / 金额歧义 | 合成 | NeedsReview |
 * | 权益到账 / 领取（`已到账5元优惠券`） | 合成边界 | Ignore |
 * | 报价、推广、历史汇总、无证据文本 | 截图样本 | Ignore |
 * | 签约 / 未来扣款 / 失败 | 合成 | Ignore |
 */
class AlipayParser : PaymentParser {

    override val id: String = ID
    override val version: Int = VERSION

    override val packages: Set<String> = setOf(PACKAGE)

    override val displayName: String = "支付宝"

    override fun isEnabled(settings: com.autoledger.settings.AppSettings): Boolean =
        settings.alipayListeningEnabled

    override fun parse(notification: NormalizedNotification): ParseResult {
        val text = notification.searchableText

        // ── 1. 已验证交易句式白名单（逐字段匹配，不跨字段拼句） ──
        val fields = AlipayRules.fieldsOf(notification.source)
        val hits = AlipayRules.transactions(fields)
        if (hits.size > 1) {
            // 两条句式给出两个**不同**金额：这不是「挑一个」的机会，交给用户。
            // 同金额的重复（多字段重复同一句）已在 [AlipayRules.transactions] 里去重。
            return ParseResult.NeedsReview(
                parserId = id,
                parserVersion = version,
                reason = "支付宝通知里出现 ${hits.size} 条不同交易句式，无法确定是哪一笔",
                code = AlipayTrace.AMBIGUOUS_TRANSACTION,
                amount = null,
                transactionType = null,
                merchant = null,
                occurredAt = notification.source.postTime,
                confidence = ParseConfidence.LOW,
            )
        }
        hits.firstOrNull()?.let { hit ->
            if (hit.blocked) {
                return ParseResult.Ignore(
                    parserId = id,
                    parserVersion = version,
                    reason = hit.blockedReason ?: AlipayRules.NON_COMPLETED_REASON,
                    code = AlipayTrace.NON_COMPLETED_CONTEXT,
                )
            }
            return ParseResult.Success(
                parserId = id,
                parserVersion = version,
                reason = "支付宝已验证交易句式命中（${hit.templateId}，样本验证）",
                amount = hit.amount,
                transactionType = hit.type,
                // 句式自身带商户就用它；不含商户时看通知里有没有与本笔明确关联的商户标签。
                // **没有证据就留空**——不为 43 元、50.95 元猜一个铁路商户。
                merchant = AlipayRules.merchantFor(hit, fields),
                occurredAt = notification.source.postTime,
                confidence = ParseConfidence.HIGH,
            )
        }

        // ── 2. 权益到账 / 领取：**在方向判断之前**就要拦下 ──
        //
        // 「已到账」「已领取」是完成态词，但它们后面跟的可能是**券**而不是钱。
        // 旧顺序把「有完成态 + 有方向」一路放行，于是 `已到账5元优惠券` 直接入账、
        // `你已领取5元红包` 进了待确认。动作＋对象＋金额三者里，对象是判断的关键，
        // 所以这一闸必须在「方向读出来了」之后、任何入账之前。
        //
        // 用 [AlipayNoise.classify] 的同一个判定，不另写一份：单条通知、聚合子通知与
        // 旧待确认重判走的必须是同一条规则。
        AlipayNoise.classify(text, hasBoundAmount = false)
            ?.takeIf { it == AlipayNoise.Kind.UNCLAIMED_BENEFIT }
            ?.let { benefit ->
                return ParseResult.Ignore(
                    parserId = id,
                    parserVersion = version,
                    reason = benefit.reason,
                    code = benefit.code,
                )
            }

        // ── 3. 自由文本路径 ──
        val direction = PaymentVerbs.detect(text)
        val scan = MoneyParser.scan(text)
        val candidate = (scan as? MoneyParser.Scan.Unique)?.candidate
        val transactionType = PaymentVerbs.transactionType(direction)
        // 金额被交易动词绑定（「消费 ¥16」）时，推广/汇总判定要让路——那是弱证据压不过的强证据。
        val boundAmount = candidate != null && PaymentVerbs.hasTransactionVerb(candidate.markers)

        // 金额前的语境是签约/授权/未来扣款/失败 → 不是已完成交易，拒绝（不得 CONFIRMED）。
        val negative = candidate != null && AlipayRules.negativeBefore(text, candidate.start)
        if (negative) {
            return ParseResult.Ignore(
                parserId = id,
                parserVersion = version,
                reason = "支付宝通知的金额处于签约/授权/未来扣款/扣款失败等非完成语境，不入账",
                code = AlipayTrace.NON_COMPLETED_CONTEXT,
            )
        }

        val amountBound = candidate != null &&
            boundAmount &&
            TransactionPatterns.completionBound(text, candidate.start)

        if (amountBound && transactionType != null) {
            return ParseResult.Success(
                parserId = id,
                parserVersion = version,
                reason = "支付宝通知同时读到完成态交易短语、唯一金额与单一方向（自由文本路径，置信度中）",
                amount = candidate.amount,
                transactionType = transactionType,
                merchant = TransactionPatterns.merchant(text),
                occurredAt = notification.source.postTime,
                confidence = ParseConfidence.MEDIUM,
            )
        }

        // ── 4. 推广 / 历史汇总（有完成态证据时不判） ──
        if (!AlipayNoise.hasCompletedTransaction(text)) {
            AlipayNoise.classify(text, hasBoundAmount = boundAmount)?.let { noise ->
                return ParseResult.Ignore(
                    parserId = id,
                    parserVersion = version,
                    reason = noise.reason,
                    code = noise.code,
                )
            }
        }

        // ── 5. 没有任何交易证据 → Ignore，不进待确认 ──
        //
        // 旧的「无交易动词但有唯一金额 → 待确认」兜底已删除：
        // `59元/年起，保意外、医疗、重疾，全方位守护` 这类报价会因此变成待确认，
        // 让用户去补一笔不存在的账。**读到一个数字不等于有一笔交易。**
        //
        // 唯一的例外是下面这半条：**有完成态证据**（这条通知确实在宣告一笔已完成交易）
        // 却读不出方向——那是字段缺失的真交易，属于待确认（policy B）。
        if (direction == PaymentVerbs.Signal.NONE) {
            if (candidate != null && AlipayNoise.hasCompletedTransaction(text)) {
                return ParseResult.NeedsReview(
                    parserId = id,
                    parserVersion = version,
                    reason = "支付宝通知有完成态交易证据，但读不出收支方向；交由用户确认",
                    code = AlipayTrace.NO_DIRECTION,
                    amount = candidate.amount,
                    transactionType = null,
                    merchant = TransactionPatterns.merchant(text),
                    occurredAt = notification.source.postTime,
                    confidence = ParseConfidence.LOW,
                )
            }
            return ParseResult.Ignore(
                parserId = id,
                parserVersion = version,
                reason = "文本里没有已验证的交易句式，也没有完成态交易证据，未支持为一笔交易",
                code = AlipayTrace.UNSUPPORTED_TEXT,
            )
        }

        // 有方向、但完全没有金额，也没有任何「这笔交易已经完成」的说法 → 同样是未支持的文本。
        if (scan is MoneyParser.Scan.None && !AlipayNoise.hasCompletedTransaction(text)) {
            return ParseResult.Ignore(
                parserId = id,
                parserVersion = version,
                reason = "文本里没有金额，也没有完成态交易证据，未支持为一笔交易",
                code = AlipayTrace.UNSUPPORTED_TEXT,
            )
        }

        // ── 6. 有交易证据，但字段不完整 / 有冲突 → 待确认 ──
        val explained = explain(scan, direction, candidate)
        return ParseResult.NeedsReview(
            parserId = id,
            parserVersion = version,
            reason = explained.reason,
            code = explained.code,
            // 金额读得出就带上，让用户确认时少填一次；读不出就是 null，**不猜**。
            amount = candidate?.takeIf { PaymentVerbs.hasTransactionVerb(it.markers) }?.amount,
            transactionType = transactionType,
            merchant = TransactionPatterns.merchant(text),
            occurredAt = notification.source.postTime,
            confidence = ParseConfidence.LOW,
        )
    }

    private data class Explained(val reason: String, val code: String)

    private fun explain(
        scan: MoneyParser.Scan,
        direction: PaymentVerbs.Signal,
        candidate: MoneyParser.Candidate?,
    ): Explained = when {
        // 方向矛盾放在最前：它是「这条通知在说什么」的问题，比金额歧义更根本。
        direction == PaymentVerbs.Signal.CONFLICT ->
            Explained("支付宝通知同时出现收支信号，方向无法判断", AlipayTrace.DIRECTION_CONFLICT)
        scan is MoneyParser.Scan.Ambiguous ->
            Explained("支付宝通知里有多个金额，无法判断哪一个是本笔交易金额", AlipayTrace.AMBIGUOUS_AMOUNT)
        candidate == null ->
            Explained("支付宝通知里没有读到金额", AlipayTrace.NO_AMOUNT)
        !PaymentVerbs.hasTransactionVerb(candidate.markers) ->
            Explained("读到的金额没有挨着交易动词，不能确定是本笔交易的金额", AlipayTrace.AMOUNT_NOT_BOUND)
        else ->
            Explained("金额前面没有完成态交易短语，无法确认这是一笔已完成交易", AlipayTrace.NO_COMPLETION)
    }

    companion object {
        const val ID = "alipay"
        const val VERSION = 5
        const val PACKAGE = "com.eg.android.AlipayGphone"
    }
}
