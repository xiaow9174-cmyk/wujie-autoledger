package com.autoledger.portability

import java.io.PushbackReader
import java.io.Reader
import java.io.Writer

/** RFC4180 quoting including embedded newlines; bounded records protect accidental huge cells. */
object CsvCodec {
    fun writeRow(writer: Writer, values: List<String>) {
        writer.write(values.joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" } + "\r\n")
    }
    fun read(reader: Reader, maxRows: Int = 100_000): List<List<String>> {
        val input = PushbackReader(reader, 1)
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var closed = false
        var first = true
        fun field() { row.add(cell.toString()); cell.setLength(0); closed = false }
        fun record() { field(); if (row.any { it.isNotBlank() }) rows.add(row); row = mutableListOf(); require(rows.size <= maxRows) { "文件超过 $maxRows 行，请按年份拆分" } }
        while (true) {
            val n = input.read()
            if (n == -1) break
            val c = n.toChar()
            if (first) { first = false; if (c == '\uFEFF') continue }
            when {
                quoted && c == '"' -> {
                    val next = input.read()
                    if (next == '"'.code) cell.append('"') else { quoted = false; closed = true; if (next != -1) input.unread(next) }
                }
                quoted -> cell.append(c)
                c == ',' -> field()
                c == '\r' || c == '\n' -> {
                    if (c == '\r') { val next = input.read(); if (next != '\n'.code && next != -1) input.unread(next) }
                    record()
                }
                c == '"' && cell.isEmpty() && !closed -> quoted = true
                closed && !c.isWhitespace() -> error("CSV 引号后存在非法字符")
                !closed -> cell.append(c)
            }
            require(cell.length <= 64_000 && row.size <= 128) { "CSV 字段过长或列数过多" }
        }
        require(!quoted) { "CSV 引号未闭合，请检查文件" }
        if (cell.isNotEmpty() || row.isNotEmpty() || closed) record()
        return rows
    }
}
