package com.autoledger.portability

import com.autoledger.data.model.TransactionType
import org.junit.Test
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import java.io.File
import java.math.BigDecimal

/** Reads opt-in local development files; no sample or path is an application dependency. */
class ProvidedBillSampleTest {
    private fun file(extension:String):File {val path=System.getProperty("billSamples","").orEmpty();assumeTrue("Pass -PbillSampleDir to validate provided files",path.isNotBlank());return requireNotNull(File(path).listFiles()?.firstOrNull { it.extension==extension && !it.name.startsWith("~") })}
    @Test fun providedWeChatXlsxAll158RowsIncludingRefundPairs() {
        val f=file("xlsx");val d=f.inputStream().use { WorkbookImportReader.read(it,f.name).first() };assertEquals(18,d.headerRow)
        val adapter=ImportAdapters.detect(d);assertEquals("wechat",adapter.id);val p=adapter.parse(d,ImportOptions(CsvColumnDetector.detect(d.headers)))
        assertTrue(p.problems.toString(),p.problems.isEmpty());assertEquals(158,p.records.size)
        assertEquals(127,p.records.count { it.direction==TransactionType.EXPENSE });assertEquals(18,p.records.count { it.direction==TransactionType.INCOME });assertEquals(7,p.records.count { it.direction==TransactionType.REFUND });assertEquals(6,p.records.count { it.direction==TransactionType.TRANSFER })
        assertEquals(BigDecimal("13533.82"),p.records.filter { it.direction==TransactionType.EXPENSE }.fold(BigDecimal.ZERO) { n,r->n+r.amount })
        assertEquals(BigDecimal("293.11"),p.records.filter { it.direction==TransactionType.REFUND }.fold(BigDecimal.ZERO) { n,r->n+r.amount })
        assertTrue(p.records.all { it.externalId.orEmpty().length>15 }); val detector=ImportDuplicateDetector(emptyList());assertTrue(p.records.all(detector::accept))
    }
    @Test fun providedAlipayGb18030All12Rows() {
        val f=file("csv");val d=f.inputStream().use { WorkbookImportReader.read(it,f.name).single() };assertEquals("GB18030",d.encoding)
        val adapter=ImportAdapters.detect(d);assertEquals("alipay",adapter.id);val p=adapter.parse(d,ImportOptions(CsvColumnDetector.detect(d.headers)))
        assertTrue(p.problems.toString(),p.problems.isEmpty());assertEquals(12,p.records.size);assertTrue(p.records.all { it.direction==TransactionType.EXPENSE })
        assertEquals(BigDecimal("8846.97"),p.records.fold(BigDecimal.ZERO) { n,r->n+r.amount });assertTrue(p.records.all { !it.externalId.orEmpty().contains('\t') })
    }
}
