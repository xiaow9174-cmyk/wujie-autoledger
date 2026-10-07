package com.autoledger.ui.debug

import com.autoledger.data.local.DebugNotificationEntity

/**
 * 调试日志的**一次处理过程**分组。
 *
 * 「日志按一次处理过程分组」：一次通知捕获产生的通知行、它自己的识别结果、
 * 以及处理过程中写下的阶段事件（聚合展开、记账成功、待确认…）属于同一组。
 * 组的归属由 [DebugNotificationEntity.captureId] 决定——**不是** notificationKey，
 * 更不是交易标识：一次通知捕获可能不产生任何账，一笔账也可能来自别的来源。
 *
 * 判定优先级刻意简单：
 * - 有 [DebugNotificationEntity.captureId] 的行进同一个桶；
 * - 没有的（服务连接这类独立事件）各自成组；
 * - 桶里如果有通知行，**通知行当组头**（它是「来源 / 时间 / 识别结果」的载体），
 *   否则用桶里最新的那行当组头（通知行没被加载到这一页时的退化形态）。
 */
data class LogGroup(
    val header: DebugNotificationEntity,
    /** 除组头之外的行：阶段事件，展开后逐条显示。按时间正序。 */
    val stages: List<DebugNotificationEntity>,
    val groupKey: String,
) {
    val hasStages: Boolean get() = stages.isNotEmpty()
}

fun groupLogRows(rows: List<DebugNotificationEntity>): List<LogGroup> {
    if (rows.isEmpty()) return emptyList()

    // 同一条记录只能进一个桶。快照来自主键唯一的一张表，重复 id 在这里意味着调用方
    // 把两批结果拼在了一起——那会让「写出条数 = 快照条数」这条契约默默不成立，
    // 所以在这里就把它挡住，而不是让导出去报一条说不清的失败。
    val unique = rows.distinctBy { it.id }

    val buckets = linkedMapOf<String, MutableList<DebugNotificationEntity>>()
    unique.forEach { row ->
        val key = row.captureId ?: "row#${row.id}"
        buckets.getOrPut(key) { mutableListOf() }.add(row)
    }

    return buckets.map { (key, members) ->
        val sorted = members.sortedByDescending { it.postTime }
        val header = sorted.firstOrNull { it.kind == DebugNotificationEntity.KIND_NOTIFICATION }
            ?: sorted.first()
        val stages = members.filter { it != header }.sortedBy { it.postTime }
        LogGroup(header = header, stages = stages, groupKey = key)
    }.sortedByDescending { it.header.postTime }
}
