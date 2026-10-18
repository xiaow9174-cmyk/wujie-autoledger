package com.autoledger.capture

import com.autoledger.data.model.TransactionType
import com.autoledger.notification.PaymentSignal
import com.autoledger.util.MoneyParser
import java.math.BigDecimal

/**
 * 微信**支付详情页 / 支付结果页**的提取器（只读）。
 *
 * ## 为什么需要它
 *
 * 微信支付通知里**没有商户名**（2026-09-22/24 真机样本确认，扫商户码付款也没有）。
 * 现有的 [WeChatTransferExtractor] 只处理**转账详情页**，普通支付页读不到，
 * 所以每笔微信支出都只能靠「金额 + 时段」分类——这正是「遇见小面」无法变成餐饮的原因。
 *
 * ## 页面类型先判定，再谈认不认得（2026-10-02 修正）
 *
 * 旧实现用一条 `转账|红包|收钱` 的正则**整页拒绝**。真机样本证明那是错的：
 * **个人扫码付款的交易详情页**上写着「转账时间」与「转账单号」两个**字段标签**，
 * 于是这一页永远被当成转账页丢掉（`samples/2026-10-02-wechat-qr-payment-detail.txt`）。
 *
 * 现在先判 [WeChatPageKind]，只有**支出形态**的页面才继续：
 *
 * | 页面类型 | 判据 | 处理 |
 * |---|---|---|
 * | 二维码付款 | 扫二维码付款 / 扫码付款 / 二维码付款 | 认 |
 * | 商户支付 | 有完成态短语且没有别的类型标记 | 认 |
 * | 转账 | 转账 / 转账金额 / 转账给（**不含「转账时间」「转账单号」**） | 交给转账路径 |
 * | 红包 | 红包 / 已存入零钱 | 不认 |
 * | 退款 | 退款 | 不认 |
 * | 收款 | 收款成功 / 已收款 | 不认 |
 *
 * 「转账时间」里的「转账」是**字段名**，不是页面性质。判据写成
 * `转账(?!时间|单号|记录|说明)`：看一眼后面跟的是什么词，而不是看到「转账」两个字就拒绝。
 * 退款与收款必须单独挡住——`退款成功` 就在完成态词表里，不挡就会被记成一笔支出。
 *
 * ## 三道前置闸（缺一不可）
 *
 * 1. **页面必须出现完成态支付短语**（支付成功 / 已支付 / 付款成功…）。
 *    聊天记录、公众号文章、商品详情页里都没有这种短语。
 * 2. **页面必须能读出一个唯一金额**。多个金额时 [MoneyParser] 会返回 `Ambiguous`，
 *    这里直接放弃——不知道哪一个是本笔金额，补上去就是错的。
 * 3. **页面类型必须是支出形态**（见上表）。
 *
 * ## 金额：带货币符号的与不带货币符号的都要认
 *
 * `¥12.00` 走 [MoneyParser]；详情页常写 `-12.00`（没有 ¥），走 [bareSignedAmount]，
 * 依然排除单号、尾号、余额、日期与时间戳。**符号只用来确认方向，不并入金额**——
 * [PaymentPageEvidence.amount] 恒为正数。
 *
 * ## 商户按证据强弱提（五档，见 [merchantFrom]）
 *
 * 关键是**不再要求「整页只有一个像名字的行」**——那等于放弃了真实结果页，
 * 上面还有商品名、门店名、支付方式、界面按钮。改成按证据分档：
 * 付款描述里的收款对象 → 显式标签 → 标签与值的相邻关系 → 结构化合并（品牌 + 门店）→
 * 唯一的弱候选。**档内出现两个互相矛盾的候选就放弃**，绝不挑一个。
 *
 * 同时明确排除**永远不是商户**的东西：`收款方备注` 的值（`二维码收款`）、
 * 支付渠道（`零钱` / `零钱通` / `银行卡`）、字段标签本身（`转账时间` / `转账单号`）、
 * 页脚与界面文案（`本服务由财付通提供` / `主页` / `留言`）、手机号与包名。
 *
 * ## 诚实边界
 *
 * **真机节点树未验证。** 正确性依赖真实微信页面的文本布局与节点结构，
 * 而 `samples/` 里的那一页只有截图转录。保守到「认不出就不补」是有意的：
 * 失败模式只是「商户还是空」，而现有链路没有它也能正常工作。
 */
class WeChatPaymentResultExtractor {

