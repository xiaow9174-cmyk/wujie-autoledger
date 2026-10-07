package com.autoledger.data.repository

/**
 * 一笔正式交易进入账单表时的场景。
 *
 * 预算预警按它决定要不要即时评估：用户当下的每一笔消费（自动 / 手动 / 待确认转正）
 * 都应该触发检查；而恢复备份、导入历史账单是**一次性写入大量旧数据**，
 * 按即时规则评估会连环弹出几十条预警（导入 500 条历史账弹 30 条提醒），全部跳过。
 */
enum class SaveContext {
    /** 通知自动记账。 */
    LIVE_TRANSACTION,

    /** 手动记账。 */
    MANUAL_TRANSACTION,

    /** 待确认项经用户确认转正。 */
    CONFIRMED_PENDING,

    /** 未来：CSV / 官方账单导入。不触发即时预警。 */
    IMPORT,

    /** 未来：备份恢复。不触发即时预警。 */
    RESTORE,
}
