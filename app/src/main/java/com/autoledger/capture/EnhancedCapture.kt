package com.autoledger.capture

import com.autoledger.data.local.PendingTransactionEntity
import com.autoledger.data.model.TransactionType
import com.autoledger.notification.PaymentSignal
import com.autoledger.util.MoneyParser
import java.math.BigDecimal

/**
 * 增强识别的统一事件模型：无障碍只是**另一个采集来源**，产出与通知采集同构的事件，
 * 由关联层补全既有待确认项——绝不直接入账，也绝不再生成一笔独立新账。
 */
data class CapturedFinancialEvent(
    val sourcePackage: String,
    val captureMethod: CaptureMethod,
    /** 例如 "TRANSFER"。第一版只支持转账详情页。 */
    val eventType: String,
    val amount: BigDecimal?,
    val counterparty: String?,
    val occurredAt: Long,
    val rawText: String,
    /**
     * 这笔事件的方向。关联时要与账单的方向一致——支付结果页读到的是支出，
     * 把它补到一笔同额收入上就是错账。默认支出，因为增强识别当前只读付款页。
     */
    val transactionType: TransactionType = TransactionType.EXPENSE,
)

enum class CaptureMethod { NOTIFICATION, ACCESSIBILITY, MANUAL }

/**
 * 无障碍采集用的最小文本树抽象。真实 [android.view.accessibility.AccessibilityNodeInfo]
 * 树在服务层包一层转成它；解析与关联逻辑只依赖这个接口，就能在 JVM 上用合成树做单测。
 *
 * 除 [text] 外的字段都有默认值：**微信大量金额不在 `text` 里**，而在自定义控件的
 * `contentDescription` 上——只读 `text` 是「读得到收款人、读不到金额」最常见的原因。
 * 其余字段不参与解析，只用于失败时的 Debug 转储，所以默认为空。
 */
interface TextNode {
    val text: String?
    val contentDescription: String?
        get() = null
    val className: String?
        get() = null
    val viewIdResourceName: String?
        get() = null
    val boundsInScreen: String?
        get() = null
    val children: List<TextNode>
}

/**
 * 一个节点的可转储快照。只在 Debug 构建里生成，见 EnhancedCaptureService。
 */
data class NodeSnapshot(
    val text: String?,
    val contentDescription: String?,
    val className: String?,
    val viewIdResourceName: String?,
    val boundsInScreen: String?,
    val nodeId: Int = -1,
    val parentId: Int = -1,
)

/**
 * 微信转账详情页提取器（只读）。
 *
 * 三件事：**读全树**（`text` 与 `contentDescription` 都算）、**按上下文评分挑金额**
 * （见 [MoneyParser]）、以及读出页面上**显式标注**的交易时间。不做任何点击、聚焦、截屏；
 * 挑不出唯一金额就返回 null——增强识别的失败模式是「补全不了」，不是「猜一个金额」。
 *
 * 金额有两条形态路径：带货币符号的（`¥100.00`）走 [MoneyParser]，
 * 详情页常见的**无货币符号**写法（`-12.00`）走 [PageAmounts]。
 * 少了后一条，转账详情页上那种「没有 ¥ 的金额」就永远补不上——
 * 这正是「备用转账路径读不出 -12.00」那个缺陷。
 */
class WeChatTransferExtractor {

    data class ExtractedTransfer(
        val amount: BigDecimal,
        val rawText: String,
        /** 页面上显式标注的交易时间；没有标注就是 null（**不拿读取时刻冒充**）。 */
        val occurredAt: Long? = null,
        /** 页面明确写出的转账对象；没有可靠标签时保持为空。 */
        val counterparty: String? = null,
        /** 转账单号。有它时反复打开同一页可以稳定去重。 */
        val orderId: String? = null,
        /** 失败、处理中页面只用于诊断，绝不能生成待确认账单。 */
        val status: PageStatus = PageStatus.COMPLETED,
    )

