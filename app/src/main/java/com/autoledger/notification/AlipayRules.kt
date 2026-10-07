package com.autoledger.notification

import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.model.NotificationData
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal

/**
 * 支付宝专属规则：**已验证交易句式白名单** + 非完成态判定。
 *
 * 只被 [AlipayParser] 使用，不影响微信/银行共用组件。
 *
 * ## 为什么要有白名单
 *
 * 支付宝没有全渠道统一句式，而自由文本里的金额五花八门：交易金额、优惠金额、
 * 提现门槛、满减门槛、报价全都长成 `N.NN元`。**按「整条文本里唯一的金额」去猜，
 * 必然在「真实付款 + 推广尾文」上出错**——真机截图样本
 * 「你有一笔12.70元的支出，领最高2.7元满5元提现」就是三个金额，
 * 旧逻辑直接报「存在多个金额」进待确认。
 *
 * 所以规则改成：**只认已验证句式，金额只从句式内部取**。
 *
 * 一条真实样本对应一条句式，格式不猜：
 *
 * | 句式 | 样本来源 | id |
 * |---|---|---|
 * | `你在{商户}有一笔{金额}元的免密/自动扣款支付` | `samples/2026-09-28-alipay-350-mypay.txt`（真机） | `auto_pay` |
 * | `你有一笔{金额}元的支出` | `samples/2026-09-29-alipay-expense-claim-1270.txt`（截图转录） | `expense_claim` |
 *
 * 新增句式必须**先有样本、后有代码，并且带测试**；不允许凭空扩展。
 *
 * ## 与自由文本闸门的关系
 *
 * 白名单命中 → 直接入账；没命中才走下面既有的三道闸（完成态 + 唯一金额 + 单一方向）。
 * 通用闸门识别不出「完成词在金额后面」「多个推广金额」这些形态，白名单正是为它们准备的。
 *
 * ## 逐字段匹配，不跨字段拼句
 *
 * 句式在**单个字段**里匹配（title / text / bigText / textLines / messages 各自独立）。
 * `searchableText` 是把所有字段用空格拼起来的，如果在拼接结果上匹配，
 * 「title = 你有一笔」+「text = 12.70元的支出」会拼出一个**根本不存在的交易**。
 */
internal object AlipayRules {

    // ── 已验证交易句式白名单 ────────────────────────────────────

    const val TEMPLATE_AUTO_PAY = "auto_pay"
    const val TEMPLATE_EXPENSE_CLAIM = "expense_claim"

    /** 白名单里当前有哪些句式。测试锁住它，防止有人只加代码不加样本说明。 */
    val templateIds: List<String> = listOf(TEMPLATE_AUTO_PAY, TEMPLATE_EXPENSE_CLAIM)

    /**
     * `你在{商户}有一笔{金额}元的免密/自动扣款支付`。
     * 完成声明在金额**后面**，通用完成态判定（只看金额前文）永远够不着。
     */
    private val AUTO_PAY =
        Regex("""你在(\S{2,20}?)有一笔([\d,]+(?:\.\d{1,2})?)元的免密/自动扣款支付""")

    /**
     * `你有一笔{金额}元的支出`。**金额只取句式内部**——句式之后的
     * 「领最高2.7元满5元提现」是推广金额，不参与交易金额判断。
     *
     * 仅允许空白与可选「的」的差异（截图样本是「元的支出」）；其余措辞不做扩展。
     */
    private val EXPENSE_CLAIM = Regex("""你有一笔\s*([\d,]+(?:\.\d{1,2})?)\s*元的?\s*支出""")

    /** 一条被**已验证句式**唯一确定的交易。 */
    data class TransactionHit(
        val amount: BigDecimal,
        val merchant: String?,
        val type: TransactionType,
        /** 命中的句式 id，用于诊断与测试。 */
        val templateId: String,
        /** 命中所在字段内的下标，用于上下文检查。 */
        val start: Int,
        /** 命中所在的字段序号（同一字段内找商户标签要用它）。 */
        val fieldIndex: Int,
        /** 命中了句式，但处在条件句 / 未来扣款 / 失败语境里——不是已完成交易。 */
        val blocked: Boolean,
        val blockedReason: String?,
    )

