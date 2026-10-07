package com.autoledger.capture

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 页面上**显式标注**的交易时间（`付款时间 2026-09-27 14:30:05`、`转账时间 2026年10月02日 21:00:43`）。
 *
 * 只认带标签的时间：状态栏时钟、广告倒计时、消息里的时间都不是交易时间，
 * 拿它们当锚点会把一笔旧交易的时间安到刚发生的同额账单上。
 *
 * 微信的支付结果页与转账详情页都要用这一份判定，所以抽出来共用——
 * 两份拷贝迟早会在「多支持一个标签」上漂移，而漂移的表现是某条路径突然认不出时间。
 */
internal object LabelledPageTime {

    /**
     * 标签表里刻意包含 `转账时间`：**个人扫码付款的交易详情页用的就是这个标签**，
     * 它出现不代表这是一页转账（见 `WeChatPaymentResultExtractor` 的页面类型判定）。
     */
    private val LABELLED_TIME = Regex(
        """(?:付款时间|支付时间|交易时间|转账时间|完成时间|创建时间)\s*[:：]?\s*""" +
            """(\d{4})\s*[-/年.]\s*(\d{1,2})\s*[-/月.]\s*(\d{1,2})\s*日?\s*""" +
            """(\d{1,2})\s*[:：]\s*(\d{2})(?:\s*[:：]\s*(\d{2}))?""",
    )

    /** 解析不出来就返回 null——**不给一个编的时间**。 */
    fun parse(text: String): Long? {
        val groups = LABELLED_TIME.find(text)?.groupValues ?: return null
        val year = groups[1].toIntOrNull() ?: return null
        val month = groups[2].toIntOrNull() ?: return null
        val day = groups[3].toIntOrNull() ?: return null
        val hour = groups[4].toIntOrNull() ?: return null
        val minute = groups[5].toIntOrNull() ?: return null
        val second = groups[6].toIntOrNull() ?: 0
        return runCatching {
            LocalDateTime.of(LocalDate.of(year, month, day), LocalTime.of(hour, minute, second))
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        }.getOrNull()
    }
}
