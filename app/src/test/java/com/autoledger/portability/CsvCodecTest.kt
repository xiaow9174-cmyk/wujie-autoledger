package com.autoledger.portability

import org.junit.Test
import org.junit.Assert.*
import java.io.StringWriter

class CsvCodecTest {
    @Test fun multilineAndQuotesRoundTrip() {
        val row = listOf("中文", "咖啡,面包", "他说\"好\"", "第一行\n第二行", "")
        val out = StringWriter(); CsvCodec.writeRow(out, row)
        assertEquals(listOf(row), CsvCodec.read(out.toString().reader()))
    }
    @Test fun bomAndCrLf() { assertEquals(listOf(listOf("日期", "金额"), listOf("2026-09-26", "0.10")), CsvCodec.read("\uFEFF日期,金额\r\n2026-09-26,0.10\r\n".reader())) }
    @Test(expected = IllegalArgumentException::class) fun rejectsUnclosedQuote() { CsvCodec.read("a,\"b".reader()) }
    @Test fun retainsEmptyLastField() { assertEquals(listOf(listOf("a", "")), CsvCodec.read("a,".reader())) }
}
