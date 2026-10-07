package com.autoledger.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 调试日志表。只在「调试模式」开启时写入，内容仅保存在本机。
 *
 * fingerprint 上的唯一索引用于抑制同一条通知被重复回调写入（例如系统重复投递）。
 *
 * ## v5 新增的诊断列
 *
 * `flags` / `isGroupSummary` / `notificationGroup` / `groupKey` / `channelId` / `aggregatedCount`
 * 都是**取证字段**：解析器不读它们，它们只用来回答真机上无法在电脑前推断的问题——
 * 微信支付通知到底是不是被系统折叠的聚合摘要？`[N条]` 的 N 到底是多少？
 * 微信有没有为「微信支付」单独开通知渠道？
 *
 * 之所以现在就存下来而不是等确认了再存：这些问题的答案只能来自真实设备，
 * 而每让测试者重跑一次都是成本。先把证据收全，比事后补采划算。
 */
@Entity(
    tableName = "debug_notification",
    indices = [
        Index(value = ["fingerprint"], unique = true),
        Index(value = ["postTime"]),
        // 保留策略按 kind 分桶（支付证据留 7 天 / 10000 条，页面诊断小得多），
        // 没有这个索引每次写入都会全表扫。
        Index(value = ["kind", "postTime"]),
        // 「某一次处理过程到底经过了哪些阶段」——UI 的分组读取靠它。
        Index(value = ["captureId"]),
    ],
)
data class DebugNotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val fingerprint: String,
    val packageName: String,
    val notificationKey: String,
    val notificationId: Int,
    val postTime: Long,

    /** `Notification.flags` 原始位。留整数而不是布尔，将来发现别的位有意义时不用重采。 */
    @ColumnInfo(defaultValue = "0")
    val flags: Int,

    /** 是否含 `FLAG_GROUP_SUMMARY`。由 [flags] 推导，单独存一份是为了让日志一眼能读。 */
    @ColumnInfo(defaultValue = "0")
    val isGroupSummary: Boolean,

    /** `Notification.group`。列名不叫 `group`，避开 SQL 关键字。 */
    val notificationGroup: String?,

    /** `StatusBarNotification.groupKey`。 */
    val groupKey: String?,

    /** `Notification.channelId`（API 26+）。 */
    val channelId: String?,

    val title: String?,
    val text: String?,
    val subText: String?,
    val bigText: String?,

    /** `Notification.EXTRA_SUMMARY_TEXT`。 */
    val summaryText: String?,

    /** `Notification.EXTRA_INFO_TEXT`。 */
    val infoText: String?,

    val template: String?,
    val textLines: String?,

    /** 归一化并剥掉聚合前缀之后的正文，即解析器实际看到的文字。 */
    val formattedText: String?,

    /** 从 `[N条]` 取出的条数。**只记录，不解释语义。** */
    val aggregatedCount: Int?,

    val extras: String?,

    /** 是否命中支付提示关键词，仅用于在日志页高亮，不代表一定是一笔交易。 */
    val looksLikePayment: Boolean,
    val matchedKeywords: String?,
    val createdAt: Long,

    /**
     * 一次「处理过程」的可关联标识：同一次捕获产生的通知行与阶段事件共用它。
     *
     * **不等于交易标识**——通知的 key 是通知的身份，一笔账的身份是 `transactions.fingerprint`，
     * 两者的粒度本来就不同（一次通知可能不产账，一笔账也可能来自别的来源）。
     */
    val captureId: String? = null,

    /** 父事件的 [captureId]：子通知展开时挂到它的聚合摘要上。 */
    val parentId: String? = null,

    /** 同一条通知的第几次投递。**通知更新保留版本**，不覆盖旧版本。 */
    @ColumnInfo(defaultValue = "1")
    val version: Int = 1,

    /** 识别结果的阶段：已入账 / 待确认 / 已忽略 / 未识别 / 未处理。 */
    val stage: String? = null,

    /** 停止原因码（`PROMOTION_FILTERED` …）。没有原因码的解析器留 null。 */
    val outcome: String? = null,

    /**
     * 行类型，决定保留策略走哪一套：
     * [KIND_NOTIFICATION]（支付与通知处理证据，7 天 / 10000 条），
     * [KIND_SYSTEM]（服务状态等），[KIND_PAGE_DIAGNOSTIC]（高频页面转储，小上限）。
     */
    @ColumnInfo(defaultValue = "'NOTIFICATION'")
    val kind: String = KIND_NOTIFICATION,

    /** 相同内容重复出现的次数（合并计数）。**不同付款的指纹不同，绝不合并**。 */
    @ColumnInfo(defaultValue = "1")
    val dedupCount: Int = 1,

    /** 首次出现时间。老行在迁移时用 `createdAt` 回填。 */
    @ColumnInfo(defaultValue = "0")
    val firstSeenAt: Long = 0,

    /** 最后一次出现时间（重复诊断合并后更新）。 */
    @ColumnInfo(defaultValue = "0")
    val lastSeenAt: Long = 0,

    /** 入库时是否有字段被长度上限截断——**导出必须如实标注，不能说成完整原文**。 */
    @ColumnInfo(defaultValue = "0")
    val truncated: Boolean = false,
) {
    companion object {
        const val KIND_NOTIFICATION = "NOTIFICATION"
        const val KIND_SYSTEM = "SYSTEM"
        const val KIND_PAGE_DIAGNOSTIC = "PAGE_DIAGNOSTIC"
    }
}
