package com.autoledger.portability

import java.io.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2

/** Android/JVM shared OOXML reader. No Excel runtime, network, formulas or broad storage access. */
object WorkbookImportReader {
    private const val MAX_BYTES = 64 * 1024 * 1024
    fun read(input: InputStream, name: String, encoding: String? = null): List<CsvImportDocument> {
        val stream = BufferedInputStream(input); stream.mark(8)
        val magic = ByteArray(8); val count=stream.read(magic); stream.reset()
        require(!(count >= 2 && magic[0] == 0xD0.toByte() && magic[1] == 0xCF.toByte())) { "暂不支持旧式 .xls 或密码加密工作簿；支持未加密的 .xlsx 和 CSV" }
        if(count >= 2 && magic[0] == 'P'.code.toByte() && magic[1] == 'K'.code.toByte()) return xlsx(stream,name)
        require(!name.endsWith(".xlsx",true) && !name.endsWith(".xls",true)) { "文件不是可读取的 XLSX 工作簿" }
        return listOf(CsvImportEngine.read(stream,name,encoding))
    }
    private fun xlsx(input:InputStream,name:String):List<CsvImportDocument> {
        val files=mutableMapOf<String,ByteArray>(); var total=0L; var entries=0
        ZipInputStream(input).use { zip ->
            while(true) {
                val entry=zip.nextEntry ?: break
                require(++entries <= 1000 && !entry.name.contains("..")) { "工作簿目录过大或无效" }
                val keep = entry.name in setOf("xl/workbook.xml","xl/_rels/workbook.xml.rels","xl/styles.xml","xl/sharedStrings.xml") || entry.name.matches(Regex("xl/worksheets/[^/]+\\.xml"))
                val out = if(keep) ByteArrayOutputStream() else null; val buffer=ByteArray(8192)
                while(true) { val n=zip.read(buffer); if(n<0) break; total+=n; require(total<=MAX_BYTES) { "工作簿解压后超过64MB，请按年份导出" }; out?.write(buffer,0,n) }
                if(out!=null) { require(entry.name !in files) { "工作簿重复条目" }; files[entry.name]=out.toByteArray() }
            }
        }
        require("xl/workbook.xml" in files) { "请选择 .xlsx 文件，不能直接选择账单 ZIP 压缩包" }
        val strings=mutableListOf<String>(); var shared=StringBuilder(); var inSharedText=false; var phonetic=false
        files["xl/sharedStrings.xml"]?.let { bytes -> xml(bytes,{ tag,_ -> when(tag) { "si" -> shared=StringBuilder(); "rPh" -> phonetic=true; "t" -> inSharedText=!phonetic } },{tag -> when(tag) {"t"->inSharedText=false;"rPh"->phonetic=false;"si"->{require(strings.size<500_000);strings.add(shared.toString())}} },{ text -> if(inSharedText) { shared.append(text); require(shared.length<=64_000) { "单元格内容过长" } } }) }
        val formats=mutableMapOf<Int,String>(); val styles=mutableListOf<Int>(); var inCellXfs=false
        files["xl/styles.xml"]?.let { xml(it,{tag,a -> when(tag) { "numFmt"->formats[a.getValue("numFmtId").toInt()]=a.getValue("formatCode");"cellXfs"->inCellXfs=true;"xf"->if(inCellXfs)styles.add(a.getValue("numFmtId")?.toIntOrNull() ?: 0) } },{if(it=="cellXfs")inCellXfs=false}) }
        val relations=mutableMapOf<String,String>()
        xml(requireNotNull(files["xl/_rels/workbook.xml.rels"]) { "工作簿关系文件缺失" },{tag,a -> if(tag=="Relationship" && a.getValue("TargetMode") != "External") { val target=a.getValue("Target"); relations[a.getValue("Id")]=if(target.startsWith("/"))target.removePrefix("/") else "xl/$target" } })
        val sheets=mutableListOf<Pair<String,String>>(); var date1904=false
        xml(files.getValue("xl/workbook.xml"),{tag,a -> when(tag) { "workbookPr"->date1904=a.getValue("date1904") in listOf("1","true");"sheet"->{ val id=(0 until a.length).firstOrNull { a.getLocalName(it)=="id" }?.let { a.getValue(it) }; if(a.getValue("state") !in listOf("hidden","veryHidden")) relations[id]?.let { sheets.add(a.getValue("name") to it) } } } })
        require(sheets.size<=30) { "工作簿超过30个工作表" }
        var totalRows=0
        return sheets.mapNotNull { (sheet,path) ->
            val bytes=files[path] ?: return@mapNotNull null
            val rows=mutableListOf<List<String>>(); var row=mutableListOf<String>(); var type=""; var style=0; var column=0; var value=StringBuilder(); var reading=false; var formula=false; var rowIndex=0
            xml(bytes,{tag,a -> when(tag) {
                "row"->{row=mutableListOf(); rowIndex=a.getValue("r")?.toIntOrNull() ?: rows.size+1; require(rowIndex<=100_100 && ++totalRows<=100_100) { "工作簿超过10万行" }}
                "c"->{ type=a.getValue("t").orEmpty(); style=a.getValue("s")?.toIntOrNull() ?: 0; column=a.getValue("r")?.takeWhile(Char::isLetter)?.fold(0) { n,c->n*26+(c.uppercaseChar()-'A'+1) }?.minus(1) ?: row.size; require(column in 0..127) { "工作表超过128列" };value=StringBuilder(); formula=false }
                "f"->formula=true
                "v","t"->reading=true
            } },{tag -> when(tag) {
                "v","t"->reading=false
                "c"->{ val raw=value.toString(); val cell=when { formula->"[公式单元格，请使用值]"; type=="s"->strings.getOrNull(raw.toIntOrNull() ?: -1) ?: error("共享文本索引无效"); type=="e"->"[Excel错误:$raw]"; type=="d"->raw.removeSuffix("Z").replace('T',' '); (type.isBlank()||type=="n") && raw.isNotBlank() -> numeric(raw,styles.getOrElse(style){0},formats,date1904);else->raw }; while(row.size<=column)row.add(""); row[column]=cell }
                "row"->{while(rows.size<rowIndex-1)rows.add(emptyList()); rows.add(row)}
            } },{text -> if(reading) { value.append(text);require(value.length<=64_000) { "单元格内容过长" } } })
            if(rows.none { it.any(String::isNotBlank) }) null else {
                val header=CsvColumnDetector.findHeader(rows)
                CsvImportDocument(name,rows[header].map(String::trim),rows.drop(header+1).filterNot { it.all(String::isBlank) },header+1,"XLSX",sheet)
            }
        }.sortedByDescending { val m=CsvColumnDetector.detect(it.headers); (if(ImportField.TIME in m && ImportField.AMOUNT in m) 100 else 0) + (if(ImportAdapters.detect(it).id!="csv") 20 else 0) + (if(it.sheetName.orEmpty().contains("账单")) 1 else 0) }.also { require(it.isNotEmpty()) { "工作簿没有可读取的工作表" } }
    }
    private fun numeric(raw:String,formatId:Int,formats:Map<Int,String>,date1904:Boolean):String {
        val number=raw.toBigDecimalOrNull() ?: return raw
        require(number.precision()<80 && kotlin.math.abs(number.scale())<100) { "单元格数值超出范围" }
        val format=formats[formatId].orEmpty().replace(Regex("\"[^\"]*\"|\\\\.|\\[[^]]*]"),"").lowercase()
        val isDate=formatId in 14..22 || formatId in 27..36 || formatId in 45..47 || formatId in 50..58 || (format.contains('y') && format.contains('d'))
        if(!isDate) return number.stripTrailingZeros().toPlainString()
        return runCatching {
            val days=number.setScale(0,RoundingMode.FLOOR).longValueExact()
            require(days in 0..2_958_465 && (date1904 || days!=60L))
            val seconds=number.subtract(BigDecimal(days)).multiply(BigDecimal(86400)).setScale(0,RoundingMode.HALF_UP).longValueExact()
            val epoch=if(date1904)LocalDate.of(1904,1,1) else LocalDate.of(1899,12,31)
            epoch.plusDays(if(!date1904 && days>60)days-1 else days).atStartOfDay().plusSeconds(seconds).format(DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss"))
        }.getOrElse { "[Excel日期无效]" }
    }
    private fun xml(bytes:ByteArray,start:(String,Attributes)->Unit,end:(String)->Unit={},text:(String)->Unit={}) {
        val factory=SAXParserFactory.newInstance().apply { isNamespaceAware=true }
        listOf("http://xml.org/sax/features/external-general-entities","http://xml.org/sax/features/external-parameter-entities","http://apache.org/xml/features/nonvalidating/load-external-dtd").forEach { runCatching { factory.setFeature(it,false) } }
        val handler=object:DefaultHandler2() {
            override fun startDTD(name:String?,publicId:String?,systemId:String?) { throw SAXException("不支持包含DTD的工作簿") }
            override fun resolveEntity(publicId:String?,systemId:String?):InputSource { throw SAXException("禁止外部XML引用") }
            override fun startElement(uri:String?,localName:String,qName:String?,attributes:Attributes) { start(localName,attributes) }
            override fun endElement(uri:String?,localName:String,qName:String?) { end(localName) }
            override fun characters(ch:CharArray,offset:Int,length:Int) { text(String(ch,offset,length)) }
        }
        factory.newSAXParser().xmlReader.apply { contentHandler=handler; entityResolver=handler; setProperty("http://xml.org/sax/properties/lexical-handler",handler) }.parse(InputSource(bytes.inputStream()))
    }
}