    /**
     * 逐字段找交易句式。
     *
     * 去重键是 **(金额, 商户, 是否被拦)**，不是金额本身：
     * 同一句被 text / bigText / messages 各写一遍时三者全等 → 一笔；
     * 而**同额不同商户**（或一处被判为非完成语境、另一处不是）是**两条互相冲突的证据**，
     * 按金额去重会把商户与状态上的矛盾吞掉，让上层误以为只有一笔。
     * 冲突留给上层——它会把这条通知放进待确认，而不是替用户挑一个。
     */
    fun transactions(fields: List<String>): List<TransactionHit> {
        val hits = mutableListOf<TransactionHit>()
        fields.asSequence()
            .mapNotNull { value -> value?.takeIf { it.isNotBlank() } }
            .forEachIndexed { fieldIndex, field ->
                AUTO_PAY.findAll(field).forEach { match ->
                    val amount = amountOf(match.groupValues[2]) ?: return@forEach
                    hits += TransactionHit(
                        amount = amount,
                        merchant = match.groupValues[1].trim(),
                        type = TransactionType.EXPENSE,
                        templateId = TEMPLATE_AUTO_PAY,
                        start = match.range.first,
                        fieldIndex = fieldIndex,
                        blocked = isNonCompleted(field, match.range.first),
                        blockedReason = NON_COMPLETED_REASON,
                    )
                }
                EXPENSE_CLAIM.findAll(field).forEach { match ->
                    val amount = amountOf(match.groupValues[1]) ?: return@forEach
                    hits += TransactionHit(
                        amount = amount,
                        // 推广尾文（「领最高2.7元满5元提现」）里没有任何商户标签，
                        // 也没有句式里的商户位置——**不给它编一个商户**。
                        merchant = null,
                        type = TransactionType.EXPENSE,
                        templateId = TEMPLATE_EXPENSE_CLAIM,
                        start = match.range.first,
                        fieldIndex = fieldIndex,
                        blocked = isNonCompleted(field, match.range.first),
                        blockedReason = NON_COMPLETED_REASON,
                    )
                }
            }
        return hits.distinctBy { Triple(it.amount, it.merchant, it.blocked) }
    }

    /**
     * 一条通知里用于句式匹配的字段。
     *
     * **刻意不含 `searchableText`（拼接结果）**——跨字段拼句会产生虚假交易。
     * 同时**刻意不含 `body`**：它是 text/bigText/textLines 的互含去重合并，
     * 同样可能把两个字段拼成一句。
     */
    fun fieldsOf(notification: NormalizedNotification): List<String> = fieldsOf(notification.source)

    /** 逐字段取值（聚合层直接拿到的是原始 [NotificationData]，也要走同一套逐字段规则）。 */
    fun fieldsOf(source: NotificationData): List<String> {
        val raw = listOfNotNull(
            source.title,
            source.text,
            source.bigText,
            source.subText,
            source.summaryText,
            source.infoText,
            source.ticker,
        ) + source.textLines + source.messages
        // 逐字段清理（全角数字 / 小数点 / 空白压缩）：截图样本里可能出现全角写法，
        // 而不做这一步的代价是「格式差异」让整条句式匹配不到。
        return raw.mapNotNull { NotificationNormalizer.cleanField(it) }
    }

    /**
     * 这笔交易的商户。
     *
     * ## 为什么不是「句式没有商户就永远为空」
     *
     * `你有一笔43.00元的支出` 句式里没有商户位，但同一条通知的**另一个字段**可能带着
     * 明确标签（`商户：麦当劳` / `收款方：XX`）。有标签就是证据，丢掉它等于白白少分类依据。
     *
     * ## 为什么也不直接全字段扫一遍
     *
     * 商户必须属于**这一笔**。所以分两步，证据强度递减：
     *
     * 1. **句式自带的商户**（`你在{商户}有一笔…`）——最强，直接采用；
     * 2. **同一个字段里**的显式标签——与句式同处一段文字，归属明确；
     * 3. 跨字段时**只有全通知恰好一个商户标签**才采用：一个标签 + 一笔交易，归属无歧义。
     *    两个及以上标签时放弃——那可能是摘要把另一笔交易的商户也带进来了。
     *
     * 标签识别复用 [TransactionPatterns.merchant]（只认 商户/收款方/付款给/对方 这类显式标签），
     * 所以「来源：支付宝」「支付宝服务通知」「优惠文案」都不会被当成商户。
     */
    fun merchantFor(hit: TransactionHit, fields: List<String>): String? {
        hit.merchant?.let { return it.takeIf { name -> isPlausibleMerchant(name, hit.fieldText(fields)) } }
        fields.getOrNull(hit.fieldIndex)?.let { sameField ->
            TransactionPatterns.merchant(sameField)
                ?.takeIf { name -> isPlausibleMerchant(name, sameField) }
                ?.let { return it }
        }
        val labelled = fields.mapNotNull { field ->
            TransactionPatterns.merchant(field)?.takeIf { name -> isPlausibleMerchant(name, field) }
        }.distinct()
        return labelled.singleOrNull()
    }

