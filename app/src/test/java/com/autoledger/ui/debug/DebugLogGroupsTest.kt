package com.autoledger.ui.debug

import com.autoledger.data.local.DebugNotificationEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 日志分组：一次处理过程（通知行 + 它的阶段事件）算一组。 */
class DebugLogGroupsTest {

    private fun row(
        id: Long,
        kind: String = DebugNotificationEntity.KIND_NOTIFICATION,
        captureId: String? = null,
        parentId: String? = null,
        postTime: Long = 1_000L,
        title: String? = "微信支付",
        text: String? = "正文 $id",
        stage: String? = null,
    ) = DebugNotificationEntity(
        id = id,
        fingerprint = "fp-$id",
        packageName = if (kind == DebugNotificationEntity.KIND_NOTIFICATION) "com.tencent.mm" else "com.autoledger.system",
        notificationKey = if (kind == DebugNotificationEntity.KIND_NOTIFICATION) "key-$id" else "",
        notificationId = id.toInt(),
        postTime = postTime,
        flags = 0,
        isGroupSummary = false,
        notificationGroup = null,
        groupKey = null,
        channelId = null,
        title = title,
        text = text,
        subText = null,
        bigText = null,
        summaryText = null,
        infoText = null,
        template = null,
        textLines = null,
        formattedText = null,
        aggregatedCount = null,
        extras = null,
        looksLikePayment = false,
        matchedKeywords = null,
        createdAt = postTime,
        captureId = captureId,
        parentId = parentId,
        stage = stage,
        kind = kind,
        firstSeenAt = postTime,
        lastSeenAt = postTime,
    )

    @Test
    fun oneCaptureGroupsItsNotificationAndStages() {
        val rows = listOf(
            row(1, captureId = "A", postTime = 2_000, stage = "已入账"),
            row(2, kind = DebugNotificationEntity.KIND_SYSTEM, captureId = "A", postTime = 1_500, title = "记账成功", text = "细节"),
            row(3, kind = DebugNotificationEntity.KIND_SYSTEM, captureId = null, postTime = 1_000, title = "通知监听服务已连接", text = null),
        )

        val groups = groupLogRows(rows)

        assertEquals(2, groups.size)
        // 通知行当组头：来源、时间、识别结果都在它身上。
        val capture = groups.first { it.groupKey == "A" }
        assertEquals(1L, capture.header.id)
        assertEquals("已入账", capture.header.stage)
        assertEquals(listOf(2L), capture.stages.map { it.id })

        // 没有捕获标识的系统事件自己成组，不当别人的阶段。
        val standalone = groups.first { it.groupKey != "A" }
        assertEquals(3L, standalone.header.id)
        assertTrue(standalone.stages.isEmpty())
    }

    @Test
    fun groupsAreOrderedByTheirNewestRow() {
        val rows = listOf(
            row(1, captureId = "A", postTime = 5_000),
            row(2, captureId = "B", postTime = 9_000),
        )

        assertEquals(listOf("B", "A"), groupLogRows(rows).map { it.groupKey })
    }

    @Test
    fun stagesInsideAGroupAreSortedByTimeNotByLoadOrder() {
        val rows = listOf(
            row(1, captureId = "A", postTime = 3_000, stage = "已入账"),
            row(3, kind = DebugNotificationEntity.KIND_SYSTEM, captureId = "A", postTime = 4_000, title = "第三步", text = null),
            row(2, kind = DebugNotificationEntity.KIND_SYSTEM, captureId = "A", postTime = 2_000, title = "第一步", text = null),
        )

        val group = groupLogRows(rows).single()

        assertEquals(listOf("第一步", "第三步"), group.stages.map { it.title })
    }

    @Test
    fun anUpdatedAtKeepsItsOwnGroupSoTwoVersionsNeverMix() {
        // 通知更新保留版本：同 key、不同 postTime → 两次捕获 → 两组。
        val rows = listOf(
            row(1, captureId = "v1", postTime = 1_000, text = "第一版"),
            row(2, captureId = "v2", postTime = 2_000, text = "第二版"),
        )

        val groups = groupLogRows(rows)

        assertEquals(2, groups.size)
        assertEquals(setOf("第一版", "第二版"), groups.map { it.header.text }.toSet())
    }

    @Test
    fun anEmptyListProducesNoGroups() {
        assertTrue(groupLogRows(emptyList()).isEmpty())
    }
}