    fun extract(root: TextNode): PaymentPageEvidence? {
        val lines = PageTextLines.read(root)
        if (lines.isEmpty()) return null
        val text = lines.joinToString(" ") { it.text }

        val status = statusOf(text)
        // 完成态短语是「这是一次已完成支付」的主证据；失败 / 待付款字样单独也成立——
        // 它们让提取器**认出这一页**，从而由调用方记一条「不是完成状态」的诊断，
        // 而不是让这一页静默消失。真正补字段与生成补记仍然只认 [PageStatus.COMPLETED]。
        if (status == PageStatus.COMPLETED && !PaymentSignal.hasStrongSignal(text)) return null
        if (PaymentSignal.looksLikeNoise(text)) return null
        // 页面类型闸：只有支出形态的页面继续。这里不再「看到转账两个字就拒绝」。
        if (pageKindOf(text) !in EXPENSE_KINDS) return null

        val amount = chooseAmount(text) ?: return null
        val value = amount.first.abs()

        return PaymentPageEvidence(
            amount = value,
            merchant = merchantFrom(lines, value),
            merchantDiagnostic = MerchantFieldReader.describe(MerchantFieldReader.read(lines) {
                isPlausibleName(it, value, explicit = true)
            }),
            rawText = text,
            paymentTimeHint = LabelledPageTime.parse(text),
            status = status,
            orderId = orderId(text),
            amountFromSignedDecimal = amount.second,
            // 走到这里页面类型一定是支出形态（见上面的闸门），所以方向就是支出。
            // 负号是**佐证**不是依据——「看到任意负数就记一笔支出」在类型闸门那一层就被挡住了。
            transactionType = TransactionType.EXPENSE,
        )
    }

    /**
     * 挑本笔金额。返回 `金额 to 是否来自无符号小数`；挑不出唯一可信的那个就返回 null。
     *
     * ## 为什么不能直接采用「唯一带货币符号的金额」
     *
     * 真机样本上的主金额是 `-12.00`（**没有** `¥`），而页面上的「优惠 ¥2.00」带着 `¥`。
     * 「有没有货币符号」这个与字段含义无关的特征一旦赢了，就会把优惠金额记成本笔金额——
     * 支付宝那边的 43.00/5.00 就是同一个缺陷，这里是它在微信侧的对应形态。
     *
     * ## 选择顺序
     *
     * 1. 唯一且**没有被标成「这不是本笔金额」**（优惠 / 立减 / 余额 / 原价…）的货币金额；
     * 2. 唯一形态的**无符号**小数（`-12.00`）——它只在已过完成态闸门与页面类型闸门之后才被考虑；
     * 3. 都不成立就放弃：**读错金额比读不出金额糟得多**。
     */
    private fun chooseAmount(text: String): Pair<BigDecimal, Boolean>? {
        val scan = MoneyParser.scan(text)
        if (scan is MoneyParser.Scan.Unique && !isNotTheAmount(text, scan.candidate.start)) {
            return scan.candidate.amount to false
        }
        PageAmounts.bareSigned(text)?.let { return it.abs() to true }
        // 唯一那个货币金额被标成优惠 / 余额：它不可能是本笔金额，而页面上又没有别的候选。
        return null
    }

    /** 候选金额**紧前面**有没有「这不是本笔金额」的标签（优惠、立减、余额、原价…）。 */
    private fun isNotTheAmount(text: String, start: Int): Boolean {
        val before = text.substring((start - NOT_THE_AMOUNT_WINDOW).coerceAtLeast(0), start)
        return NOT_THE_AMOUNT.containsMatchIn(before)
    }

    /** 页面上全部可读文本（`text` 与 `contentDescription`），诊断与「是不是支付页」判断用。 */
    fun readableText(root: TextNode): String = PageTextLines.read(root).joinToString(" ") { it.text }

    /**
     * 页面类型。真机样本决定的那几条判据都在这里，**顺序有意义**：
     * 红包 / 退款 / 收款必须先判——它们各自的完成态短语（`退款成功`、`收款成功`）
     * 与「支付成功」在同一个词表里，晚判就会被当成普通支付页。
     */
    internal fun pageKindOf(text: String): WeChatPageKind = when {
        RED_PACKET_PAGE.containsMatchIn(text) -> WeChatPageKind.RED_PACKET
        REFUND_PAGE.containsMatchIn(text) -> WeChatPageKind.REFUND
        RECEIPT_PAGE.containsMatchIn(text) -> WeChatPageKind.RECEIPT
        TRANSFER_PAGE.containsMatchIn(text) -> WeChatPageKind.TRANSFER
        QR_PAYMENT_PAGE.containsMatchIn(text) -> WeChatPageKind.QR_PAYMENT
        // 没有任何类型标记：由完成态短语把它认定为普通的商户支付页。
        else -> WeChatPageKind.MERCHANT_PAYMENT
    }

