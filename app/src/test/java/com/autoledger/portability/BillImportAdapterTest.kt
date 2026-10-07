package com.autoledger.portability

import com.autoledger.data.model.Category
import com.autoledger.data.model.TransactionType
import org.junit.Assert.*
import org.junit.Test

class BillImportAdapterTest {
    @Test fun allUnverifiedVendorsUseOnlyGenericMapping() {
        val doc=document("日期,金额,方向,状态\n2026-09-26,12,支出,已退款\n")
        ImportAdapters.thirdParty.forEach { adapter ->
            assertFalse(adapter.canHandle(doc))
            val p=adapter.parse(doc,ImportOptions(CsvColumnDetector.detect(doc.headers)))
            assertEquals(TransactionType.EXPENSE,p.records.single().direction)
            assertEquals(adapter.id,p.records.single().originalSource)
            assertTrue(adapter.supportNote.contains("通用"))
        }
    }
    private val wechatCsv = """
        微信支付账单明细
        导出时间：2026-09-26 12:00:00
        导出人：测试
        ----------------------微信支付账单明细列表--------------------
        交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
        2026-09-26 12:30:00,商户消费,星巴克,拿铁,支出,¥38.50,零钱,支付成功,T001,M001,
        2026-09-26 13:00:00,转账,张三,转账,/,¥100.00,零钱,转账成功,T002,M002,
        2026-09-27 09:00:00,商户消费,某店,退款商品,支出,¥38.50,零钱,已全额退款,T003,M003,
        -------------------
        共 3 笔记录
    """.trimIndent()

    private val alipayCsv = """
        支付宝交易记录明细查询
        账号:[test@example.com]
        起始日期:[2026-09-26 00:00:00] 终止日期:[2026-09-27 00:00:00]
        ---------------------------------
        交易时间,交易分类,交易对方,商品说明,收/支,金额,支付方式,交易状态,交易订单号,商家订单号,备注
        2026-09-26 12:30:00,餐饮美食,星巴克,拿铁,支出,38.50,余额宝,交易成功,A001,B001,午间咖啡
        2026-09-26 18:00:00,日用百货,超市,牛奶,收入,12.00,余额宝,交易成功,A002,B002,
        2026-09-27 08:00:00,餐饮美食,某店,早餐,支出,15.00,余额宝,退款成功,A003,B003,
        共3笔记录
    """.trimIndent()

    private fun document(csv: String, name: String = "bills.csv") =
        CsvImportEngine.read(csv.byteInputStream(Charsets.UTF_8), name)

    @Test fun detectsWeChatAndAlipaySources() {
        assertEquals("wechat", ImportAdapters.detect(document(wechatCsv)).id)
        assertEquals("alipay", ImportAdapters.detect(document(alipayCsv)).id)
        assertEquals("csv", ImportAdapters.detect(document("日期,金额\n2026-09-26,1.00\n")).id)
    }

    @Test fun weChatMapsColumnsAndSkipsExportFooter() {
        val doc = document(wechatCsv)
        val adapter = WeChatBillImportAdapter()
        assertTrue(adapter.canHandle(doc))
        val map = CsvColumnDetector.detect(doc.headers)
        assertEquals(0, map[ImportField.TIME]); assertEquals(5, map[ImportField.AMOUNT])
        assertEquals(4, map[ImportField.DIRECTION]); assertEquals(2, map[ImportField.MERCHANT])
        assertEquals(3, map[ImportField.DESCRIPTION]); assertEquals(8, map[ImportField.EXTERNAL_ID])
        assertEquals(7, map[ImportField.STATUS]); assertEquals(10, map[ImportField.NOTE])

        val preview = adapter.parse(doc, ImportOptions(map))
        assertEquals(3, preview.records.size) // 尾注与分隔线不进账单
        assertTrue(preview.problems.isEmpty())
        assertEquals("星巴克", preview.records[0].merchant)
        assertEquals("拿铁", preview.records[0].rawDescription)
        assertEquals("T001", preview.records[0].externalId)
    }

    @Test fun weChatReadsSlashDirectionAndRetainsRefundedOriginalExpense() {
        val preview = WeChatBillImportAdapter().parse(document(wechatCsv), ImportOptions(CsvColumnDetector.detect(document(wechatCsv).headers)))
        assertEquals(listOf(TransactionType.EXPENSE, TransactionType.TRANSFER, TransactionType.EXPENSE), preview.records.map { it.direction })
        assertTrue(preview.warnings.any { it.contains("退款") })
    }

    @Test fun alipayMapsCategoryAndOrderNumbers() {
        val doc = document(alipayCsv)
        val adapter = AlipayBillImportAdapter()
        assertTrue(adapter.canHandle(doc))
        val map = CsvColumnDetector.detect(doc.headers)
        assertEquals(1, map[ImportField.CATEGORY]); assertEquals(8, map[ImportField.EXTERNAL_ID])
        assertEquals(10, map[ImportField.NOTE]); assertEquals(3, map[ImportField.DESCRIPTION])
        // 「商家订单号」排在「交易订单号」之后，不得抢占外部单号列
        assertEquals(1, map.values.count { it == 8 })

        val preview = adapter.parse(doc, ImportOptions(map))
        assertEquals(3, preview.records.size)
        assertEquals("餐饮美食", preview.records[0].categoryName)
        assertEquals(Category.FOOD, ImportCategoryMapper.match(preview.records[0].categoryName))
        assertEquals("A001", preview.records[0].externalId)
        assertEquals("午间咖啡", preview.records[0].note)
        assertEquals("拿铁", preview.records[0].rawDescription)
        assertEquals(TransactionType.EXPENSE, preview.records[2].direction)
    }

    @Test fun alipayParsesPlainAmountsWithoutCurrencySymbol() {
        val preview = AlipayBillImportAdapter().parse(document(alipayCsv), ImportOptions(CsvColumnDetector.detect(document(alipayCsv).headers)))
        assertEquals("38.50", preview.records[0].amount.toPlainString())
        assertEquals("12.00", preview.records[1].amount.toPlainString())
    }

    @Test fun unknownExportStaysOnGenericMappingInsteadOfGuessing() {
        val doc = document("记账日期,发生额,往来单位\n2026-09-26,10.00,某店\n")
        assertTrue(QianjiImportAdapter.canHandle(doc).not())
        assertTrue(YimuImportAdapter.canHandle(doc).not())
        assertTrue(SuishoujiImportAdapter.canHandle(doc).not())
        assertTrue(SharkAccountingImportAdapter.canHandle(doc).not())
        assertEquals("csv", ImportAdapters.detect(doc).id)
        val map = CsvColumnDetector.detect(doc.headers)
        val preview = QianjiImportAdapter.parse(doc, ImportOptions(mapOf(
            ImportField.TIME to 0, ImportField.AMOUNT to 1, ImportField.MERCHANT to 2), TransactionType.EXPENSE))
        assertEquals(1, preview.records.size)
        assertEquals("qianji", preview.records[0].originalSource)
    }

    @Test fun adaptersNeverDropUnrecognisedRows() {
        val csv = "交易时间,收/支,金额,交易单号,当前状态\n2026-09-26 10:00:00,支出,1.00,A,支付成功\n未知时间,支出,1.00,B,支付成功\n"
        val preview = WeChatBillImportAdapter().parse(document(csv), ImportOptions(CsvColumnDetector.detect(document(csv).headers)))
        assertEquals(1, preview.records.size)
        assertEquals(1, preview.problems.size) // 认不出的行必须暴露，不能被清尾注的逻辑吞掉
    }
}
