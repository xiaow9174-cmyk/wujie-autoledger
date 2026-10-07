package com.autoledger.data.model

/**
 * 从系统通知里提取出来的原始数据，与 Android 框架 API 解耦，便于测试和后续解析。
 *
 * 所有文本字段都允许为空：不同 App、不同 Android 版本、不同通知模板提供的 extras 差别很大，
 * 在拿到真实样本之前不能假设任何字段一定存在。
 *
 * ## 字段分三类
 *
 * **业务字段**（`title` / `text` / `bigText` / `textLines` / `subText` / `summaryText` /
 * `infoText`）——解析器读它们。
 *
 * **诊断字段**（[flags] / [group] / [groupKey] / [channelId]）——解析器**不读**。
 * 它们的唯一用途是回答真机上的取证问题：这条通知是不是被系统折叠的聚合摘要？
 * 微信是否为「微信支付」单独开了通知渠道？这些答案在拿到真实样本前无从得知，
 * 所以先把证据收下来，而不是先猜一个判定规则。
 *
 * **调试字段**（[extras]）——仅本机调试可见，见 [com.autoledger.util.LogPolicy]。
 */
data class NotificationData(
    val packageName: String,
    val notificationKey: String,
    val notificationId: Int,
    val postTime: Long,

    /**
     * `Notification.flags` 原始位。
     *
     * 保留整数而不是只留几个布尔：将来发现别的位有意义时，历史样本不用重采。
     */
    val flags: Int,

    /** `Notification.group`，通知内声明的分组名。 */
    val group: String?,

    /** `StatusBarNotification.groupKey`，系统分组键。与 [group] 不一定相同。 */
    val groupKey: String?,

    /** `Notification.channelId`（API 26+）。用于判断微信是否为支付类通知单独建了渠道。 */
    val channelId: String?,

    val title: String?,
    val text: String?,
    val subText: String?,
    val bigText: String?,

    /** `Notification.EXTRA_SUMMARY_TEXT`，折叠态摘要。 */
    val summaryText: String?,

    /** `Notification.EXTRA_INFO_TEXT`。 */
    val infoText: String?,

    /** 通知模板名（`Notification.EXTRA_TEMPLATE`），用于判断通知用了哪种布局。 */
    val template: String?,
    val textLines: List<String>,

    /**
     * `Notification.tickerText`。**不在 extras 里**，得单独取。
     *
     * 少数机型 / 系统版本会把正文只放在 ticker 上（通知栏滚动那一条），
     * 只读 extras 会整条漏掉。它不是 extras 的替代品，是**多一路来源**。
     */
    val ticker: String? = null,

    /**
     * MessagingStyle 的每条消息正文。
     *
     * 微信支付这类会话式通知在部分 ROM 上以 MessagingStyle 下发，
     * 正文既不在 `EXTRA_TEXT` 也不在 `EXTRA_BIG_TEXT`，只在 `EXTRA_MESSAGES` 里。
     */
    val messages: List<String> = emptyList(),

    /** 该通知 extras 中所有可读键值对，仅用于本机调试。 */
    val extras: Map<String, String>,
) {
    /**
     * 这条通知是不是系统折叠出来的聚合摘要。
     *
     * 常量值与 `android.app.Notification.FLAG_GROUP_SUMMARY`（0x00000200）一致。
     * 这里写字面量而不是引用 Android 常量，是为了让本模型保持纯 Kotlin —— 它要能在 JVM 单测里
     * 直接构造，不需要 Robolectric。
     */
    val isGroupSummary: Boolean get() = flags and FLAG_GROUP_SUMMARY != 0

    /** 所有可见文本拼接结果，用于关键词匹配。 */
    val searchableText: String =
        (listOfNotNull(title, text, subText, bigText, summaryText, infoText, ticker) + textLines + messages)
            .joinToString(" ")

    companion object {
        /** 与 `android.app.Notification.FLAG_GROUP_SUMMARY` 相同。 */
        const val FLAG_GROUP_SUMMARY: Int = 0x00000200
    }
}