    /**
     * 详情页上的带符号金额（`-36.80` / `36.80`），**形态唯一**时才返回。
     *
     * 判定本身在 [PageAmounts]：转账详情页与支付详情页都要读同一种写法，
     * 两份判定迟早会漂移。这里保留入口是为了让「这一层读得出来什么」有个明确的落点。
     */
    internal fun bareSignedAmount(text: String): BigDecimal? = PageAmounts.bareSigned(text)

    /** 支付状态：有失败/待付款字样就不是完成态。 */
    private fun statusOf(text: String): PageStatus = when {
        PAGE_FAILED.containsMatchIn(text) -> PageStatus.FAILED
        PAGE_PENDING.containsMatchIn(text) -> PageStatus.PENDING
        else -> PageStatus.COMPLETED
    }

    /**
     * 显式标注的交易单号。
     *
     * `转账单号` 也在表里：个人扫码付款的交易详情页用的正是这个标签，
     * 而它的值（32 位数字）与「商户订单号」是同一个位置上的不同字段，混用会让页身份认错。
     */
    private fun orderId(text: String): String? = ORDER_LABEL
        .find(text)
        ?.groupValues?.get(1)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    /**
     * 按证据强弱挑商户，取**第一档恰好只有一个候选**的结果。
     *
     * 档内出现多个候选时返回 null 而不是继续往下降：更弱的档只会更不可靠，
     * 用弱候选去否定「页面里有两个名字」这个事实，等于把冲突藏起来。
     */
    private fun merchantFrom(lines: List<PageLine>, amount: BigDecimal): String? {
        when (val field = MerchantFieldReader.read(lines) { isPlausibleName(it, amount, explicit = true) }) {
            is MerchantFieldReader.Result.Found -> return field.value
            is MerchantFieldReader.Result.Conflict -> return null
            MerchantFieldReader.Result.Rejected -> return null
            MerchantFieldReader.Result.Missing -> Unit
        }
        val tiers = listOf(
            payeeInPaymentDescription(lines, amount),
            labelledInOneLine(lines, amount),
            labelThenValue(lines, amount),
            structurallyJoined(lines, amount),
            lines.map { it.text }.filter { isPlausibleName(it, amount) }.distinct(),
        )
        tiers.forEach { tier ->
            if (tier.size > 1) return null
            tier.singleOrNull()?.let { return it }
        }
        return null
    }

