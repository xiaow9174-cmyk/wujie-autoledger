package com.autoledger.ui.pending

import com.autoledger.data.local.PendingTransactionEntity
import com.autoledger.data.model.NotificationData
import com.autoledger.data.model.TransactionType
import com.autoledger.notification.NotificationNormalizer
import com.autoledger.notification.ParseResult
import com.autoledger.notification.ParserRegistry
import java.math.BigDecimal

/**
 * 「重新识别」的结果分组。标签直接显示给用户，四组的后续动作各不相同：
 * 只有 [CAN_BOOK] 能入账，只有 [SHOULD_IGNORE] 能一键忽略，另外两组只能继续人工判断。
 */
enum class RecheckGroup(val label: String) {
    /** 当前解析器读出了金额与方向，可以补成一笔正式账单。 */
    CAN_BOOK("可补全为账单"),

    /** 推广、历史汇总、未支持文本——这条通知本来就不该记账。 */
    SHOULD_IGNORE("识别为应忽略的广告/汇总"),

    /** 解析结果仍是 NeedsReview / Unknown：现在的解析器同样判不了。 */
    STILL_UNCLEAR("仍然无法判断"),

    /** 旧记录没存通知原文，没有可判的材料。**不猜。** */
    NO_RAW_TEXT("缺少原文，无法重新判断"),
}

/**
 * 一条待确认的重新识别结果。
 *
 * 全部字段都在内存里算出来，**不回写待确认行**：行上的 `reason` / `parserId` / `amount`
 * 是旧解析器与用户手工填写留下的历史，重新识别只读它们的原文，绝不改写它们。
 */
data class PendingRecheckItem(
    val pendingId: Long,
    val group: RecheckGroup,

    /** 判定理由。来自解析器（中文），缺原文时是给用户的固定说明。 */
    val reason: String,

    /** [RecheckGroup.CAN_BOOK] 时非空：重新识别出的金额与方向。 */
    val amount: BigDecimal? = null,
    val transactionType: TransactionType? = null,
    val merchant: String? = null,

    /**
     * 这行待确认**自己已经存着**的金额（增强识别补过、或用户填过）。
     *
     * 界面必须拿它与 [amount] 并排展示：识别结果不会自动替换它，
     * 只有用户在确认对话框里按下确认，识别值才成为入账金额。
     */
    val storedAmount: BigDecimal? = null,

    /**
     * **当前**解析器的标识与版本，例如 `alipay v4`。
     *
     * 与行上存的 `parserId/parserVersion`（记录生成**当时**的版本）不是一回事：
     * 旧记录写的是 `alipay v1`，而重判用的是现在装的这一版。
     * 界面要把两者都写出来，否则测试者会把「记录里的 v1」当成「装的还是旧包」。
     */
    val currentParser: String? = null,
)

/**
 * 「重新识别未处理项」：用**当前**解析器把每条待确认的原文重判一遍。
 *
 * ## 为什么要重判
 *
 * 待确认里的行可能来自早已修好的旧解析器——一条真实付款被记成「金额未读出」，
 * 一条保险广告被记成「等用户补金额的账」。解析器升级不会回头改这些行，
 * 只有用户主动要求时才重新判断。
 *
 * ## 三条边界
 *
 * - **只读**：识别不写库，重复点多少次都不产生新数据，入账与忽略仍要用户逐条确认。
 * - **只用原文**：行上的 `reason` / `parserId` / `parserVersion` 都是旧的，不参与判定。
 * - **没原文就不猜**：`rawNotificationText` 为空的行直接进 [RecheckGroup.NO_RAW_TEXT]，
 *   不拿 reason 之类的二手信息反推「大概是笔什么账」。
 */
object PendingRecheck {

    fun compute(
        rows: List<PendingTransactionEntity>,
        registry: ParserRegistry = ParserRegistry.default(),
    ): List<PendingRecheckItem> = rows.map { recheck(it, registry) }

    /** 当前注册表里负责该来源的解析器，形如 `alipay v4`；没有注册器时为 null。 */
    private fun currentParserOf(row: PendingTransactionEntity, registry: ParserRegistry): String? =
        currentParserLabel(row.sourcePackage, registry)

    /**
     * 当前解析器的标识与版本（`alipay v4`）。界面用它把「记录生成时的版本」与
     * 「现在装的这一版」摆在一起——旧记录里的 `v1` 只说明那条记录什么时候生成的。
     */
    fun currentParserLabel(
        sourcePackage: String,
        registry: ParserRegistry = defaultRegistry,
    ): String? = registry.parserFor(sourcePackage)?.let { "${it.id} v${it.version}" }

    private val defaultRegistry by lazy { ParserRegistry.default() }

    private fun recheck(row: PendingTransactionEntity, registry: ParserRegistry): PendingRecheckItem {
        if (row.rawNotificationText.isBlank()) {
            return PendingRecheckItem(
                pendingId = row.id,
                group = RecheckGroup.NO_RAW_TEXT,
                reason = "这条记录没有保存通知原文，现在的解析器无从判断；请在下方原卡片里自行确认或忽略。",
                storedAmount = row.amount,
                currentParser = currentParserOf(row, registry),
            )
        }

        val result = registry.parse(NotificationNormalizer.normalize(notificationOf(row)))
        return when (result) {
            is ParseResult.Success -> PendingRecheckItem(
                pendingId = row.id,
                group = RecheckGroup.CAN_BOOK,
                reason = result.reason,
                amount = result.amount,
                transactionType = result.transactionType,
                merchant = result.merchant,
                storedAmount = row.amount,
                currentParser = currentParserOf(row, registry),
            )
            is ParseResult.Ignore -> PendingRecheckItem(
                pendingId = row.id,
                group = RecheckGroup.SHOULD_IGNORE,
                reason = result.reason,
                storedAmount = row.amount,
                currentParser = currentParserOf(row, registry),
            )
            // 判不了的两种都归「仍然无法判断」：对用户来说区别只是「解析器还没写规则」
            // 与「规则写了但这条不够格」，后续动作完全一样——继续人工判断。
            is ParseResult.NeedsReview -> PendingRecheckItem(
                pendingId = row.id,
                group = RecheckGroup.STILL_UNCLEAR,
                reason = result.reason,
                storedAmount = row.amount,
                currentParser = currentParserOf(row, registry),
            )
            is ParseResult.Unknown -> PendingRecheckItem(
                pendingId = row.id,
                group = RecheckGroup.STILL_UNCLEAR,
                reason = result.reason,
                storedAmount = row.amount,
                currentParser = currentParserOf(row, registry),
            )
        }
    }

    /**
     * 用待确认行里留下的字段还原一条通知。
     *
     * **标题不填**：待确认只存了正文，标题是当时就没落库的字段，凭空补一个等于造假。
     * 解析器面对的本来就是「可能没有标题」的通知（真机截图就看不到 title），
     * 因此无标题样本同样是已验证输入。
     */
    private fun notificationOf(row: PendingTransactionEntity): NotificationData = NotificationData(
        packageName = row.sourcePackage,
        notificationKey = row.sourceNotificationKey,
        notificationId = row.sourceNotificationId,
        postTime = row.occurredAt,
        flags = 0,
        group = null,
        groupKey = null,
        channelId = null,
        title = null,
        text = row.rawNotificationText,
        subText = null,
        bigText = null,
        summaryText = null,
        infoText = null,
        template = null,
        textLines = emptyList(),
        extras = emptyMap(),
    )
}
