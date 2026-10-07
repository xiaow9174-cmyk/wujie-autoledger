package com.autoledger.portability

import com.autoledger.data.model.Category
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class CsvImportEngineTest {
    private fun bytes(text: String, charset: String) = ByteArrayInputStream(text.toByteArray(charset(charset)))
    private val mapping = mapOf(
        ImportField.TIME to 0, ImportField.DIRECTION to 1, ImportField.AMOUNT to 2,
        ImportField.MERCHANT to 3, ImportField.CATEGORY to 4, ImportField.NOTE to 5,
    )

    private fun parse(doc: CsvImportDocument, options: ImportOptions = ImportOptions(mapping)) =
        CsvImportEngine.parse(doc, options, "csv")

    @Test fun readsUtf8AndDetectsHeaderAfterPreamble() {
        val text = "误解记账导出\n生成时间：2026-09-26\n日期,收支,金额,商户,分类,备注\n2026-09-26 12:30:00,支出,¥38.50,星巴克,餐饮,拿铁\n"
        val doc = CsvImportEngine.read(bytes(text, "UTF-8"), "bills.csv")
        assertEquals(3, doc.headerRow)
        assertEquals(listOf("日期", "收支", "金额", "商户", "分类", "备注"), doc.headers)
        assertEquals(1, doc.rows.size)
        val row = parse(doc).records.single()
        assertEquals(Category.FOOD, ImportCategoryMapper.match(row.categoryName))
        assertEquals("星巴克", row.merchant)
        assertEquals("拿铁", row.note)
    }

    @Test fun readsUtf8BomAndGbk() {
        val bom = CsvImportEngine.read(bytes("﻿日期,金额\n2026-09-26,1.00\n", "UTF-8"), "b.csv")
        assertEquals(listOf("日期", "金额"), bom.headers)
        val gbk = CsvImportEngine.read(bytes("日期,金额\n2026/9/26,1.00\n", "GB18030"), "c.csv")
        assertEquals("GB18030", gbk.encoding)
        assertEquals(listOf("2026/9/26", "1.00"), gbk.rows.single())
        val forced = CsvImportEngine.read(bytes("日期,金额\n2026-09-26,1.00\n", "UTF-8"), "d.csv", "GB18030")
        assertEquals("GB18030", forced.encoding)
    }

    @Test fun rejectsUndecodableFileWithReadableError() {
        // 0xFF/0xFE 既不是合法 UTF-8，也拼不出合法 GB18030——必须报可理解的错，而不是静默产出乱码行。
        val result = runCatching {
            CsvImportEngine.read(ByteArrayInputStream(byteArrayOf(0x00, 0x01, 0x02, 0xFF.toByte(), 0xFE.toByte())), "e.csv")
        }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().isNotBlank())
    }

    @Test fun infersDirectionFromSignWhenColumnMissing() {
        val doc = CsvImportEngine.read(bytes("日期,金额,商户\n2026-09-26,10.00,甲\n2026-09-26,-5.00,乙\n", "UTF-8"), "f.csv")
        val parsed = CsvImportEngine.parse(doc, ImportOptions(mapOf(ImportField.TIME to 0, ImportField.AMOUNT to 1, ImportField.MERCHANT to 2)), "csv")
        assertEquals(2, parsed.records.size)
        assertTrue(parsed.warnings.any { it.contains("金额正负") })
    }

    @Test fun keepsExternalIdAsFingerprintAndMarksProblems() {
        val text = "交易时间,收/支,金额,交易对方,交易单号\n" +
            "2026-09-26 10:00:00,支出,¥3.50,咖啡,A1\n" +
            "2026-09-26 10:00:00,支出,¥3.50,咖啡,A1\n" +
            "2026-09-27 10:00:00,支出,¥0.00,零元,A2\n" +
            "不是日期,支出,¥1.00,坏行,A3\n"
        val doc = CsvImportEngine.read(bytes(text, "UTF-8"), "g.csv")
        val parsed = CsvImportEngine.parse(doc, ImportOptions(mapOf(
            ImportField.TIME to 0, ImportField.DIRECTION to 1, ImportField.AMOUNT to 2,
            ImportField.MERCHANT to 3, ImportField.EXTERNAL_ID to 4)), "csv")
        assertEquals(2, parsed.records.size)
        assertEquals(parsed.records[0].importFingerprint, parsed.records[1].importFingerprint)
        assertEquals(2, parsed.problems.size)
        assertTrue(parsed.problems.any { it.reason.contains("金额为零") })
        assertTrue(parsed.problems.any { it.reason.contains("日期格式无法识别") })
    }

    @Test fun rejectsUnknownDirectionInsteadOfGuessing() {
        val text = "日期,类型,金额\n2026-09-26,还款,10.00\n"
        val doc = CsvImportEngine.read(bytes(text, "UTF-8"), "h.csv")
        val parsed = CsvImportEngine.parse(doc, ImportOptions(mapOf(
            ImportField.TIME to 0, ImportField.DIRECTION to 1, ImportField.AMOUNT to 2)), "csv")
        assertTrue(parsed.records.isEmpty())
        assertTrue(parsed.problems.single().reason.contains("需要确认"))
    }

    @Test fun mapsCategoriesAndHonoursUserMapping() {
        val text = "日期,收支,金额,分类\n2026-09-26,支出,10.00,餐饮美食\n2026-09-26,支出,10.00,我的自定义\n"
        val doc = CsvImportEngine.read(bytes(text, "UTF-8"), "i.csv")
        val parsed = CsvImportEngine.parse(doc, ImportOptions(mapOf(
            ImportField.TIME to 0, ImportField.DIRECTION to 1, ImportField.AMOUNT to 2, ImportField.CATEGORY to 3)), "csv")
        assertEquals("餐饮美食", parsed.records[0].categoryName)
        assertEquals("我的自定义", parsed.records[1].categoryName)
        assertEquals(Category.FOOD, ImportCategoryMapper.match(parsed.records[0].categoryName))
        assertNull(ImportCategoryMapper.match(parsed.records[1].categoryName))
    }

    @Test fun requiresTimeAndAmountMappingBeforeParsing() {
        // 自动识别失败时用户仍可手动映射，但时间和金额是硬前提——缺任一列都不许进入导入。
        val doc = CsvImportEngine.read(bytes("日期,商户\n2026-09-26,甲\n", "UTF-8"), "j.csv")
        val parsed = CsvImportEngine.parse(doc, ImportOptions(mapOf(ImportField.TIME to 0, ImportField.AMOUNT to 0)), "csv")
        assertTrue(parsed.problems.isNotEmpty())
        listOf(mapOf(ImportField.TIME to 0), mapOf(ImportField.AMOUNT to 0), emptyMap()).forEach { incomplete ->
            assertThrows(IllegalArgumentException::class.java) {
                CsvImportEngine.parse(doc, ImportOptions(incomplete), "csv")
            }
        }
    }
}
