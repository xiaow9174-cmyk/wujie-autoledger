package com.autoledger.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object TimeFormat {

    private val fullFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val shortFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
    private val clockFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun full(epochMillis: Long): String = format(fullFormatter, epochMillis)

    fun short(epochMillis: Long): String = format(shortFormatter, epochMillis)

    /** 只显示时分，用于按天分组后的每一条。 */
    fun clock(epochMillis: Long): String = format(clockFormatter, epochMillis)

    /** 今天 00:00 的时间戳，用于“今日”统计。 */
    fun startOfToday(): Long =
        LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** 本月 1 日 00:00 的时间戳，用于“本月”统计。 */
    fun startOfMonth(): Long =
        LocalDate.now()
            .withDayOfMonth(1)
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    /** 把时间戳落到本地时区的日期，用于按天分组。 */
    fun dateOf(epochMillis: Long): LocalDate =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate()

    /** 「9月23日」形态的日期标题。 */
    fun monthDayChinese(date: LocalDate): String = "${date.monthValue}月${date.dayOfMonth}日"

    private val weekdayNames = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    /** 「周三」形态的星期。 */
    fun weekdayChinese(date: LocalDate): String = weekdayNames[date.dayOfWeek.value - 1]

    private fun format(formatter: DateTimeFormatter, epochMillis: Long): String =
        formatter.withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(epochMillis))
}
