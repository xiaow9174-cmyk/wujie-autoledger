package com.autoledger.capture

import com.autoledger.data.model.TransactionType
import com.autoledger.notification.PaymentSignal
import com.autoledger.util.MoneyParser
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 支付宝**页面**的提取器（只读）。
 *
 * ## 为什么需要它
 *
 * 支付宝通知里常常没有商户名，聚合摘要还会把单笔金额吞掉；而用户打开付款成功页 / 账单详情页时，
 * 收款方与真实交易金额就在眼前。页面是那一刻唯一在场的证据，补全链路需要它。
 *
 * ## 支持的两类页面
 *
 * 1. **付款成功结果页**：`付款成功 / 支付成功` + 一个明确金额（通常带 `¥`）；
 * 2. **单笔账单 / 交易详情页**：`账单详情 / 交易详情` + `-36.80` 这种**没有货币符号的带符号金额**。
 *
 * ## 三道闸（与微信那套同源，但规则各自独立）
 *
 * 1. **页面要认得出来**：有完成态短语，或是账单/交易详情页。失败 / 待付款页也认——它们由调用方
 *    记一条「不是完成状态」，而不是静默消失。
 * 2. **金额要唯一**。带货币符号的按 [MoneyParser] 的上下文打分；**没有符号的裸小数只在
 *    交易详情 / 完成态上下文里认**，且排除单号、余额、日期、时间戳——否则页面上的任何一个数字
 *    都可能被当成钱。
 * 3. **方向不能靠猜**。方向只来自三处：显式收支字段、完成态短语、金额符号。三者不一致就放弃。
 *    **绝不因为商品描述里出现「收入」二字就翻方向**——那是一句话里的一个词，不是一个字段。
 *
 * ## 商户与「不是商户」的东西
 *
 * 商户只认**显式标签**（收款方 / 商户 / 付款给 / 商家…），没有标签就只认**标签与值的相邻 /
 * 父子结构**，都不是就留空。**「支付宝」「余额宝」「花呗」是支付机构 / 支付方式，永远不是商户**：
 * 它们出现在页面上说明「通过什么付」，不说明「付给了谁」，当成商户会把历史分类学习带偏。
 *
 * ## 诚实边界
 *
 * **真机未验证。** 当前环境拿不到真实支付宝页面的节点样本，这里**刻意不编造 viewId**，
 * 规则靠合成树单测保证语义（什么情况下必须放弃），而不是「某个控件长什么样」。
 * 真机第一份样本要靠 Debug 构建的节点转储（`EnhancedCaptureService.dumpNodes`）来拿。
 */
class AlipayPaymentPageExtractor {

    /**
     * 一次读页的结果。分两态是刻意的：认不出时**必须带上卡在哪一步**，
     * 否则真机上「支付宝页明明开着却没补上」只能靠猜。
     */
    sealed interface Result {
        /** 认得出这一页，且证据足够可用。 */
        data class Recognized(override val page: PaymentPageEvidence) : Result

        /**
         * 认不出，或证据不足以确定一笔交易。[reason] 只说明**卡在哪一步**，不含页面原文，
         * 可以安全落库。
         */
        data class Unrecognized(val reason: Reason) : Result

        /** 认得出来时给证据，否则为 null——给调用方一条不透传 Result 的取值捷径。 */
        val page: PaymentPageEvidence? get() = (this as? Recognized)?.page
    }

    /** 认不出时卡住的环节。供调用方决定写哪一条诊断。 */
    enum class Reason {
        /** 没有完成态短语，也不是账单/交易详情页——这一页与支付无关。 */
        NOT_A_PAYMENT_PAGE,

        /**
         * 这是**付款前**的页面：订单页（有金额、有「去支付」）或付款确认页（有「极速付款」）。
         *
         * 与 [NOT_A_PAYMENT_PAGE] 分开是刻意的：付款前页面**必须**不记账，但它是
         * 「一笔付款正在进行」的证据（见 `AlipayPaymentFlowTracker`）。
         * 混进「与支付无关」里，那笔付款完成页没有交易时间时就无从判断「是不是刚刚这一笔」。
         */
        PRE_PAYMENT_PAGE,

        /**
         * 有完成态短语、但一个可信金额都没有——**付款完成页**上读不到金额。
         *
         * 与 [NOT_A_PAYMENT_PAGE] 分开是为了让真机上「完成页没生成补记」这件事
         * 能一眼区分成「它压根不是完成页」还是「它是完成页但我们没读到金额」。
         */
        PRE_PAYMENT_OR_AMOUNT_MISSING,

        /** 营销 / 广告 / 非交易内容。 */
        MARKETING_NOISE,

        /** 页面里有多个分不出高下的金额。 */
        AMOUNT_AMBIGUOUS,

        /** 页面看着像支付页，但找不到可信金额。 */
        AMOUNT_NOT_FOUND,

        /** 认得出是支付页，但收支方向确定不了——**不猜方向**。 */
        DIRECTION_UNKNOWN,
    }

    /**
     * 一次读取的**页面形态**：用于让调用方区分「付款前」与「付款完成」。
     *
     * 提取器本身不改行为——它只把读到的形态说清楚，由服务决定要不要开始一条实时流程。
     */
    enum class PageKind {
        /** 付款前：有「去支付 / 极速付款 / 立即付费」这类**动作**，且没有完成态。 */
        PRE_PAYMENT,

        /** 完成态：页面在宣告一笔已经完成的付款。 */
        COMPLETED,

        /** 其他（详情页、无关页面）。 */
        OTHER,
    }

