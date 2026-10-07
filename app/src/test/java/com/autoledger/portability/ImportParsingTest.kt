package com.autoledger.portability

import com.autoledger.data.model.TransactionType
import com.autoledger.util.MoneyParser
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class ImportParsingTest {
    @Test fun detectsColumnsByChineseAndEnglishAliases() {
        val map = CsvColumnDetector.detect(listOf("交易时间", "金额（元）", "收/支", "交易对方", "分类", "备注"))
        assertEquals(0, map[ImportField.TIME]); assertEquals(1, map[ImportField.AMOUNT])
        assertEquals(2, map[ImportField.DIRECTION]); assertEquals(3, map[ImportField.MERCHANT])
        assertEquals(4, map[ImportField.CATEGORY]); assertEquals(5, map[ImportField.NOTE])
    }

    @Test fun detectorIgnoresUnknownColumnsAndFindsRealHeader() {
        val rows = listOf(
            listOf("微信支付账单", "导出时间：2026-09-26", "", "", ""),
            listOf("----------------------微信支付账单明细列表--------------------", "", "", "", ""),
            listOf("交易时间", "交易类型", "交易对方", "商品", "金额/元"),
            listOf("2026-09-26 12:00:00", "商户消费", "星巴克", "拿铁", "¥38.50"),
        )
        assertEquals(2, CsvColumnDetector.findHeader(rows))
        val map = CsvColumnDetector.detect(rows[2])
        assertEquals(0, map[ImportField.TIME]); assertEquals(4, map[ImportField.AMOUNT])
        assertEquals(2, map[ImportField.MERCHANT])
    }

    @Test fun parsesCommonDateShapesWithoutGuessingToday() {
        val zone = java.time.ZoneId.of("Asia/Shanghai")
        val expected = java.time.LocalDateTime.of(2026, 9, 26, 12, 30, 5).atZone(zone).toInstant().toEpochMilli()
        listOf("2026-09-26 12:30:05", "2026/09/26 12:30:05", "2026-9-26 12:30:05", "2026/9/26 12:30:05").forEach {
            assertEquals(it, expected, ImportDateParser.parse(it, zone))
        }
        val day = java.time.LocalDate.of(2026, 9, 26).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(day, ImportDateParser.parse("2026-09-26", zone))
        assertEquals(day, ImportDateParser.parse("2026/09/26", zone))
        assertEquals(day, ImportDateParser.parse("2026年09月26日", zone))
        assertNull(ImportDateParser.parse("昨天", zone))
        assertNull(ImportDateParser.parse("", zone))
    }

    @Test fun parsesAmountCellsStrictlyWithoutBreakingNotificationScan() {
        assertEquals(BigDecimal("3.50"), MoneyParser.parseImportAmount("¥3.50"))
        assertEquals(BigDecimal("88.00"), MoneyParser.parseImportAmount("￥88.00"))
        assertEquals(BigDecimal("1299.00"), MoneyParser.parseImportAmount("1,299.00元"))
        assertEquals(BigDecimal("-35.60"), MoneyParser.parseImportAmount("-35.60"))
        assertEquals(BigDecimal("35.60"), MoneyParser.parseImportAmount("+35.60"))
        assertEquals(BigDecimal("0.10"), MoneyParser.parseImportAmount(" 0.10 "))
        assertNull(MoneyParser.parseImportAmount(""))
        assertNull(MoneyParser.parseImportAmount("$88.00"))
        assertNull(MoneyParser.parseImportAmount("1,2,3"))
        assertNull(MoneyParser.parseImportAmount("1.234"))
        assertNull(MoneyParser.parseImportAmount("2026-09-26"))
    }

    @Test fun detectorNeverLendsOneColumnToTwoFields() {
        // 微信 / 支付宝的列名高度重叠（商品 vs 商品说明、交易单号 vs 商家订单号），
        // 一个列被两个字段占用就会把商品名写进商户、把订单号写错列。
        val headers = listOf("交易时间", "交易类型", "交易对方", "商品", "收/支", "金额/元", "支付方式",
            "当前状态", "交易单号", "商户单号", "备注", "交易分类", "商品说明", "商家订单号", "交易订单号")
        val map = CsvColumnDetector.detect(headers)
        assertEquals(map.size, map.values.toSet().size)
        assertEquals(mapOf(
            ImportField.TIME to 0, ImportField.AMOUNT to 5, ImportField.DIRECTION to 4,
            ImportField.MERCHANT to 2, ImportField.DESCRIPTION to 3, ImportField.STATUS to 7,
            ImportField.EXTERNAL_ID to 8, ImportField.NOTE to 10, ImportField.CATEGORY to 11,
        ), map)
    }

    @Test fun mapsExternalCategoryNames() {
        assertEquals(com.autoledger.data.model.Category.FOOD, ImportCategoryMapper.match("餐饮美食"))
        assertEquals(com.autoledger.data.model.Category.TRANSPORT, ImportCategoryMapper.match("交通出行"))
        assertEquals(com.autoledger.data.model.Category.SHOPPING, ImportCategoryMapper.match("购物"))
        assertEquals(com.autoledger.data.model.Category.OTHER, ImportCategoryMapper.match("其他"))
        assertNull(ImportCategoryMapper.match("宠物寄养"))
        assertNull(ImportCategoryMapper.match(null))
    }

    @Test fun directionRecognisesWechatAndAlipayPhrasing() {
        assertEquals(TransactionType.EXPENSE, CsvImportEngine.direction("支出"))
        assertEquals(TransactionType.INCOME, CsvImportEngine.direction("收入"))
        assertEquals(TransactionType.REFUND, CsvImportEngine.direction("退款"))
        assertEquals(TransactionType.TRANSFER, CsvImportEngine.direction("/"))
        assertEquals(TransactionType.TRANSFER, CsvImportEngine.direction("不计收支"))
        assertNull(CsvImportEngine.direction("还款"))
    }
}
