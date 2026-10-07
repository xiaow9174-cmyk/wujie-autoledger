package com.autoledger.portability

import org.junit.Test
import org.junit.Assert.*
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class WorkbookImportReaderTest {
    private fun workbook(sheet:String,shared:String="",styles:String="",date1904:Boolean=false):ByteArray {
        val parts=mapOf("xl/workbook.xml" to "<workbook xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><workbookPr date1904=\"$date1904\"/><sheets><sheet name=\"账单\" r:id=\"rId1\"/></sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to "<Relationships><Relationship Id=\"rId1\" Target=\"worksheets/sheet1.xml\"/></Relationships>",
            "xl/worksheets/sheet1.xml" to "<worksheet><sheetData>$sheet</sheetData></worksheet>", "xl/sharedStrings.xml" to "<sst>$shared</sst>", "xl/styles.xml" to "<styleSheet>$styles</styleSheet>")
        val out=ByteArrayOutputStream(); ZipOutputStream(out).use { zip->parts.forEach { (name,xml)->zip.putNextEntry(ZipEntry(name));zip.write(xml.toByteArray());zip.closeEntry() } };return out.toByteArray()
    }
    private fun inline(ref:String,value:String)="<c r=\"$ref\" t=\"inlineStr\"><is><t>$value</t></is></c>"
    private val headers get()="<row r=\"1\">${inline("A1","时间")}${inline("B1","金额")}</row>"
    @Test fun inlineStringsAndSparseCells() { val d=WorkbookImportReader.read(workbook(headers+"<row r=\"2\">${inline("A2","2026-09-26")}<c r=\"B2\"><v>35.6</v></c>${inline("D2","备注")}</row>").inputStream(),"sample.xlsx").single();assertEquals("35.6",d.rows.single()[1]);assertEquals("",d.rows.single()[2]);assertEquals("账单",d.sheetName) }
    @Test fun sharedRichTextConcatenated() { val d=WorkbookImportReader.read(workbook(headers+"<row r=\"2\"><c r=\"A2\" t=\"s\"><v>0</v></c><c r=\"B2\"><v>1</v></c></row>","<si><r><t>2026-</t></r><r><t>09-26</t></r></si>").inputStream(),"x.xlsx").single();assertEquals("2026-09-26",d.rows.single()[0]) }
    @Test fun excelSerialDatesUseStyles() { val styles="<numFmts><numFmt numFmtId=\"164\" formatCode=\"yyyy-mm-dd hh:mm:ss\"/></numFmts><cellXfs><xf numFmtId=\"0\"/><xf numFmtId=\"164\"/></cellXfs>";val d=WorkbookImportReader.read(workbook(headers+"<row r=\"2\"><c r=\"A2\" s=\"1\"><v>46291.5</v></c><c r=\"B2\"><v>3</v></c></row>",styles=styles).inputStream(),"x.xlsx").single();assertEquals("2026-09-26 12:00:00",d.rows[0][0]) }
    @Test fun date1904Supported() {val d=WorkbookImportReader.read(workbook(headers+"<row r=\"2\"><c r=\"A2\" s=\"0\"><v>1.5</v></c></row>",styles="<cellXfs><xf numFmtId=\"14\"/></cellXfs>",date1904=true).inputStream(),"x.xlsx").single();assertEquals("1904-01-02 12:00:00",d.rows[0][0])}
    @Test fun formulasNeverExecuteOrMasqueradeAsAmounts() { val d=WorkbookImportReader.read(workbook(headers+"<row r=\"2\">${inline("A2","2026-09-26")}<c r=\"B2\"><f>1+2</f><v>3</v></c></row>").inputStream(),"x.xlsx").single(); val p=GenericCsvImportAdapter().parse(d,ImportOptions(CsvColumnDetector.detect(d.headers)));assertEquals(1,p.problems.size) }
    @Test fun rejectsOldXlsWithClearMessage() {val e=runCatching { WorkbookImportReader.read(byteArrayOf(0xD0.toByte(),0xCF.toByte(),0,0,0,0,0,0).inputStream(),"x.xls") }.exceptionOrNull();assertTrue(e?.message.orEmpty().contains(".xls"))}
    @Test fun rejectsNonWorkbookZip() {val out=ByteArrayOutputStream();ZipOutputStream(out).use { it.putNextEntry(ZipEntry("a.csv"));it.write("abc".toByteArray());it.closeEntry() };assertTrue(runCatching { WorkbookImportReader.read(out.toByteArray().inputStream(),"b.zip") }.isFailure)}
    @Test fun rejectsDoctype() {val bytes=workbook(headers+"<!DOCTYPE evil [<!ENTITY x 'oops'>]>");assertTrue(runCatching { WorkbookImportReader.read(bytes.inputStream(),"x.xlsx") }.isFailure)}
}
