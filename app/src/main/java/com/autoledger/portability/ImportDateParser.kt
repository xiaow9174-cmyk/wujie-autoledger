package com.autoledger.portability

import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

object ImportDateParser {
    private val dateTimes = listOf("uuuu-M-d HH:mm:ss", "uuuu/M/d HH:mm:ss", "uuuu-M-d HH:mm", "uuuu/M/d HH:mm",
        "uuuu年M月d日 HH:mm:ss", "uuuu年M月d日 HH:mm", "uuuu-MM-dd'T'HH:mm:ss")
        .map { DateTimeFormatter.ofPattern(it, Locale.ROOT).withResolverStyle(ResolverStyle.STRICT) }
    private val dates = listOf("uuuu-M-d", "uuuu/M/d", "uuuu年M月d日", "MM/dd/uuuu")
        .map { DateTimeFormatter.ofPattern(it, Locale.ROOT).withResolverStyle(ResolverStyle.STRICT) }
    fun parse(text: String, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val value = text.trim()
        dateTimes.forEach { formatter -> runCatching { LocalDateTime.parse(value, formatter).atZone(zone).toInstant().toEpochMilli() }.getOrNull()?.let { return it } }
        dates.forEach { formatter -> runCatching { LocalDate.parse(value, formatter).atStartOfDay(zone).toInstant().toEpochMilli() }.getOrNull()?.let { return it } }
        return null
    }
}