    fun extract(root: TextNode): ExtractedTransfer? {
        val text = readableText(root)
        if (text.isEmpty()) return null
        // `转账时间 / 转账单号` 只是个人扫码付款页的字段标签。必须有真正的转账语义，
        // 才允许进入本提取器，否则会把二维码消费重新误分成转账。
        if (!TRANSFER_PAGE.containsMatchIn(text)) return null
        val status = when {
            TRANSFER_FAILED.containsMatchIn(text) -> PageStatus.FAILED
            TRANSFER_PENDING.containsMatchIn(text) -> PageStatus.PENDING
            TRANSFER_COMPLETED.containsMatchIn(text) -> PageStatus.COMPLETED
            // 旧版仅凭“转账金额”页面就能给已有待确认项补金额。保留这项能力，但把状态
            // 标成待确认：它可以补通知已经证明存在的转账，不能独立生成一条页面补记。
            else -> PageStatus.PENDING
        }
        val amount = MoneyParser.uniqueAmount(text) ?: bareAmount(text) ?: return null
        return ExtractedTransfer(
            amount = amount.abs(),
            rawText = text,
            occurredAt = LabelledPageTime.parse(text),
            counterparty = counterparty(text),
            orderId = TRANSFER_ORDER.find(text)?.groupValues?.get(1),
            status = status,
        )
    }

    /** 转成页面证据，复用支付页已有的补记、幂等与数据库流程。 */
    fun asPageEvidence(extracted: ExtractedTransfer): PaymentPageEvidence = PaymentPageEvidence(
        amount = extracted.amount,
        merchant = extracted.counterparty,
        rawText = extracted.rawText,
        paymentTimeHint = extracted.occurredAt,
        status = extracted.status,
        orderId = extracted.orderId,
        transactionType = TransactionType.TRANSFER,
    )

    private fun counterparty(text: String): String? = TRANSFER_COUNTERPARTY.find(text)
        ?.groupValues?.get(1)
        ?.trim()
        ?.takeIf { it.length in 2..24 }

    /**
     * 无货币符号的金额**只在转账语境里**认。
     *
     * 这里比支付详情页更严一档：那条路已经有「完成态短语 + 页面类型」两道闸，
     * 这条路的调用方拿到金额后只会去补一笔**已经存在的**转账待确认。
     * 即便如此也不能无条件认——页面上任何一个小数都会变成候选，所以要求页面
     * 至少有一处完成态短语或转账语义。
     */
    private fun bareAmount(text: String): BigDecimal? {
        if (!PaymentSignal.hasStrongSignal(text) && !TRANSFER_CONTEXT.containsMatchIn(text)) return null
        return PageAmounts.bareSigned(text)
    }

    /**
     * 节点树的顺序快照，供 Debug 转储回答「这一页到底有哪些可读内容」。
     *
     * 上限 [limit] 是防爆：微信详情页节点可能上千，日志表不能被一次转储塞满。
     */
    fun snapshot(root: TextNode, limit: Int = DEFAULT_SNAPSHOT_LIMIT): List<NodeSnapshot> {
        val out = mutableListOf<NodeSnapshot>()
        fun walk(node: TextNode, depth: Int, parentId: Int) {
            if (out.size >= limit || depth > MAX_DEPTH) return
            val nodeId = out.size
            out += NodeSnapshot(
                text = node.text?.trim().takeIf { !it.isNullOrEmpty() },
                contentDescription = node.contentDescription?.trim().takeIf { !it.isNullOrEmpty() },
                className = node.className,
                viewIdResourceName = node.viewIdResourceName,
                boundsInScreen = node.boundsInScreen,
                nodeId = nodeId,
                parentId = parentId,
            )
            node.children.forEach { walk(it, depth + 1, nodeId) }
        }
        walk(root, 0, -1)
        return out
    }

    /** 深度优先收集所有可读文本，`text` 与 `contentDescription` 一视同仁。 */
    private fun readableText(root: TextNode): String {
        val out = StringBuilder()
        fun walk(node: TextNode, depth: Int) {
            if (depth > MAX_DEPTH || out.length > MAX_TEXT) return
            node.text?.let { if (it.isNotBlank()) out.append(it).append(' ') }
            node.contentDescription?.let { if (it.isNotBlank()) out.append(it).append(' ') }
            node.children.forEach { walk(it, depth + 1) }
        }
        walk(root, 0)
        return out.toString()
    }

