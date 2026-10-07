package com.autoledger.data.model

import java.time.Instant
import java.time.ZoneId

/**
 * 一天里的时段。分类规则与内置建议都按它聚合。
 *
 * 用时段而不是精确时间，是因为「早上买早餐」这类模式要能跨具体分钟复现——
 * 今天 7:42 和昨天 7:55 应当算同一种情况。
 */
enum class TimeBucket {
    MORNING,    // 05:00 – 10:59
    NOON,       // 11:00 – 13:59
    AFTERNOON,  // 14:00 – 17:59
    EVENING;    // 18:00 – 04:59

    companion object {
        fun of(epochMillis: Long): TimeBucket {
            val hour = Instant.ofEpochMilli(epochMillis)
                .atZone(ZoneId.systemDefault())
                .hour
            return when (hour) {
                in 5..10 -> MORNING
                in 11..13 -> NOON
                in 14..17 -> AFTERNOON
                else -> EVENING
            }
        }
    }
}