    fun extract(root: TextNode): Result {
        val lines = PageTextLines.read(root)
        if (lines.isEmpty()) return Result.Unrecognized(Reason.NOT_A_PAYMENT_PAGE)
        val text = lines.joinToString(" ") { it.text }

        val status = statusOf(text)
        val detailPage = DETAIL_PAGE.containsMatchIn(text)
        val completedPage = PaymentSignal.hasStrongSignal(text) || ALIPAY_COMPLETION.containsMatchIn(text)
        // 只有完成态（或明确的详情页）才算「认得出这是一页支付」。失败 / 待付款字样本身也是
        // 认页证据——它们让调用方记一条「不是完成状态」，而不是让这一页静默消失。
        if (status == PageStatus.COMPLETED && !completedPage && !detailPage) {
            // 付款前页面是一个**单独的结论**：它说明有一笔付款正在进行。
            // 但仅凭一个动作词就下这个结论会把浏览页上的「去支付」也算进来，
            // 所以要求页面上同时有金额形态，或本来就有支付语境的词（确认支付 / 付款方式…）。
            return Result.Unrecognized(
                if (hasPrePaymentEvidence(text)) Reason.PRE_PAYMENT_PAGE else Reason.NOT_A_PAYMENT_PAGE,
            )
        }
        if (PaymentSignal.looksLikeNoise(text)) return Result.Unrecognized(Reason.MARKETING_NOISE)
        // 转账 / 红包 / 收款码不属于「付款成功页 / 账单详情页」这两类，不在这里兜底。
        if (TRANSFER_PAGE.containsMatchIn(text)) return Result.Unrecognized(Reason.NOT_A_PAYMENT_PAGE)

        // 裸小数（`-36.80`）只有在**已经过闸门**的页面上才允许认：否则页面上的单号、日期、
        // 余额都能以「无货币符号的小数」的形态溜进来。
        val amount = resolveAmount(lines) ?: return Result.Unrecognized(
            when {
                // 金额冲突 / 多个说不清关系的候选：如实说「分不出是哪一个」，
                // 而不是笼统地说「没找到金额」——两者的排查方向完全不同。
                amountCandidates(lines) > 1 -> Reason.AMOUNT_AMBIGUOUS
                // 页面在宣告完成、却读不到金额：这是**完成页金额缺失**，不是「与支付无关」。
                // 分开报，真机上才分得清该补哪一层。
                completedPage -> Reason.PRE_PAYMENT_OR_AMOUNT_MISSING
                else -> Reason.AMOUNT_NOT_FOUND
            },
        )

        val direction = directionOf(lines, text, amount.value, amount.sign)
        // 完成态页面必须能定出方向——补到一笔同额反向的账上就是错账。非完成态页面反正不会
        // 用来补字段或补记，方向缺省成支出即可，不必因此让整页消失。
        if (direction == null && status == PageStatus.COMPLETED) {
            return Result.Unrecognized(Reason.DIRECTION_UNKNOWN)
        }

        return Result.Recognized(
            PaymentPageEvidence(
                amount = amount.value.abs(),
                merchant = merchantFrom(lines, amount.value.abs()),
                merchantDiagnostic = merchantDiagnosis(lines, amount.value.abs()),
                rawText = text,
                paymentTimeHint = paymentTimeHint(text),
                status = status,
                orderId = orderId(text),
                amountFromSignedDecimal = amount.signed,
                transactionType = direction ?: TransactionType.EXPENSE,
            ),
        )
    }

    /** 页面上全部可读文本（`text` 与 `contentDescription`），诊断与「是不是支付页」判断用。 */
    fun readableText(root: TextNode): String = PageTextLines.read(root).joinToString(" ") { it.text }

    /**
     * 这一页属于哪一类。**只读、无副作用**，供服务决定要不要开始一条实时付款流程。
     *
     * 与 [extract] 共用同一套判据（[hasPrePaymentEvidence] / 完成态白名单），
     * 两处各写一份必然漂移——漂移的表现会是「提取器认得出完成页，服务却当成付款前页面」。
     */
    fun pageKindOf(root: TextNode): PageKind {
        val text = readableText(root)
        if (text.isBlank()) return PageKind.OTHER
        if (PaymentSignal.hasStrongSignal(text) || ALIPAY_COMPLETION.containsMatchIn(text)) {
            return PageKind.COMPLETED
        }
        return if (hasPrePaymentEvidence(text)) PageKind.PRE_PAYMENT else PageKind.OTHER
    }

    /**
     * **付款前**页面上的实际支付金额，供实时流程使用。
     *
     * 与完成页共用 [resolveAmount] 的字段关系判定，但**允许在仍然分不出时取一个上限**：
     * 付款前页面只用来建立一条短时流程，金额取大一点只会让「金额必须一致」这条匹配条件
     * 更严格（宁可匹配不上、也不要把两笔不同的付款配到一起），**绝不会拿去记账**。
     *
     * 分不出时取「最大的那个数」还有一个真实依据：付款确认页上的实付金额**永远不会超过**
     * 同页的原价，而原价恰好是同一页上更大的那个数。取上界等于让完成页的实付
     * （它会与流程里的数比对）成为唯一决定记录金额的一侧。
     *
     * 读不出来就返回 null——调用方据此**不**建立实时流程，而不是拿一个猜的数去记账。
     */
    fun payableAmountOf(root: TextNode): BigDecimal? {
        val lines = PageTextLines.read(root)
        AlipayMerchantTemplates.confirmationAmount(lines)?.let { return it }
        val strict = resolveAmount(lines)?.value?.abs()
        if (strict != null) return strict
        val claims = claims(lines)
        val largest = claims
            .filter { it.inlineRole == null && it.parentRole !in MONEY_ROLES }
            .filter { it.score >= MoneyParser.MIN_SCORE || it.bareSigned }
            .maxByOrNull { it.token.value.abs() }
        if (largest != null) return largest.token.value.abs()
        // 真机上订单页的金额是「`¥` 一个节点、`16` 一个节点」，拼起来才是 `¥ 16`——
        // 没有小数点（[MONEY] 认不出），也没有正负号。只把它当**这一页有金额**的佐证，
        // 取上界用于建立实时流程；完成页那条严格规则才是决定记录金额的一侧。
        //
        // 单号 / 日期那类数字要排除（`订单号 2026…`）：它们不是钱，
        // 收进来只会造出一条金额荒唐、永远匹配不上的流程。
        return lines
            .mapNotNull { line ->
                val raw = BARE_INTEGER.find(line.text)?.groupValues?.get(1) ?: return@mapNotNull null
                if (NON_MONEY_LABEL.containsMatchIn(line.text)) return@mapNotNull null
                raw.toBigDecimalOrNull()
                    // 与其它金额一样统一到两位小数：`16` 与 `16.00` 是同一个数。
                    ?.setScale(2)
            }
            .maxOrNull()
    }

