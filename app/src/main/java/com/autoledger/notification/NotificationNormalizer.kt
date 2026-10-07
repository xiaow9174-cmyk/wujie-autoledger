package com.autoledger.notification

import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.model.NotificationData

/**
 * 通知文本归一化。
 *
 * 目的只有一个：让解析器面对的文字形式更稳定。不同 App、不同输入法、不同机型产出的文本
 * 在**全角/半角、货币符号、空白**上差异很大，而这些差异与「这笔交易是什么」无关。
 *
 * ## 边界
 *
 * 归一化**不能凭空制造业务信息**。它只做四件事：
 *
 * 1. 全角数字与全角冒号转半角
 * 2. `￥`（U+FFE5）统一为 `¥`（U+00A5）
 * 3. 空白压缩（含全角空格与换行）
 * 4. 剥掉 `[N条]` 聚合前缀，条数记进 [NormalizedNotification.aggregatedCount]
 *
 * **刻意不做的事**：不把 `元` 换算成 `¥`，不把 `＄` 当成 `¥`。
 * 参考项目里有把 `＄` 映射为 `¥` 的实现（SmartLedger `normalizeNotificationText`），
 * 那会把一个美元金额静默变成人民币金额——金额错了比不识别更糟，所以这里不做。
 * 也不动 `【】`：银行通知用 `【工商银行储蓄卡】` 表达真实卡种，`【】` 是有语义的。
 */
object NotificationNormalizer {

    /** 带括号的聚合前缀，四种括号形态都见过。 */
    private val BRACKETED_COUNT = Regex("""[\[［【(（]\s*(\d+)\s*条\s*[\]］】)）]""")

    /** 裸前缀：`11条微信支付`。要求后面紧跟已知的会话名或支付动词，避免误伤正常文案。 */
    private val BARE_COUNT = Regex("""(\d+)\s*条(?=\s*(?:微信支付|支付宝|已支付|付款|收款))""")

    fun normalize(data: NotificationData): NormalizedNotification {
        val title = clean(data.title)
        val rawBody = mergeBody(data)
        val stripped = stripAggregation(clean(rawBody).orEmpty())

        return NormalizedNotification(
            source = data,
            title = title,
            body = stripped.text,
            rawBody = rawBody,
            aggregatedCount = stripped.count,
        )
    }

    /**
     * 合并各个正文来源。
     *
     * 按信息量保留：新文本与已有条目有包含关系时留下**更长**的那个。同一条通知里
     * `text` 与 `bigText` 经常一个是截断版、一个是展开版，直接拼接会让正则匹配到截断的那份。
     */
    private fun mergeBody(data: NotificationData): String {
        val parts = mutableListOf<String>()
        fun add(candidate: String?) {
            val value = candidate?.trim().orEmpty()
            if (value.isEmpty()) return
            val existing = parts.indexOfFirst { it.contains(value) || value.contains(it) }
            if (existing < 0) {
                parts.add(value)
            } else if (value.length > parts[existing].length) {
                parts[existing] = value
            }
        }

        add(data.text)
        add(data.bigText)
        data.textLines.forEach { add(it) }
        data.messages.forEach { add(it) }
        add(data.subText)
        add(data.summaryText)
        add(data.infoText)
        // ticker 放最后：它是同一段正文的滚动版，信息量通常最少，
        // 但**不能因为「通常」就丢掉**——少数机型只在这里放正文。
        add(data.ticker)
        return parts.joinToString(" ")
    }

    private data class Stripped(val text: String, val count: Int?)

    private fun stripAggregation(text: String): Stripped {
        val bracketed = BRACKETED_COUNT.find(text)
        val bare = if (bracketed == null) BARE_COUNT.find(text) else null
        val hit = bracketed ?: bare ?: return Stripped(text, null)
        val count = hit.groupValues[1].toIntOrNull()
        val without = text.removeRange(hit.range)
        return Stripped(clean(without).orEmpty(), count)
    }

    /**
     * 全角转半角只覆盖数字、冒号、货币符号与全角空格。
     *
     * 不做通用的全角 ASCII 折叠——那会连中文引号、书名号一起改，而这些标点差异对解析没有影响，
     * 改了反而让调试日志与通知栏原文对不上，排查时更难对照。
     */
    /**
     * 单字段归一化，供**逐字段**的交易句式匹配使用。
     *
     * 与 [normalize] 用的是同一套整理规则，只是不合并、不剥聚合前缀——
     * 逐字段匹配的目的恰恰是「不跨字段拼句」，把字段先拼起来就失去意义了。
     */
    fun cleanField(value: String?): String? = clean(value)

    private fun clean(value: String?): String? {
        if (value == null) return null
        val mapped = buildString(value.length) {
            for (ch in value) {
                append(
                    when (ch) {
                        in '０'..'９' -> ch - '０' + '0'.code
                        '：' -> ':'.code
                        '￥' -> '¥'.code
                        '　' -> ' '.code
                        // 全角小数点只在数字之间出现；中文句号是「。」(U+3002)，不受影响。
                        // 不转它的话 `12．70元` 读不出金额，而这是同一个数的另一种打字形式。
                        '．' -> '.'.code
                        else -> ch.code
                    }.toChar()
                )
            }
        }
        return mapped.replace(Regex("\\s+"), " ").trim().takeIf { it.isNotEmpty() }
    }
}
