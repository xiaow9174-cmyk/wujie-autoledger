package com.autoledger.portability

import com.autoledger.data.model.*
import com.autoledger.util.MoneyParser
import org.junit.Test
import org.junit.Assert.*
import java.time.ZoneId
import java.nio.charset.Charset

class ImportEngineTest {
    private fun doc(text:String, charset:String="UTF-8") = CsvImportEngine.read(text.toByteArray(Charset.forName(charset)).inputStream(),"test.csv")
    private fun parse(text:String):ImportPreview { val d=doc(text); return GenericCsvImportAdapter().parse(d,ImportOptions(CsvColumnDetector.detect(d.headers))) }
    @Test fun currenciesSignsAndGrouping() { listOf("¥35.60","￥35.60","35.60元","+35.60").forEach { assertEquals("35.60",MoneyParser.parseImportAmount(it)?.toPlainString()) }; assertEquals("-35.60",MoneyParser.parseImportAmount("-35.60")?.toPlainString()); assertEquals("1299.00",MoneyParser.parseImportAmount("1,299.00")?.toPlainString()) }
    @Test fun invalidAmountsDoNotSilentlyRound() { listOf("12,34.56","1.005","USD 3.50","35元36","1e8","NaN","").forEach { assertNull(MoneyParser.parseImportAmount(it)) } }
    @Test fun datesAcceptAllDocumentedFormats() { listOf("2026-09-26 12:01:02","2026/9/26 12:01:02","2026-09-26","2026/09/26","2026年09月26日 12:01","09/26/2026").forEach { assertNotNull(it,ImportDateParser.parse(it,ZoneId.of("Asia/Shanghai"))) } }
    @Test fun invalidDatesNeverBecomeToday() { listOf("2026-02-30","2026-13-01","昨天","", "2026-09-26 25:00:00").forEach { assertNull(ImportDateParser.parse(it)) } }
    @Test fun columnPriorityPrefersTransactionTimeAndDirection() { val m=CsvColumnDetector.detect(listOf("创建时间","交易时间","交易类型","收/支","金额(元)")); assertEquals(1,m[ImportField.TIME]); assertEquals(3,m[ImportField.DIRECTION]); assertEquals(4,m[ImportField.AMOUNT]) }
    @Test fun headerAfterPreamble() { val d=doc("说明\n共2笔\n时间,金额,方向\n2026-09-26,3,支出"); assertEquals(3,d.headerRow); assertEquals(1,d.rows.size) }
    @Test fun gb18030ChineseDecodes() { val d=doc("时间,金额,商户\n2026-09-26,3,咖啡店","GB18030"); assertEquals("GB18030",d.encoding); assertEquals("咖啡店",d.rows[0][2]) }
    @Test fun utf8BomWorks() { assertEquals("时间",doc("\uFEFF时间,金额\n2026-09-26,3").headers[0]) }
    @Test fun badRowDoesNotBlockValidRows() { val p=parse("时间,金额,方向\n2026-09-26,3,支出\n坏日期,3,收入\n2026-09-26,no,支出"); assertEquals(1,p.records.size); assertEquals(2,p.problems.size) }
    @Test fun missingDirectionInferredWithWarning() { val p=parse("时间,金额\n2026-09-26,-3\n2026-09-26,+4"); assertEquals(listOf(TransactionType.EXPENSE,TransactionType.INCOME),p.records.map{it.direction}); assertTrue(p.warnings.isNotEmpty()) }
    @Test fun unknownDirectionNeedsReview() { val p=parse("时间,金额,方向\n2026-09-26,3,不认识"); assertTrue(p.records.isEmpty()); assertTrue(p.problems[0].reason.contains("需要确认")) }
    @Test fun directionOverrideIsExplicit() { val d=doc("时间,金额,方向\n2026-09-26,3,不认识"); val p=GenericCsvImportAdapter().parse(d,ImportOptions(CsvColumnDetector.detect(d.headers),TransactionType.EXPENSE)); assertEquals(TransactionType.EXPENSE,p.records.single().direction) }
    @Test fun fourDirectionsAndNeutral() { listOf("expense","income","refund","transfer","不计收支").forEach { assertNotNull(CsvImportEngine.direction(it)) } }
    @Test fun categoryMappingUnknownRemainsNull() { assertEquals(Category.FOOD,ImportCategoryMapper.match("餐饮美食")); assertEquals(Category.TRANSPORT,ImportCategoryMapper.match("交通出行")); assertNull(ImportCategoryMapper.match("未知类别")) }
    @Test fun exactDedupNormalizesPrecisionMerchantButNotTimeOrType() { val p=parse("时间,金额,方向,商户\n2026-09-26 10:00:00,3,支出, Coffee \n2026-09-26 10:00:00,3.00,支出,coffee\n2026-09-26 10:01:00,3,支出,coffee\n2026-09-26 10:00:00,3,退款,coffee"); val d=ImportDuplicateDetector(emptyList()); assertEquals(listOf(true,false,true,true),p.records.map(d::accept)) }
    @Test fun sourceScopedExternalIdStaysText() { val d=doc("时间,金额,方向,交易单号\n2026-09-26,3,支出,0001234567890123456789012345\t"); val m=ImportOptions(CsvColumnDetector.detect(d.headers)); val a=GenericCsvImportAdapter("a").parse(d,m).records.single(); val b=GenericCsvImportAdapter("b").parse(d,m).records.single(); assertEquals("0001234567890123456789012345",a.externalId); assertNotEquals(a.importFingerprint,b.importFingerprint) }
    @Test fun fiftyThousandRowsRemainPreviewable() { val text=buildString { append("时间,金额,方向\n"); repeat(50_000){append("2026-09-26,3.00,支出\n")} }; assertEquals(50_000,parse(text).records.size) }
}