    /**
     * 页面上读得到的商户（与金额同源的两档证据）。付款前页面上商户常常没有标签，读不到就是 null。
     */
    fun merchantOf(root: TextNode): String? {
        val lines = PageTextLines.read(root)
        val amount = payableAmountOf(root) ?: return null
        return merchantFrom(lines, amount)
    }


    /**
     * 页面上有「刚刚做了一半的付款」的证据：一个**明确的付款动作词**，
     * 加上**金额形态**或支付语境词作为佐证。
     *
     * 为什么要佐证：`去支付` 三个字在支付宝的浏览页、活动页上到处都是，
     * 只看到它就宣布「有一笔付款正在进行」，会让实时流程被无关页面反复刷新。
     * 佐证条件与「金额是否读得出来」无关——真机上金额常常被拆成
     * `¥` 与 `16` 两个节点、也常常不带小数点，两种形态都算。
     */
    private fun hasPrePaymentEvidence(text: String): Boolean {
        if (!PRE_PAYMENT_ACTION.containsMatchIn(text)) return false
        // 佐证条件与「金额能不能被提取器读出来」无关：真机上金额常常被拆成 `¥` 与 `16`
        // 两个节点、也常常不带小数点（`16` 而不是 `16.00`），两种形态都算。
        return MONEY.containsMatchIn(text) || YUAN_ONLY.containsMatchIn(text)
    }

    /**
     * 一个可信金额：绝对值、是否来自裸小数、以及**符号**。
     *
     * 符号单独留着是因为它是方向线索之一：`-36.80` 是支出，`+100.00` 是收入。
     * 但它只是**线索**不是结论——与显式收支字段冲突时由 [directionOf] 判定为方向不明。
     */
    private data class Amount(val value: BigDecimal, val signed: Boolean, val sign: Sign)

    private enum class Sign { NEGATIVE, POSITIVE, UNSIGNED }

    /**
     * 页面上一个金额**候选的位置**。
     *
     * 位置是这一层存在的理由：只有知道「这个数在页面的哪个节点、和哪些文字同处一行」，
     * 才能判断它是实付、优惠、原价还是余额。整页拼成一句话之后，这个信息就没了。
     */
    private data class AmountToken(
        val value: BigDecimal,
        /** 匹配到的原文（含货币符号与正负号），用来判断符号。 */
        val raw: String,
        val lineIndex: Int,
        /** 行内下标；用来判断「标签与值是同一行」。 */
        val start: Int,
        /** 带 `+` / `-` 号（账单详情页的主金额通常是这种形态）。 */
        val signed: Boolean,
    )

    /** 页面字段的角色。**只有实际支付类是交易金额**，其余全是干扰项。 */
    private enum class FieldRole {
        /** 实际支付 / 实付 / 付款金额——唯一可以作为交易金额的字段。 */
        ACTUAL_PAYMENT,

        /** 原价 / 订单金额 / 商品金额：不是这笔实际付出的钱。 */
        ORIGINAL_PRICE,

        /** 优惠 / 立减 / 折扣 / 减免：少付的部分，不是付出去的部分。 */
        DISCOUNT,

        /** 余额 / 剩余：账户状态，不是一笔交易。 */
        BALANCE,

        /** 手续费 / 服务费：附加费用，不是本笔金额。 */
        FEE,

        /** 日期 / 时间 / 单号：数字长得像金额，实际不是钱。 */
        NON_MONEY,
    }

    /**
     * 「这个数是什么」已经说清楚、且**不是本笔交易金额**的那些角色。
     *
     * 兜底档只认形态（带货币符号 / 带正负号），而这些角色是页面**明说**的另一种含义——
     * `优惠 ¥5.00` 的分数比主金额还高，只按形态挑就会把优惠当成实付。
     */
    private val MONEY_ROLES = setOf(
        FieldRole.ACTUAL_PAYMENT,
        FieldRole.ORIGINAL_PRICE,
        FieldRole.DISCOUNT,
        FieldRole.BALANCE,
        FieldRole.FEE,
    )

    /** 一个候选金额，外加**它周围所有能说明它是什么**的证据。 */
    private data class Claim(
        val token: AmountToken,
        /** 同处一行、紧邻在数值之前的字段标签（`实付金额 ¥36.80` 里的「实付金额」）。 */
        val inlineLabel: String?,
        /** 紧邻的**前一行**整行就是一个字段标签（标签与值分处两个节点）。 */
        val parentLabel: String?,
        /** 金额上的货币符号 / 交易动词打分（沿用 [MoneyParser]，负号另算）。 */
        val score: Int,
    ) {
        /** 同行标签说的角色，优先采用——它离数值最近。 */
        val role: FieldRole? get() = inlineRole ?: parentRole

        val inlineRole: FieldRole? get() = inlineLabel?.let { labelOf(it) }

        val parentRole: FieldRole? get() = parentLabel?.let { labelOf(it) }

        /** 标签不认识时，靠带符号的裸小数（`-43.00`）当主金额。 */
        val bareSigned: Boolean get() = role == null && token.signed
    }