    private fun TransactionHit.fieldText(fields: List<String>): String = fields.getOrNull(fieldIndex).orEmpty()

    /**
     * 标签后面的那串字**是不是一个商户**。
     *
     * 标签本身挡不住「商户：支付宝」这种写法——渠道名、系统服务名、包名都可能出现在标签位，
     * 而它们被写进账单后会参与分类、还会被学成习惯（详见商户归一化那层的取舍）。
     * 这里只排除**明确不是交易对象**的东西，不做任何「像不像品牌」的猜测。
     */
    private fun isPlausibleMerchant(value: String, field: String): Boolean {
        val text = value.trim()
        if (text.length !in 2..24) return false
        if (text.all { it.isDigit() }) return false
        if (text.contains('.')) return false // 包名 / 域名
        // 标签的正则把小数点排除在取值之外，所以 `商户：com.eg.android.AlipayGphone`
        // 只会抓到 `com` 这一段——**紧跟小数点**说明它其实是被截断的包名/域名，不是商户。
        val at = field.indexOf(text)
        if (at >= 0 && field.getOrNull(at + text.length) == '.') return false
        return NOT_A_MERCHANT.none { text.contains(it) }
    }

    /** 支付渠道、系统服务与平台方：出现在标签位也不是收款对象。 */
    private val NOT_A_MERCHANT = listOf(
        "支付宝", "微信支付", "服务通知", "系统通知", "服务提醒", "消息通知", "官方",
    )

    private fun amountOf(raw: String): BigDecimal? = raw
        .replace(",", "")
        .toBigDecimalOrNull()
        ?.setScale(2)
        ?.takeIf { it.signum() > 0 }

    // ── 非完成语境 ───────────────────────────────────────────

    /**
     * 条件句 / 示例：句式前面 16 个字符里出现这些，说明它在举例或打比方，
     * 不是在报告一笔已发生的交易。
     */
    private val CONDITIONAL_BEFORE = Regex(
        """如果|假如|假设|例如|比如|举例|如你|万一|或许|也许|的话|示例""",
    )

    /**
     * 未来扣款 / 失败 / 撤销：整条文本出现即不算完成。
     *
     * 比 [NEGATIVE_CONTEXT] 多出失败与撤销两组，因为句式本身只说「有一笔支出」，
     * 没说它成功了——「有一笔50元的支出，扣款失败」绝不能入账。
     */
    private val NON_COMPLETED_ANYWHERE = Regex(
        """将于|将在|预计|即将|待付款|待支付|待扣款|待自动扣款|余额不足|签约|授权|""" +
            """扣款失败|支付失败|付款失败|交易失败|扣费失败|未成功|撤销|退票|冲正""",
    )

    private const val CONDITIONAL_WINDOW = 16

    /** 句式命中但语境不完成时的统一理由（解析器与测试共用，避免两处措辞漂移）。 */
    const val NON_COMPLETED_REASON =
        "命中交易句式，但处于条件句/示例/未来扣款/失败语境，不是已完成交易"

    private fun isNonCompleted(field: String, start: Int): Boolean {
        val before = field.substring((start - CONDITIONAL_WINDOW).coerceAtLeast(0), start)
        if (CONDITIONAL_BEFORE.containsMatchIn(before)) return true
        return NON_COMPLETED_ANYWHERE.containsMatchIn(field)
    }

    // ── 非完成态（自由文本路径沿用） ────────────────────────────

    /**
     * 非完成态：签约/授权/未来扣款/失败。这些词出现在金额的完成语境（前文窗口）里时，
     * 这个金额不得确认为已完成交易——宁可进不了账，也不能把「将于自动扣款」记成消费。
     */
    private val NEGATIVE_CONTEXT =
        Regex("""将于|将在|预计|即将|待自动扣款|待扣款|待付款|扣款失败|支付失败|付款失败|余额不足|签约|授权""")

    /** 金额前面是否是非完成态语境（与通用判定共用 [TransactionPatterns.contextBefore] 的前文窗口）。 */
    fun negativeBefore(text: String, start: Int): Boolean =
        NEGATIVE_CONTEXT.containsMatchIn(TransactionPatterns.contextBefore(text, start))

    /** 文本是否属于免密/自动扣款家族（trace 的 UNSUPPORTED_TEMPLATE 信号用）。 */
    fun looksLikeAutoPayFamily(text: String): Boolean =
        text.contains("免密") || text.contains("自动扣款")
}
