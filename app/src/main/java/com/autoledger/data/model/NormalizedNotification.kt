package com.autoledger.data.model

/**
 * 归一化之后的通知，[com.autoledger.notification.NotificationNormalizer] 的产物。
 *
 * 归一化只做**表达形式**的整理，不制造业务信息：全角转半角、货币符号统一、空白压缩、
 * 去掉聚合前缀。判不判断成交易、金额是多少，都不是这一层的事。
 */
data class NormalizedNotification(
    /** 原始通知，任何被归一化改动过的内容都能在这里找回。 */
    val source: NotificationData,

    /** 归一化后的标题。 */
    val title: String?,

    /**
     * 归一化后的正文：各文本字段合并去重后的结果，已剥掉 `[N条]` 前缀。
     *
     * 前缀被剥掉是因为它是可变的显示装饰，会让「以『微信支付』开头」这类锚定匹配失效；
     * 但**被剥掉的条数没有丢**，记在 [aggregatedCount] 里。
     */
    val body: String,

    /** 未归一化、未剥离前缀的合并正文，仅用于调试与证据展示。 */
    val rawBody: String,

    /**
     * 从 `[N条]` / `［N条］` / `【N条】` / `(N条)` / 裸 `N条微信支付` 里取出的 N。
     *
     * **只记录，不解释。** N 是「微信支付」会话的未读数还是多笔交易被聚合的条数，
     * 目前没有真实样本能判定。无论哪种语义，把它存下来都是下一次真机分析的证据。
     */
    val aggregatedCount: Int?,
) {
    /** 关键词匹配用的合并文本。 */
    val searchableText: String = listOfNotNull(title, body)
        .filter { it.isNotBlank() }
        .joinToString(" ")
}