    /**
     * 挑出**实际支付金额**。
     *
     * ## 为什么不能只按 [MoneyParser] 打分
     *
     * 旧实现先跑 `MoneyParser.scan`，只要「带货币符号」的唯一候选就直接采用。
     * 在 `付款成功 / -43.00 / 商户：铁路售票测试商户 / 优惠 ¥5.00` 这种页面上，
     * 主金额是**没有货币符号**的带符号小数，而优惠金额带 `¥`——于是「有符号」这个
     * 与字段含义无关的特征赢了，5.00 被当成实付金额。
     *
     * ## 判据：字段关系优先，打分只用来兜底
     *
     * 1. **被指名的实付字段**（`实付金额 ¥36.80`）：唯一可直接采用的证据。
     * 2. **没有被任何「这不是本笔金额」标签标记过的候选**，且只剩一个：
     *    `付款成功 / -43.00 / 优惠 ¥5.00` 走的正是这一档——优惠被页面**明说**成「少付的部分」，
     *    于是只有 43.00 留下来。**字段含义压过「谁带货币符号」**，这就是本次修复的核心。
     * 3. **只按形态兜底**：带货币符号（`¥36.80`）或带正负号的裸小数（`-43.00`）。
     *    一个不带标签、不带符号、也没有交易动词的数字不在这里——它在页面上只是「一个数字」。
     *
     * 标签可以写在数值同行（`实付金额 ¥36.80`），也可以**独占前一行、值在子节点或下一个兄弟
     * 节点上**——后者正是「标签与数值分成不同节点」的现实写法，两处都认。
     *
     * 每一档都是**票数唯一才认**：两个金额各有各的说法（`实付金额 ¥43.00` 与 `实际支付 ¥55.00`）
     * 就返回 null，让调用方按「金额冲突」记一条诊断——**绝不取第一个数**。
     */
    private fun resolveAmount(lines: List<PageLine>): Amount? {
        val claims = claims(lines)

        // 第一优先：**被指名**的实际支付金额（`实付金额 ¥36.80`），且恰好只有一个。
        // 两个「实付金额」是页面自相矛盾，交给下面的冲突判定，不在这里挑一个。
        pick(claims.filter { it.inlineRole == FieldRole.ACTUAL_PAYMENT })
            ?.let { return it.toAmount() }
        if (claims.count { it.inlineRole == FieldRole.ACTUAL_PAYMENT } > 1) return null

        // 第二优先：**没有任何「这不是本笔金额」的标签**的候选，且恰好只有一个。
        //
        // `付款成功 / -43.00 / 优惠 ¥5.00` 属于这一档：优惠被页面**明说**成「少付的部分」，
        // 于是只有 43.00 留下来。这就是本次修复的核心——**字段含义压过「谁带货币符号」**。
        // `¥36.80` 与 `当前状态 交易成功` 同页时也落在这一档。
        val unnamed = claims.filter { it.inlineRole == null && it.parentRole !in MONEY_ROLES }
        pick(unnamed)?.let { return it.toAmount() }

        // 兜底档：只按形态挑（带货币符号 / 带正负号的裸小数）。
        // 页面上一个不带标签、不带符号、也没有交易动词的数字不在这里（`43.00` 单独一行
        // 在 `付款成功` 下只是「一个数字」，不是一笔钱）。
        pick(unnamed.filter { it.score >= MoneyParser.MIN_SCORE || it.bareSigned })
            ?.let { return it.toAmount() }
        return null
    }

    /** 票数唯一才认。去重键是**金额的绝对值**：`-36.80` 与 `36.80` 是同一个数。 */
    private fun pick(claims: List<Claim>): Claim? =
        claims.distinctBy { it.token.value.abs() }.singleOrNull()

    /**
     * 页面上有几个**说不清是哪一个**的交易金额候选（按绝对值去重）。
     *
     * 判据刻意不看「谁带货币符号」——那正是这次的错源。带标签的候选中，只有
     * [FieldRole.ACTUAL_PAYMENT] 是页面**指名**的交易金额；其余标签（优惠 / 原价 / 余额）
     * 说的是「这不是本笔金额」，它们互相冲突时同样要报冲突。
     */
    private fun amountCandidates(lines: List<PageLine>): Int {
        val claims = claims(lines)
        // 页面指名了「实际支付」时，冲突范围就限定在那些字段内：
        // 此时别的数字（优惠 / 余额）本来就不参与竞争。
        val named = claims.filter { it.inlineRole == FieldRole.ACTUAL_PAYMENT }
        val pool = if (named.isNotEmpty()) {
            named
        } else {
            claims.filter {
                it.inlineRole != null ||
                    it.parentRole in MONEY_ROLES ||
                    it.score >= MoneyParser.MIN_SCORE ||
                    it.bareSigned
            }
        }
        return pool.distinctBy { it.token.value.abs() }.size
    }

    private fun Claim.toAmount(): Amount = Amount(
        value = token.value,
        signed = token.signed,
        sign = when {
            token.value.signum() < 0 -> Sign.NEGATIVE
            token.value.signum() > 0 && token.raw.trimStart().startsWith("+") -> Sign.POSITIVE
            else -> Sign.UNSIGNED
        },
    )