    /**
     * 付款描述里的收款对象——`扫二维码付款-给收款人甲`。
     *
     * 真机证据：个人扫码付款详情页**没有**「商户」「收款方」这类字段标签，
     * 收款对象只出现在描述行里。这是这一页最强的商户证据，所以排在最前。
     *
     * 取值用的是**放宽一档**的名字检查：`给` 后面那一段不能因为「以标签词开头」被否掉
     * （`收款人甲` 正好以 `收款人` 开头），但仍要求它**不是标签本身**——
     * 否则截断成 `…-给收款人` 的写法会把一个字段名当成人名补进账单。
     */
    private fun payeeInPaymentDescription(lines: List<PageLine>, amount: BigDecimal): List<String> =
        lines.mapNotNull { line ->
            PAYEE_IN_DESCRIPTION.find(line.text)
                ?.groupValues?.get(1)
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it !in LABEL_WORDS && isPlausibleName(it, amount, rejectLabelPrefix = false) }
        }.distinct()

    /** 档 1：值就写在标签同行——`商户：遇见小面`、`付款给：遇见小面`。 */
    private fun labelledInOneLine(lines: List<PageLine>, amount: BigDecimal): List<String> {
        // 先抽值再校验，而不是先按「整行像不像名字」筛：
        // `收款方：遇见小面` 整行里带着标签词，按行筛会把它连同值一起丢掉。
        return lines.mapNotNull { line ->
            LABEL_INLINE.find(line.text)
                ?.groupValues?.get(1)
                ?.trim()
                ?.takeIf { it.isNotEmpty() && isPlausibleName(it, amount) }
        }.distinct()
    }

    /**
     * 档 2：标签单独一行，值在**它的子节点或下一个兄弟节点**上——结果页常见的两行布局。
     *
     * 只找紧邻的那一个（子节点优先于兄弟节点）：隔了几行还能撞上名字，说明这段结构
     * 表达的不是「标签 → 值」，那就交给更弱的档去判断。
     */
    private fun labelThenValue(lines: List<PageLine>, amount: BigDecimal): List<String> {
        return lines.mapIndexedNotNull { index, line ->
            if (!isLabelOnly(line.text)) return@mapIndexedNotNull null
            val child = lines.getOrNull(index + 1)?.takeIf { it.parent == line.nodeId }
            val sibling = lines.getOrNull(index + 1)?.takeIf { it.parent == line.parent }
            val value = child ?: sibling ?: return@mapIndexedNotNull null
            value.text.takeIf { isPlausibleName(it, amount) }
        }.distinct()
    }

    /**
     * 档 3：结构化合并。
     *
     * 真实店名经常被拆成「品牌」+「门店」两段（`遇见小面` + `天河分店`），两段都在页面上，
     * 只因是两个文本节点就被整条放弃，等于让一个本来能补的商户永远补不上。
     *
     * 合并必须有结构证据：两段**紧邻且同父**（或后者是前者的子节点），而且后一段确实像
     * 门店后缀。缺任何一条都不拼——「两个像名字的行」本身不是拼的理由。
     */
    private fun structurallyJoined(lines: List<PageLine>, amount: BigDecimal): List<String> {
        val joined = mutableListOf<String>()
        lines.forEachIndexed { index, line ->
            if (!isPlausibleName(line.text, amount)) return@forEachIndexed
            val next = lines.getOrNull(index + 1) ?: return@forEachIndexed
            val adjacent = next.parent == line.parent || next.parent == line.nodeId
            if (!adjacent || !isBranchFragment(next.text)) return@forEachIndexed
            val combined = line.text + next.text
            if (combined.length <= MAX_MERCHANT) joined += combined
        }
        return joined.distinct()
    }

    /** 像门店后缀：`天河分店`、`正佳广场店`、`体育西路店`——短，且以门店词收尾。 */
    private fun isBranchFragment(value: String): Boolean {
        val text = value.trim()
        if (text.length !in 2..MAX_BRANCH) return false
        if (!BRANCH_SUFFIX.containsMatchIn(text)) return false
        return UI_LABELS.none { text.contains(it) } && PROMO.none { text.contains(it) }
    }

    /**
     * 一行文本能不能当作商户名。
     *
     * **允许数字与括号**：`7-11便利店`、`麦当劳(正佳广场店)`、`星巴克-天河城店` 都是真实写法，
     * 一律排除等于把带门店编号的连锁店全部丢掉。但纯数字串、日期、时间、金额、单号依然排除——
     * 它们才是「页面上的数字被当成名字」的真正来源。
     *
     * @param rejectLabelPrefix 是否把「以标签词开头」的行算作不是名字。整行扫描时必须为 true
     *   （`商户 遇见小面` 这种行既取不出值也不该整行进商户位）；从描述里**已经取出的值**
     *   必须为 false，否则 `收款人甲` 会因为以 `收款人` 开头被误杀。
     */
    private fun isPlausibleName(
        value: String,
        amount: BigDecimal,
        rejectLabelPrefix: Boolean = true,
        explicit: Boolean = false,
    ): Boolean {
        val text = value.trim()
        if (text.length !in 2..(if (explicit) 100 else MAX_MERCHANT)) return false
        if (!HAS_WORD.containsMatchIn(text)) return false
        if (text.contains(amount.toPlainString())) return false
        if (DATE_LIKE.containsMatchIn(text)) return false
        if (TIME_LIKE.containsMatchIn(text)) return false
        if (MONEY_LIKE.matches(text)) return false
        if (ORDER_LIKE.containsMatchIn(text)) return false
        if (LONG_DIGITS.containsMatchIn(text)) return false
        // 包名不是商户名。真机上「平台包名」曾经被当成过商户候选。
        if (PACKAGE_LIKE.matches(text)) return false
        if (UI_LABELS.any { text == it || (!explicit && text.contains(it)) }) return false
        if (text in EXACT_LABELS) return false
        // 付款描述本身（`扫二维码付款-给收款人甲`）不是商户名：值由档 0 取出来，
        // 取不出来就说明那段文字不可信，不能退而把整行当名字。
        if (PAYMENT_DESCRIPTION.containsMatchIn(text)) return false
        if (PROMO.any { text.contains(it) }) return false
        // 以标签开头的行由前两档负责把「值」取出来；放到这里当候选只会把标签本身
        // 一起当成商户名（`商户 遇见小面`）。
        if (rejectLabelPrefix && LABEL_WORDS.any { text.startsWith(it) }) return false
        return true
    }

    private fun isLabelOnly(value: String): Boolean = LABELS.any { value.trim() == it }

    companion object {
        internal const val MAX_MERCHANT = 24
        internal const val MAX_BRANCH = 10

        /**
         * 只有**支出形态**的页面才由本提取器处理。
         *
         * 转账 / 红包 / 退款 / 收款各有各的通道：把它们当成购物支出是双向错账
         * （退款变支出、收款变消费）。没有类型标记时按普通商户支付页处理。
         */
        private val EXPENSE_KINDS = setOf(WeChatPageKind.QR_PAYMENT, WeChatPageKind.MERCHANT_PAYMENT)

        /**
         * 转账页面标记。
         *
         * `转账(?!时间|单号|记录|说明)` 是关键：个人扫码付款的交易详情页上有「转账时间」
         * 与「转账单号」这两个**字段标签**，旧写法看到「转账」就整页拒绝，
         * 于是这一页从来没被认出来过。这里只看「转账」后面跟的是什么词。
         */
        private val TRANSFER_PAGE = Regex("""转账(?!时间|单号|记录|说明|凭证)|红包|收钱|已存入零钱""")

        /** 红包页面。与 [TRANSFER_PAGE] 有重叠是刻意的：两条路都不处理它。 */
        private val RED_PACKET_PAGE = Regex("""红包|已存入零钱""")

        /**
         * 已经发生的退款。不能只搜「退款」两个字：正常付款页会有“申请退款”“扫码退款”等
         * 服务入口，那些说明不改变当前交易仍是支付成功的事实。
         */
        private val REFUND_PAGE = Regex(
            """退款成功|退款到账|已退款|已退回|退回零钱|退款金额|当前状态\s*[:：]?\s*退款""",
        )

        /** 收款（别人付给我）。`收款方` / `收款方备注` 是字段标签，**不算**收款页。 */
        private val RECEIPT_PAGE = Regex("""收款成功|成功收款|收款到账|已收款|已收到款""")

        /** 二维码付款页面标记。刻意不含 `二维码收款`——那是「收款方备注」的值。 */
        private val QR_PAYMENT_PAGE =
            Regex("""扫二维码付款|扫码付款|二维码付款|扫二维码收款|扫码收款""")

        /** 付款描述：`扫二维码付款-给收款人甲`。档 0 从它里面取收款对象。 */
        private val PAYEE_IN_DESCRIPTION =
            Regex("""(?:付款|收款|转账)\s*[-－—~～]\s*给\s*(\S{2,23})$""")

        /** 描述行本身（不去管有没有取值）：用于把整行排除在商户候选之外。 */
        private val PAYMENT_DESCRIPTION = Regex("""(?:付款|收款|转账)\s*[-－—~～]\s*给""")

        /**
         * 带符号的小数金额由 [PageAmounts] 判定（与转账详情页同源），这里不再重复一份正则。
         */

        /**
         * 「这个数**不是**本笔金额」的标签。
         *
         * 真机样本上主金额 `-12.00` 没有货币符号，而「优惠 ¥2.00」带着 `¥`：
         * 不挡住优惠 / 余额 / 原价，带符号的那个就会赢。
         */
        private val NOT_THE_AMOUNT = Regex("""优惠|立减|折扣|满减|原价|余额|剩余|可用|手续费|服务费""")
        private const val NOT_THE_AMOUNT_WINDOW = 12

        /** 页面上标出的失败与待付款字样。 */
        private val PAGE_FAILED =
            Regex("""支付失败|付款失败|交易失败|扣款失败|支付不成功|支付未完成""")
        private val PAGE_PENDING =
            Regex("""待付款|待支付|支付中|付款中|待确认支付|支付超时""")

        /** 显式单号标签。`转账单号` 与「商户订单号」是不同的字段，都要能读出来。 */
        private val ORDER_LABEL =
            Regex("""(?:订单号|交易单号|商户单号|支付单号|转账单号)\s*[:：]?\s*([A-Za-z0-9\-]{6,})""")

        /** 商户标签。写成「标签 + 分隔符 + 值」这一种句式，避免把别的行吃进来。 */
        private val LABEL_INLINE =
            Regex("""^(?:商户名称|商户全称|商户|收款方|收款人|付款给|转账给|商家|对方)\s*[:：]\s*(\S.{1,23})$""")

        /** 只有标签、没有值的那些行（值是子节点或下一个兄弟节点）。 */
        private val LABELS = listOf("商户名称", "商户全称", "商户", "收款方", "收款人", "商家")

        /** 一切可能出现在商户值前面的标签词。 */
        private val LABEL_WORDS = LABELS + listOf("付款方", "付款给", "转账给", "对方")

        /** 长数字串：单号、卡号、流水号。 */
        private val LONG_DIGITS = Regex("""\d{6,}""")
        private val DATE_LIKE = Regex("""\d{4}\s*[-/年.]\s*\d{1,2}\s*[-/月.]\s*\d{1,2}\s*日?|[0-9]{1,2}\s*月\s*[0-9]{1,2}\s*日""")
        private val TIME_LIKE = Regex("""^[0-9]{1,2}\s*[:：]\s*[0-9]{2}(\s*[:：]\s*[0-9]{2})?$""")
        private val MONEY_LIKE = Regex("""^[¥￥]?\s*[0-9][0-9,]*(\.[0-9]{1,2})?\s*元?$""")
        private val ORDER_LIKE = Regex("""单号|流水号|参考号|凭证号|订单|编号|尾号|卡号""")
        private val HAS_WORD = Regex("""[一-龥A-Za-z]""")

        /** `com.tencent.mm` 这种包名不是商户名。 */
        private val PACKAGE_LIKE = Regex("""[a-z][a-z0-9_]*(\.[a-z0-9_]+)+""")

        /** 门店后缀。刻意只收「明显是门店限定词」的写法。 */
        private val BRANCH_SUFFIX = Regex("""(分店|支店|门店|分号|专卖店|旗舰店|店)$""")

        /** 页面上不可能是商户的文案。`包含即排除`——`查看账单详情` 这类会带后缀。 */
        private val UI_LABELS = listOf(
            "支付成功", "付款成功", "已支付", "交易成功", "支付完成",
            "完成", "返回", "关闭", "确定", "取消",
            "查看账单", "账单详情", "交易详情", "订单详情", "查看详情", "查看更多", "更多",
            "零钱", "零钱通", "银行卡", "余额", "支付方式", "付款方式",
            "收款方", "付款方", "商户全称", "商品", "订单", "当前状态", "支付时间", "付款时间",
            // 真机样本新增：这些都是**字段标签**或**字段的值**，不是交易对方。
            "转账时间", "转账单号", "转账金额", "收款方备注", "二维码收款",
            "交易服务", "财付通", "本服务由", "群收款",
            "微信支付", "微信安全支付", "赞赏", "小程序", "优惠", "立减", "红包", "券",
            "点击", "去查看", "领取", "活动",
        )

        /**
         * 只按**整行相等**排除的短词。
         *
         * 这些是顶部导航与按钮文案（`主页`、`留言`），单独出现说明那一行不是名字；
         * 但它们是 2 个字的普通词，用「包含」排除会把 `主页咖啡`、`留言烘焙` 这类真实店名一起丢掉。
         */
        private val EXACT_LABELS = setOf("主页", "留言", "加载中")

        /** 营销词：出现在商户位说明那一行不是商户，是推广或按钮。 */
        private val PROMO = listOf(
            "优惠", "立减", "领券", "满减", "折扣", "抽奖", "中奖", "限时", "免单", "返现", "推荐",
        )
    }
}

/**
 * 微信页面的类型。
 *
 * 存在这个枚举本身就是本轮的修复内容：「整页出现『转账』就拒绝」把一个**字段标签**
 * 当成了页面性质，而字段名与页面性质是两件事。
 */
internal enum class WeChatPageKind {
    /** 二维码付款：扫商户码 / 扫码付款给个人。 */
    QR_PAYMENT,

    /** 商户支付结果页：有完成态短语、没有别的类型标记。 */
    MERCHANT_PAYMENT,

    /** 转账详情页。 */
    TRANSFER,

    /** 红包。 */
    RED_PACKET,

    /** 退款。 */
    REFUND,

    /** 收款（别人付给我）。 */
    RECEIPT,
}