    companion object {
        /** 防御性上限：真实微信页面不该有这么深，触到就说明树结构和预期不符。 */
        internal const val MAX_DEPTH = 40
        internal const val MAX_TEXT = 8_000
        internal const val DEFAULT_SNAPSHOT_LIMIT = 200

        /** 转账语境：没有货币符号的金额必须落在这类页面上才认。 */
        private val TRANSFER_CONTEXT = Regex("""转账|收款|待收款|已收款|已被接收|退还""")

        /** 真正的转账描述；明确排除个人扫码付款页里的字段标签。 */
        private val TRANSFER_PAGE =
            Regex("""转账(?!时间|单号|记录|说明|凭证)|微信转账|转给|已被接收|对方已收钱""")

        private val TRANSFER_COMPLETED =
            Regex("""已被接收|对方已收钱|已收款|转账成功|已转账|转账完成|已到账""")
        private val TRANSFER_FAILED =
            Regex("""转账失败|已退还|已退回|对方已退还|已过期|已撤回""")
        private val TRANSFER_PENDING =
            Regex("""待收款|待对方接收|转账中|处理中""")

        private val TRANSFER_COUNTERPARTY = Regex(
            """(?:转账给|转给|收款方|对方)\s*[:：]?\s*([^\s，。,、；;¥￥\d]{2,24})""",
        )
        private val TRANSFER_ORDER =
            Regex("""(?:转账单号|交易单号)\s*[:：]?\s*([A-Za-z0-9\-]{6,})""")
    }
}

/**
 * 增强事件与既有待确认项的合流。
 *
 * 命中条件（**全部满足**，宁缺勿错）：
 * 1. 待确认项是 TRANSFER 且金额还是 null（标准模式已经把它放进了待确认）；
 * 2. 来源一致（都在 com.tencent.mm）；
 * 3. 时间接近：待确认发生时间距事件时间不超过 [windowMillis]；
 * 4. 对象一致（联系人名可靠时才算强证据）**或**待确认对象为空时接受最近一条。
 *
 * 第一版合流后**仍然留在待确认**：增强读到的金额只补全字段，由用户一键确认——
 * 无障碍识别结果不能第一次就当绝对事实（PROJECT_CONTEXT 诚实性原则）。
 */
object TransferCompletionCorrelator {

    data class Match(val pendingId: Long, val amount: BigDecimal)

    fun match(
        event: CapturedFinancialEvent,
        pending: List<PendingTransactionEntity>,
        windowMillis: Long = DEFAULT_WINDOW_MILLIS,
    ): Match? {
        if (event.amount == null) return null
        val candidates = pending.filter {
            it.transactionType == TransactionType.TRANSFER &&
                it.amount == null &&
                it.sourcePackage == event.sourcePackage &&
                kotlin.math.abs(it.occurredAt - event.occurredAt) <= windowMillis
        }
        if (candidates.isEmpty()) return null
        // 页面有对象时优先唯一同名候选；通知本身常常没有对象名，所以没有同名候选时，
        // 只允许匹配唯一的“对象为空”通知。对象明确但不同的人绝不作为回退。
        // 页面没有对象时同样必须只剩唯一候选。旧逻辑直接挑最近一笔会把金额补错。
        val chosen = if (event.counterparty != null) {
            val exact = candidates.filter { it.merchant == event.counterparty }
            when {
                exact.size == 1 -> exact.single()
                exact.isNotEmpty() -> null
                else -> candidates.filter { it.merchant.isNullOrBlank() }.singleOrNull()
            }
        } else {
            candidates.singleOrNull()
        } ?: return null
        return Match(chosen.id, event.amount)
    }

    const val DEFAULT_WINDOW_MILLIS: Long = 30L * 60_000L
}