    /**
     * 页面上全部金额候选，及其字段关系。
     *
     * 候选来自 [MONEY]（与 [MoneyParser] 同一套形态，但**保留行内位置**），
     * **刻意不从整页拼接文本里取**：那会丢掉「哪一行、哪个节点」这些判断字段含义的唯一依据。
     */
    private fun claims(lines: List<PageLine>): List<Claim> = lines.flatMapIndexed { index, line ->
        MONEY.findAll(line.text).mapNotNull { match ->
            val raw = match.value
            // 数值要走**只含数字与符号**的文本：货币符号与千分位喂给 BigDecimal 会直接解析失败，
            // 而解析失败在这里的表现是「整页一个金额都没有」——静默、且看起来像页面问题。
            val value = runCatching {
                BigDecimal(
                    raw.replace(",", "")
                        .replace("¥", "")
                        .replace("￥", "")
                        .replace("−", "-")
                        .trim(),
                ).setScale(2)
            }.getOrNull() ?: return@mapNotNull null
            if (value.signum() == 0) return@mapNotNull null
            val token = AmountToken(
                value = value,
                raw = raw,
                lineIndex = index,
                start = match.range.first,
                signed = raw.trimStart().startsWith("+") || raw.trimStart().startsWith("-") ||
                    raw.trimStart().startsWith("−"),
            )
            Claim(
                token = token,
                inlineLabel = inlineLabelBefore(line, token),
                parentLabel = parentLabelOf(lines, token),
                score = MoneyParser.candidates(line.text)
                    .firstOrNull { it.amount.abs().compareTo(value.abs()) == 0 }
                    ?.score ?: 0,
            )
        }
    }

    /**
     * 同行、紧邻在数值之前的字段标签。
     *
     * 标签从行内任意位置开始找（不要求行首）：票面常把 `付款成功` 与 `实付金额 ¥36.80`
     * 排在同一行。**要求标签与数字之间至少有一个空白或冒号**——否则 `优惠` 会从
     * `优惠券已到账` 这种句子里粘出来，而不带分隔符的相邻写法本来就不是「字段：值」。
     */
    private fun inlineLabelBefore(line: PageLine, token: AmountToken): String? {
        val text = line.text
        val hash = text.indexOf('#')
        if (hash in 0 until token.start) return null
        for (length in LABEL_MAX downTo 2) {
            val start = token.start - length
            if (start < 0) continue
            // 标签前面不能紧挨数字或小数点：`1234.56` 里截出来的 `34.56` 不是「标签 + 值」。
            if (start > 0 && (text[start - 1].isDigit() || text[start - 1] == '.')) continue
            val candidate = text.substring(start, token.start)
            if (labelOf(candidate) == null) continue
            if (!text.regionMatches(start, candidate, 0, length)) continue
            val separator = text.getOrNull(token.start - 1)
            if (separator != null && (separator.isWhitespace() || separator == ':' || separator == '：')) {
                return candidate.trim()
            }
        }
        return null
    }

    /**
     * 标签独占**前一行**、值在本行（子节点或下一个兄弟节点）时的标签。
     *
     * 只看相邻一行，且那一行必须**本身就是个标签**——否则一个以 `优惠` 开头的句子
     * 会把下面任意一个数字都收成"优惠金额"。
     */
    private fun parentLabelOf(lines: List<PageLine>, token: AmountToken): String? {
        if (token.start != 0) return null
        val parent = lines.getOrNull(token.lineIndex - 1) ?: return null
        val text = parent.text.trim()
        if (text.length > LABEL_MAX) return null
        // 父行以数字或小数点结尾时，本行的小数其实是**那个数字的续行**
        // （`订单号 20260928123456` 在树里常被拆成两行）。那不是"标签 + 值"，是同一个数字。
        if (text.lastOrNull()?.isDigit() == true || text.lastOrNull() == '.' || text.lastOrNull() == ',') return null
        return text.takeIf { labelOf(it) != null }
    }

    /** 支付状态：有失败 / 待付款字样就不是完成态。判定顺序与微信一致（失败优先于待付款）。 */
    private fun statusOf(text: String): PageStatus = when {
        PAGE_FAILED.containsMatchIn(text) -> PageStatus.FAILED
        PAGE_PENDING.containsMatchIn(text) -> PageStatus.PENDING
        else -> PageStatus.COMPLETED
    }

    /**
     * 收支方向：只认**三处**证据，且必须互相一致。
     *
     * 为什么不用「整页文本里有没有『收入』两个字」：商品名里就可能有（`收入证明打印服务`），
     * 翻错方向会把一笔支出补到一笔同额收入上。方向必须是**字段级 / 状态级**的证据。
     */
    private fun directionOf(
        lines: List<PageLine>,
        text: String,
        amount: BigDecimal,
        sign: Sign,
    ): TransactionType? {
        val votes = mutableListOf<TransactionType>()
        labelledDirection(lines, text)?.let { votes += it }
        statusDirection(text)?.let { votes += it }
        when (sign) {
            Sign.NEGATIVE -> votes += TransactionType.EXPENSE
            Sign.POSITIVE -> votes += TransactionType.INCOME
            Sign.UNSIGNED -> Unit
        }
        // 0 个投票 → 无方向；多个**不同**投票 → 方向矛盾。两种都不是「挑一个」的机会。
        return votes.distinct().singleOrNull()
    }

    /** 显式的收支字段：整行就是「收入 / 支出」，或 `交易类型：收入`。 */
    private fun labelledDirection(lines: List<PageLine>, text: String): TransactionType? {
        lines.forEach { line ->
            when (line.text.trim()) {
                "支出", "付款" -> return TransactionType.EXPENSE
                "收入", "收款" -> return TransactionType.INCOME
            }
        }
        val label = DIRECTION_FIELD.find(text)?.groupValues?.get(1) ?: return null
        return when (label) {
            "支出", "付款" -> TransactionType.EXPENSE
            "收入", "收款" -> TransactionType.INCOME
            else -> null
        }
    }

