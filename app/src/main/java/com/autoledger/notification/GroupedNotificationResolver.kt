package com.autoledger.notification

import com.autoledger.data.model.NotificationData
import com.autoledger.util.MoneyParser

/**
 * 聚合摘要的子通知枚举。
 *
 * ## 为什么需要它
 *
 * 微信 / 支付宝有时只投递一条 `[N条] 微信支付` 的摘要，真实金额藏在同组的子通知里。
 * 现有管线会把摘要剥掉 `[N条]` 前缀后当普通通知解析——**有金额时这是对的**，
 * 没金额时那条通知就整个落空，一笔真账静默消失。
 *
 * ## 三条从参考项目的教训里来的硬约束
 *
 * **一、只认 `groupKey` 相同，不做时间回退。**
 * SmartLedger 在找不到同组子通知时，会退化成「同包 5 分钟内任意子通知」。
 * 那不是补全，是**把别的交易的金额安到这笔上**——误记金额比漏账更糟：
 * 漏账用户对账时能发现，错账会被当成事实一直留着。
 * 拿不到同组证据时，这里宁可返回空。
 *
 * **二、遍历全部，不是取第一条。**
 * SmartLedger 的 `pickFrom()` 第一个命中就 `return`，`[N条]` 真聚合 N 笔时最多记 1 笔。
 * 这里把**每个**符合条件的子通知都交出去，由调用方逐个解析。
 *
 * **三、筛选条件与解析器用同一份交易证据。**
 * 旧筛选要求「整条文本必须有唯一金额」，于是「真实付款 + 多个推广金额」的子通知
 * 在**到达解析器之前**就被丢掉了——而解析器明明认得那句话
 * （`你有一笔12.70元的支出，领最高2.7元满5元提现`）。现在命中已验证交易句式的子通知一律放行。
 *
 * ## 边界
 *
 * 不猜 `N` 的语义（是未读数还是交易数——真机样本才能回答，见
 * `AUTO_BOOKKEEPING_REDESIGN.md` §16）。这里只回答「同组里有没有像支付的子通知」。
 */
object GroupedNotificationResolver {

    /** 子通知被筛掉的原因。**只用于诊断，不是产品文案。** */
    const val REJECT_NO_EVIDENCE = "没有单笔交易证据"
    const val REJECT_NOISE = "营销噪声"
    const val REJECT_LIMIT = "超过单次处理上限"

    /**
     * 这条摘要需不需要找子通知。
     *
     * 条件：像一条聚合通知（系统摘要位或 `[N条]` 文案），**而且**它自己认不出
     * **恰好一笔**交易。分三种：
     *
     * - 有唯一金额 → 不展开（旧契约，摘要本身就是那笔账）；
     * - 恰好一条已验证交易句式 → 不展开，交给解析器处理；
     * - 没有金额、没有句式、或有**多条**句式 → 展开：含多个交易或汇总金额的摘要
     *   **不能被强行当成一笔**。
     */
    fun needsChildren(summary: NotificationData): Boolean {
        if (!looksGrouped(summary)) return false
        if (MoneyParser.uniqueAmount(summary.searchableText) != null) return false
        return AlipayRules.transactions(AlipayRules.fieldsOf(summary)).size != 1
    }

    /** 一次子通知扫描的完整结果，供诊断区分「没有子通知」与「有但被筛掉」。 */
    data class ChildScan(
        /** 可交给解析器的子通知，按时间升序。 */
        val children: List<NotificationData>,
        /** 同组、同包、非摘要的子通知总数（**筛选之前**）。 */
        val siblings: Int,
        /** 被筛掉的子通知数，按 [REJECT_NO_EVIDENCE] / [REJECT_NOISE] 分类。 */
        val rejected: Map<String, Int>,
    ) {
        val rejectedCount: Int get() = rejected.values.sum()
    }

    /**
     * 同组、非摘要、**带单笔交易证据**的子通知。
     *
     * 两种证据满足其一即可：
     * 1. 命中已验证交易句式（[AlipayRules]），**即便还带推广金额或推广尾文**；
     * 2. 金额唯一且不是营销噪声（微信 / 银行子通知走这条）。
     *
     * 完成态等更细的判断交给下游解析器：支付宝的完成词经常在金额**后面**
     * （真机样本「…有一笔3.50元的免密/自动扣款支付」），在这里用强信号预筛
     * 会把「有金额但完成词不在前文」的子通知整条滤掉，而摘要本身又没有金额可解析，
     * 一条真账就此无痕消失。
     */
    fun scan(
        summary: NotificationData,
        active: List<NotificationData>,
        limit: Int = MAX_CHILDREN,
    ): ChildScan {
        // 拿不到分组键就没有同组证据。此时**什么都不做**，而不是退回时间窗——
        // 「同包 5 分钟内任意通知」的回退会把别的交易的金额安到这笔上。
        val groupKey = summary.groupKey?.takeIf { it.isNotBlank() } ?: return ChildScan(emptyList(), 0, emptyMap())
        val peers = active.filter { candidate ->
            candidate.packageName == summary.packageName &&
                candidate.notificationKey != summary.notificationKey &&
                !candidate.isGroupSummary &&
                candidate.groupKey == groupKey
        }

        val rejected = mutableMapOf<String, Int>()
        val kept = mutableListOf<NotificationData>()
        peers.sortedBy { it.postTime }.forEach { peer ->
            if (kept.size >= limit) {
                // 触到上限说明分组键选错了。这里如实记数，不让诊断里的加法对不上。
                rejected.merge(REJECT_LIMIT, 1, Int::plus)
                return@forEach
            }
            val text = peer.searchableText
            when {
                AlipayRules.transactions(AlipayRules.fieldsOf(peer)).isNotEmpty() ->
                    kept += peer
                MoneyParser.uniqueAmount(text) != null && !PaymentSignal.looksLikeNoise(text) ->
                    kept += peer
                MoneyParser.uniqueAmount(text) == null ->
                    rejected.merge(REJECT_NO_EVIDENCE, 1, Int::plus)
                else ->
                    rejected.merge(REJECT_NOISE, 1, Int::plus)
            }
        }
        return ChildScan(kept, peers.size, rejected)
    }

    /** 只要可解析的子通知（[scan] 的子集，给老调用点与测试用）。 */
    fun paymentChildren(
        summary: NotificationData,
        active: List<NotificationData>,
        limit: Int = MAX_CHILDREN,
    ): List<NotificationData> = scan(summary, active, limit).children

    /**
     * 像不像一条聚合通知。
     *
     * 两个来源：系统的 `FLAG_GROUP_SUMMARY`（强证据），以及正文里的 `[N条]` 文案（弱证据）。
     * 只取其一即可——两种写法都真实存在，而**这个判定的代价很低**：
     * 判错只是多查一次 `activeNotifications`，真正的筛选在 [scan] 里。
     */
    fun looksGrouped(data: NotificationData): Boolean =
        data.isGroupSummary || GROUP_HINT.containsMatchIn(data.searchableText)

    /** `[N条]` / `［N条］` / `【N条】` / `(N条)` / 裸 `N条微信支付`。 */
    private val GROUP_HINT = Regex("""[\[［【(（]\s*\d+\s*条|(?<!\d)\d+\s*条(?=\s*(?:微信支付|支付宝|已支付|付款|收款))""")

    /**
     * 单次最多处理多少条子通知。
     *
     * 防御性上限：正常聚合不会有这么多。触到它说明分组键选错了（比如把整个会话的所有通知
     * 都算成一组），继续处理只会产生一堆错账。
     */
    const val MAX_CHILDREN = 20
}
