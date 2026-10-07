package com.autoledger.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.math.BigDecimal

/**
 * 预警触发历史。唯一索引 (ruleId, yearMonth) 是「同月只提醒一次」的实现：
 *
 * - 触发过就不再发，哪怕又花了几笔（9月10日 ¥1001 触发后再花 ¥3 不重发）；
 * - 编辑 / 删除账单不「撤回历史提醒」——本月已提醒就是已提醒，防止删一笔再加一笔反复弹；
 * - 下个自然月是新的一行，自动恢复可触发。
 */
@Entity(
    tableName = "alert_trigger_history",
    indices = [Index(value = ["ruleId", "yearMonth"], unique = true)],
)
data class AlertTriggerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val ruleId: Long,
    val yearMonth: String,
    val triggeredAt: Long,
    /** 触发时的当月支出快照，方便用户回看当时为什么弹。 */
    val expenseAtTrigger: BigDecimal,
    val message: String,
)