    /** 完成态短语里的方向。**只查这张白名单**，不扫任意文本。 */
    private fun statusDirection(text: String): TransactionType? {
        val expense = EXPENSE_STATUS.containsMatchIn(text)
        val income = INCOME_STATUS.containsMatchIn(text)
        return when {
            expense && !income -> TransactionType.EXPENSE
            income && !expense -> TransactionType.INCOME
            else -> null
        }
    }

    /** 显式标注的交易单号。**没有就不给**——不假设订单号一定存在。 */
    private fun orderId(text: String): String? = ORDER_LABEL
        .find(text)
        ?.groupValues?.get(1)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    /**
     * 按证据强弱挑商户，取**第一档恰好只有一个候选**的结果。
     *
     * 支付宝只给两档：显式标签同行、标签与值的相邻/父子结构。**没有第三档弱候选**——
     * 「页面里唯一一个像名字的行」在支付宝页上可能是商品名、活动名或按钮，拿它当商户就是猜。
     * 档内出现多个候选直接返回 null，不往下降。
     */
    private fun merchantFrom(lines: List<PageLine>, amount: BigDecimal): String? {
        when (val field = MerchantFieldReader.read(lines) { isPlausibleName(it, amount, explicit = true) }) {
            is MerchantFieldReader.Result.Found -> return field.value
            is MerchantFieldReader.Result.Conflict -> return null
            MerchantFieldReader.Result.Rejected -> return null
            MerchantFieldReader.Result.Missing -> Unit
        }
        AlipayMerchantTemplates.find(lines, amount) { isPlausibleName(it, amount, explicit = true) }
            ?.let { return it.value }
        val tiers = listOf(
            labelledInOneLine(lines, amount),
            labelThenValue(lines, amount),
        )
        tiers.forEach { tier ->
            if (tier.size > 1) return null
            tier.singleOrNull()?.let { return it }
        }
        return null
    }

    private fun merchantDiagnosis(lines: List<PageLine>, amount: BigDecimal): String {
        val field = MerchantFieldReader.read(lines) { isPlausibleName(it, amount, explicit = true) }
        if (field == MerchantFieldReader.Result.Missing) {
            AlipayMerchantTemplates.find(lines, amount) { isPlausibleName(it, amount, explicit = true) }?.let {
                return "模板=" + it.template + "；取值节点=" + it.nodeId
            }
        }
        return MerchantFieldReader.describe(field)
    }

    /** 档 1：值写在标签同行——`商户：麦当劳`、`收款方：张三`。 */
    private fun labelledInOneLine(lines: List<PageLine>, amount: BigDecimal): List<String> {
        // 先抽值再校验：`收款方：遇见小面` 整行带着标签词，按「整行像不像名字」筛会连值一起丢掉。
        return lines.mapNotNull { line ->
            LABEL_INLINE.find(line.text)
                ?.groupValues?.get(1)
                ?.trim()
                ?.takeIf { it.isNotEmpty() && isPlausibleName(it, amount) }
        }.distinct()
    }

    /** 档 2：标签单独一行，值在它的**子节点或下一个兄弟节点**上（子节点优先）。 */
    private fun labelThenValue(lines: List<PageLine>, amount: BigDecimal): List<String> {
        return lines.mapIndexedNotNull { index, line ->
            if (!isLabelOnly(line.text)) return@mapIndexedNotNull null
            val next = lines.getOrNull(index + 1) ?: return@mapIndexedNotNull null
            val child = next.takeIf { it.parent == line.nodeId }
            val sibling = next.takeIf { it.parent == line.parent }
            val value = child ?: sibling ?: return@mapIndexedNotNull null
            value.text.takeIf { isPlausibleName(it, amount) }
        }.distinct()
    }

    /**
     * 一行文本能不能当作商户名。
     *
     * 允许数字与括号（`7-11便利店`、`麦当劳(正佳广场店)`），但排除**支付机构 / 支付方式 /
     * 界面文案**——它们出现在商户位是它们的形态而非商户。
     */
    private fun isPlausibleName(value: String, amount: BigDecimal, explicit: Boolean = false): Boolean {
        val text = value.trim()
        if (text.length !in 2..(if (explicit) 100 else MAX_MERCHANT)) return false
        if (!HAS_WORD.containsMatchIn(text)) return false
        if (text.contains(amount.toPlainString())) return false
        if (DATE_LIKE.containsMatchIn(text)) return false
        if (TIME_LIKE.containsMatchIn(text)) return false
        if (MONEY_LIKE.matches(text)) return false
        if (ORDER_LIKE.containsMatchIn(text)) return false
        if (LONG_DIGITS.containsMatchIn(text)) return false
        // 支付机构 / 支付方式 / 界面文案：`包含即排除`，`查看账单详情` 这类带后缀的也会被挡下。
        if (NON_MERCHANT_ENTITIES.any { text == it || (!explicit && text.contains(it)) }) return false
        if (PROMO.any { text.contains(it) }) return false
        // 以标签开头的行由前两档负责把「值」取出来；放到这里当候选只会把标签本身当成商户名。
        if (LABEL_WORDS.any { text.startsWith(it) }) return false
        return true
    }

    private fun isLabelOnly(value: String): Boolean = LABELS.any { value.trim() == it }

    /**
     * 页面上显式标注的交易时间。**只认带标签的**，返回本地时区的毫秒时间戳；解析不出来就是 null。
     */
    private fun paymentTimeHint(text: String): Long? {
        val groups = LABELLED_TIME.find(text)?.groupValues ?: return null
        val year = groups[1].toIntOrNull() ?: return null
        val month = groups[2].toIntOrNull() ?: return null
        val day = groups[3].toIntOrNull() ?: return null
        val hour = groups[4].toIntOrNull() ?: return null
        val minute = groups[5].toIntOrNull() ?: return null
        val second = groups[6].toIntOrNull() ?: 0
        return runCatching {
            LocalDateTime.of(LocalDate.of(year, month, day), LocalTime.of(hour, minute, second))
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        }.getOrNull()
    }

