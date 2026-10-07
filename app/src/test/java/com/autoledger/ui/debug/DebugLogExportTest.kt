package com.autoledger.ui.debug

import com.autoledger.data.local.DebugNotificationEntity
import com.autoledger.data.model.NotificationData
import com.autoledger.settings.AppSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导出文本是真机取证唯一的回传载体，字段缺一个就要再麻烦测试者跑一次。
 * 所以这里逐字段固定住，而不是靠人工跑一遍看看有没有。
 */
class DebugLogExportTest {

    private fun entry(
        id: Long = 1,
        title: String? = "微信支付",
        aggregatedCount: Int? = 11,
        flags: Int = 0,
        groupKey: String? = null,
        channelId: String? = null,
        formattedText: String? = "微信支付: 已支付¥9.00",
        extras: String? = null,
    ) = DebugNotificationEntity(
        id = id,
        fingerprint = "fp-$id",
        packageName = "com.tencent.mm",
        notificationKey = "0|com.tencent.mm|-656511598|null|10310",
        notificationId = -656511598,
        postTime = 1_790_064_000_000,
        flags = flags,
        isGroupSummary = flags and NotificationData.FLAG_GROUP_SUMMARY != 0,
        notificationGroup = null,
        groupKey = groupKey,
        channelId = channelId,
        title = title,
        text = "[11条]微信支付: 已支付¥9.00",
        subText = null,
        bigText = null,
        summaryText = null,
        infoText = null,
        template = null,
        textLines = null,
        formattedText = formattedText,
        aggregatedCount = aggregatedCount,
        extras = extras,
        looksLikePayment = true,
        matchedKeywords = "微信支付, 已支付",
        createdAt = 1_790_064_000_000,
    )

    private fun export(logs: List<DebugNotificationEntity>): String =
        DebugLogExport.format(logs, AppSettings(), "0.3.0", 4, now = 1_790_064_000_000)

    @Test
    fun carriesEveryFieldTheDeviceRunHasToAnswerFor() {
        val text = export(
            listOf(
                entry(
                    flags = NotificationData.FLAG_GROUP_SUMMARY,
                    groupKey = "0|com.tencent.mm|-1|null|10310",
                    channelId = "wechat_pay_channel",
                    extras = "android.title = 微信支付",
                )
            )
        )

        assertTrue(text.contains("flags: 0x200"))
        assertTrue(text.contains("聚合摘要: 是"))
        assertTrue(text.contains("groupKey: 0|com.tencent.mm|-1|null|10310"))
        assertTrue(text.contains("channelId: wechat_pay_channel"))
        assertTrue(text.contains("[N条]的N: 11"))
        assertTrue(text.contains("解析器看到的正文: 微信支付: 已支付¥9.00"))
        assertTrue(text.contains("template: （空）"))
        assertTrue(text.contains("android.title = 微信支付"))
        assertTrue(text.contains("应用版本：0.3.0（4）"))
        assertTrue(text.contains("共 1 条"))
    }

    @Test
    fun marksTheAbsenceOfAnAggregationPrefixExplicitly() {
        val text = export(listOf(entry(aggregatedCount = null)))
        assertTrue(text.contains("[N条]的N: （无此前缀）"))
        assertTrue(text.contains("聚合摘要: 否"))
    }

    @Test
    fun ordersEntriesByTimeSoTheStoryReadsForward() {
        val text = export(listOf(entry(id = 2, title = "较新"), entry(id = 1, title = "较旧")))
        assertTrue(text.indexOf("较旧") < text.indexOf("较新"))
    }

    @Test
    fun statesTheCurrentSwitchesSoAnEmptyLogCanBeExplained() {
        val text = DebugLogExport.format(
            logs = emptyList(),
            settings = AppSettings(autoLedgerEnabled = false, logAllWeChatNotifications = true),
            versionName = "0.3.0",
            versionCode = 4,
            now = 1_790_064_000_000,
        )
        assertTrue(text.contains("自动记账=false"))
        assertTrue(text.contains("全部微信日志=true"))
        assertTrue(text.contains("共 0 条"))
        assertFalse(text.contains("undefined"))
    }

    @Test
    fun explainsWhatAGroupSummaryMeansSoTheReaderDoesNotHaveToGuess() {
        assertTrue(export(emptyList()).contains("聚合摘要=是 表示系统把多条通知折叠成了一条"))
        // 日志覆盖三个来源，措辞跟着改：只说微信会让读者以为支付宝/银行卡的连接事件也没意义。
        assertTrue(export(emptyList()).contains("仅连接事件不代表已收到微信/支付宝/银行卡通知"))
    }
}
