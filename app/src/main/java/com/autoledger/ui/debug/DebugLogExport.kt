package com.autoledger.ui.debug

import com.autoledger.data.local.DebugNotificationEntity
import com.autoledger.settings.AppSettings
import com.autoledger.util.TimeFormat

/**
 * 调试日志的导出文本。
 *
 * 抽成纯函数而不是留在 ViewModel 里，是因为这段文本是**真机取证唯一的回传载体**：
 * 测试者复制它、发回来，我们照着它判断 `[N条]` 的语义、通知是不是被折叠的聚合摘要。
 * 少写一个字段，就要再麻烦对方跑一次。所以它必须能被单元测试逐字固定住，
 * 而不能靠「跑一遍看看有没有」。
 *
 * 字段顺序也是有意的：**先结构、后正文**。结构字段（flags、聚合摘要、channelId、N）
 * 是这次真机要回答的问题，埋在几百字正文后面容易被漏看。
 */
object DebugLogExport {

    private const val EMPTY = "（空）"

    fun format(
        logs: List<DebugNotificationEntity>,
        settings: AppSettings,
        versionName: String,
        versionCode: Int,
        now: Long = System.currentTimeMillis(),
        /**
         * 只导出了「当前已加载」的行时必须为 true——否则收件人会把它当成全部日志，
         * 而库里可能还有几千条。
         */
        loadedOnly: Boolean = false,
        databaseTotal: Int = logs.size,
        filteredTotal: Int = logs.size,
    ): String = buildString {
        appendLine("=== 误解记账 通知调试日志 ===")
        appendLine("导出时间：${TimeFormat.full(now)}")
        appendLine("应用版本：$versionName（$versionCode）")
        appendLine(
            "当前开关：自动记账=${settings.autoLedgerEnabled}，微信监听=${settings.wechatListeningEnabled}，" +
                "支付宝监听=${settings.alipayListeningEnabled}，银行卡监听=${settings.bankListeningEnabled}，" +
                "调试=${settings.debugModeEnabled}，全部微信日志=${settings.logAllWeChatNotifications}"
        )
        appendLine(
            "保留策略：最近 7 天、最多 10000 条，页面转储最多 500 条，单字段超过 4000 字符截断。"
        )
        appendLine("仅连接事件不代表已收到微信/支付宝/银行卡通知。")
        appendLine("聚合摘要=是 表示系统把多条通知折叠成了一条，此时 [N条] 的 N 尤其重要。")
        appendLine(
            if (loadedOnly) "（摘要）本次只含已加载的 ${logs.size} 条；" +
                "数据库实际共 $databaseTotal 条，当前筛选范围内 $filteredTotal 条。完整日志请用「导出日志」。"
            else "数据库实际共 $databaseTotal 条，本次写出 ${logs.size} 条。"
        )
        appendLine()

        // 按时间正序，读起来和事情发生的顺序一致。
        logs.asReversed().forEachIndexed { index, item ->
            appendLine("--- [${index + 1}] ${TimeFormat.full(item.postTime)} ---")
            appendLine("packageName: ${item.packageName}")
            appendLine("notificationId: ${item.notificationId}")
            appendLine("notificationKey: ${item.notificationKey}")
            appendLine("flags: 0x${item.flags.toString(16)}")
            appendLine("聚合摘要: ${if (item.isGroupSummary) "是" else "否"}")
            appendLine("groupKey: ${item.groupKey ?: EMPTY}")
            appendLine("notificationGroup: ${item.notificationGroup ?: EMPTY}")
            appendLine("channelId: ${item.channelId ?: EMPTY}")
            appendLine("[N条]的N: ${item.aggregatedCount ?: "（无此前缀）"}")
            appendLine("title: ${item.title ?: EMPTY}")
            appendLine("text: ${item.text ?: EMPTY}")
            appendLine("subText: ${item.subText ?: EMPTY}")
            appendLine("bigText: ${item.bigText ?: EMPTY}")
            appendLine("summaryText: ${item.summaryText ?: EMPTY}")
            appendLine("infoText: ${item.infoText ?: EMPTY}")
            appendLine("template: ${item.template ?: EMPTY}")
            appendLine("textLines: ${item.textLines?.replace("\n", " | ") ?: EMPTY}")
            appendLine("解析器看到的正文: ${item.formattedText ?: EMPTY}")
            appendLine("matchedKeywords: ${item.matchedKeywords ?: "（无）"}")
            item.extras?.let { extras ->
                appendLine("extras:")
                extras.lines().forEach { appendLine("  $it") }
            }
            appendLine()
        }
    }
}