    companion object {
        private const val MAX_MERCHANT = 24

        /** 账单 / 交易详情页特征。出现它就允许认**没有货币符号**的裸小数金额。 */
        private val DETAIL_PAGE = Regex("""账单详情|交易详情|订单详情|交易记录|账单记录|订单信息|交易信息""")

        /** 支付宝完成态短语里，微信那套词表没覆盖的补充项。 */
        private val ALIPAY_COMPLETION = Regex("""已成功付款|付款成功|交易完成|支付完成|二维码付款""")

        private val PAGE_FAILED =
            Regex("""支付失败|付款失败|交易失败|扣款失败|支付不成功|支付未完成|付款未完成|交易关闭|已关闭""")
        private val PAGE_PENDING =
            Regex("""待付款|待支付|支付中|付款中|待确认支付|支付超时|待处理|等待付款""")

        /** 转账 / 红包 / 收款码：那几类不由「付款成功页 / 账单详情页」这两条路径兜底。 */
        private val TRANSFER_PAGE = Regex("""转账|发红包|抢红包|收款码|收钱码|扫码收款""")

        /**
         * **付款前**页面上的动作词。
         *
         * 只收「不可能出现在完成页上」的措辞，这是这份词表唯一的存在理由：
         * - `确认支付` / `确认付款` **不在**这里——它们同时出现在「请确认支付」与
         *   「确认支付成功」两种语境里，收进来会让一笔已完成付款被当成付款前页面；
         * - `去支付` / `极速付款` / `立即支付` 只可能是「还没付」。
         */
        private val PRE_PAYMENT_ACTION =
            Regex("""去支付|去付款|立即支付|立即付款|马上支付|极速付款|请支付|支付订单""")

        /**
         * 无货币符号的整数金额（`16`）。
         *
         * 真机日志里订单页的金额就是 `¥` 与 `16` 两个**分开的节点**
         * （`text=¥` 一行、`text=16` 一行），带小数点的 [MONEY] 匹配不到它。
         * 这里只把它当作「这一页有金额」的**佐证**，绝不用它来定交易金额。
         */
        private val YUAN_ONLY = Regex("""(?:^|\s)[¥￥]?\s?\d{1,6}(?:\s|$)""")

        /**
         * 整行就是一个整数金额（`16`）。
         *
         * 真机订单页把 `¥` 与金额拆成两个节点，拼起来是 `¥ 16`——没有小数点、
         * 也没有正负号，[MONEY] 认不出来。它**只用来判断「这一页有金额」并取一个上界**，
         * 绝不作为交易金额写入任何待确认或账单。
         */
        private val BARE_INTEGER = Regex("""(?:^|\s)[¥￥]?\s?(\d{1,6})(?:\s|$)""")

        /** 完成态短语里的方向。**只用这张白名单**，不扫任意文本里的「收入」二字。 */
        private val EXPENSE_STATUS =
            Regex("""付款成功|支付成功|成功付款|已支付|已付款|付款完成|支付完成|扣款成功|已扣款|已成功付款""")
        private val INCOME_STATUS =
            Regex("""收款成功|已收款|收款到账|已到账|已入账|入账成功|收到转账|退款成功|已退款""")

        /** 字段级的收支方向：整行「收入 / 支出」，或 `交易类型：收入` 这类带标签写法。 */
        private val DIRECTION_FIELD =
            Regex("""(?:交易类型|收支类型|资金流向|交易方向|收支方向)\s*[:：]\s*(收入|支出|付款|收款)""")

        /** 标签文本属于哪一类字段。返回 null = 不认识（可能只是普通文字）。 */
        private fun labelOf(label: String): FieldRole? {
            val text = label.trim()
            // 顺序要紧：`实付金额` 含「金额」，「原价」与「优惠」可能同时出现在同一条文案里，
            // 谁先命中就归谁——所以最具体的（实际支付）放最前，最泛的（其他）放最后。
            return when {
                ACTUAL_PAYMENT_LABEL.containsMatchIn(text) -> FieldRole.ACTUAL_PAYMENT
                DISCOUNT_LABEL.containsMatchIn(text) -> FieldRole.DISCOUNT
                ORIGINAL_PRICE_LABEL.containsMatchIn(text) -> FieldRole.ORIGINAL_PRICE
                BALANCE_LABEL.containsMatchIn(text) -> FieldRole.BALANCE
                FEE_LABEL.containsMatchIn(text) -> FieldRole.FEE
                NON_MONEY_LABEL.containsMatchIn(text) -> FieldRole.NON_MONEY
                else -> null
            }
        }

        /**
         * 金额形态。**比 [MoneyParser] 多保留一个行内位置**，因为字段关系判断依赖它。
         *
         * 与 [MoneyParser] 保持同一套边界：不允许从 `20260928123456` 或 `26.09.28`（日期）
         * 这种串里截出子串。**刻意不用 `MoneyParser` 的合并文本扫描**——那会把
         * 「¥36.80」与「余额 -36.80」这种跨行的数字合进同一个候选集，
         * 而「哪一行」正是本次要修的 bug 所依赖的信息。
         */
        private val MONEY = Regex(
            """(?<![\d:.,])[-−+]?(?:¥|￥)?\s?(\d{1,3}(?:,\d{3})+|\d+)\.\d{2}(?![\d:.])""",
        )

        /** 字段标签的最大长度。`实际支付金额` 是 6 个字，留一点余量。 */
        private const val LABEL_MAX = 10

        /**
         * 字段标签 → 角色。**按「最具体优先」排列**，由 [labelOf] 依序匹配。
         *
         * `实际支付` / `实付` / `付款金额` 是唯一被指名道姓的交易金额；
         * `优惠`、`原价`、`余额`、`手续费` 都是**不是这笔钱**的字段——
         * 认错其中一个的代价就是把一笔 43 元的付款记成 5 元。
         */
        /**
         * 「实际到手 / 实际付出」的金额字段。
         *
         * 顺序要紧：正则的 `|` 是**从左到右**尝试的。最具体的写法必须先出现，
         * 否则 `实际支付` 会被更短的模式抢先命中，`应付金额` 又会被 `付金额` 命中——
         * 于是「应付」（页面写的应付总额）与「实付」被当成同一个字段，冲突就此消失。
         *
         * `应付金额` / `应收金额` 放在这一组：它们写的是**这一笔要付 / 要收的钱**，
         * 只是少了「实」字。把它们归到原价那一档会让「页面上只有应付、没有实付」的
         * 真实页面变成认不出金额。
         */
        private val ACTUAL_PAYMENT_LABEL = Regex(
            """实付金额|实际支付金额|实际支付|实付款|实付|付款金额|交易金额|付款总额|应付金额|应收金额""",
        )
        private val DISCOUNT_LABEL =
            Regex("""优惠|立减|折扣|减免|抵扣|折后|红包抵|券抵""")
        private val ORIGINAL_PRICE_LABEL =
            Regex("""原价|订单金额|商品金额|商品总价|总价""")
        private val BALANCE_LABEL =
            Regex("""余额|剩余|可用|账户余额""")
        private val FEE_LABEL =
            Regex("""手续费|服务费|运费|附加费""")

        /** 数字长得像金额、其实不是钱的字段。 */
        private val NON_MONEY_LABEL = Regex(
            """单号|流水号|编号|订单号|交易号|尾号|卡号|账号|日期|时间|生效|到期|积分|次数""",
        )

        /** 显式单号标签。 */
        private val ORDER_LABEL =
            Regex("""(?:交易单号|订单号|商户订单号|商家订单号|支付订单号|交易号|流水号)\s*[:：]?\s*([A-Za-z0-9\-]{6,})""")

        /** 商户标签。写成「标签 + 分隔符 + 值」这一种句式，避免把别的行吃进来。 */
        private val LABEL_INLINE =
            Regex("""^(?:商户名称|商户全称|商户|收款方|收款人|付款给|商家|交易对方|付款对象|对方)\s*[:：]\s*(\S.{1,23})$""")

        /** 只有标签、没有值的那些行（值是子节点或下一个兄弟节点）。 */
        private val LABELS =
            listOf("商户名称", "商户全称", "商户", "收款方", "收款人", "商家", "交易对方", "付款对象", "对方")

        /** 一切可能出现在商户值前面的标签词。 */
        private val LABEL_WORDS = LABELS + listOf("付款方", "付款给", "转账给", "付款方式", "支付方式")

        private val LONG_DIGITS = Regex("""\d{6,}""")
        private val DATE_LIKE = Regex("""\d{4}\s*[-/年.]\s*\d{1,2}\s*[-/月.]\s*\d{1,2}\s*日?|[0-9]{1,2}\s*月\s*[0-9]{1,2}\s*日""")
        private val TIME_LIKE = Regex("""^[0-9]{1,2}\s*[:：]\s*[0-9]{2}(\s*[:：]\s*[0-9]{2})?$""")
        private val MONEY_LIKE = Regex("""^[¥￥]?\s*[0-9][0-9,]*(\.[0-9]{1,2})?\s*元?$""")
        private val ORDER_LIKE = Regex("""单号|流水号|参考号|凭证号|订单|编号|尾号|卡号|交易号""")
        private val HAS_WORD = Regex("""[一-龥A-Za-z]""")

        /**
         * 永远不是商户的东西：支付机构、支付方式、账户、界面文案。
         *
         * `包含即排除`——「支付宝」与「余额宝」「花呗」说明的是**通过什么付**，
         * 不是**付给了谁**；把它们写成商户会让之后所有同来源账单的分类学习被带偏。
         */
        private val NON_MERCHANT_ENTITIES = listOf(
            "支付宝", "余额宝", "花呗", "借呗", "网商银行", "蚂蚁",
            "余额", "银行卡", "信用卡", "储蓄卡", "账户", "账户余额",
            "付款方式", "支付方式", "付款账户", "支付账户", "交易方式", "资金来源",
            "当前状态", "交易状态", "交易类型", "收支类型", "订单状态",
            "账单详情", "交易详情", "订单详情", "查看详情", "查看更多", "更多",
            "付款成功", "支付成功", "交易成功", "成功付款", "完成", "返回", "关闭", "确定", "取消",
        )

        /** 营销词：出现在商户位说明那一行不是商户，是推广或按钮。 */
        private val PROMO = listOf(
            "优惠", "立减", "领券", "满减", "折扣", "抽奖", "中奖", "限时", "免单", "返现", "推荐", "红包",
        )

        /** `交易时间 2026-09-27 14:30:05` 这类**带标签**的时间。 */
        private val LABELLED_TIME = Regex(
            """(?:交易时间|付款时间|支付时间|创建时间|完成时间|下单时间|交易日期|转账时间)\s*[:：]?\s*""" +
                """(\d{4})\s*[-/年.]\s*(\d{1,2})\s*[-/月.]\s*(\d{1,2})\s*日?\s*""" +
                """(\d{1,2})\s*[:：]\s*(\d{2})(?:\s*[:：]\s*(\d{2}))?""",
        )
    }
}
