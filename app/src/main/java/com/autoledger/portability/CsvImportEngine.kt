package com.autoledger.portability

import com.autoledger.data.model.TransactionType
import com.autoledger.util.Fingerprint
import com.autoledger.util.MoneyParser
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

data class CsvImportDocument(val fileName: String, val headers: List<String>, val rows: List<List<String>>, val headerRow: Int, val encoding: String, val sheetName: String? = null)
data class ImportOptions(val mapping: Map<ImportField, Int>, val directionOverride: TransactionType? = null)

interface ImportAdapter {
    val id: String
    val label: String
    val supportNote: String
    fun canHandle(document: CsvImportDocument): Boolean
    fun parse(document: CsvImportDocument, options: ImportOptions): ImportPreview
}

open class GenericCsvImportAdapter(override val id: String = "csv", override val label: String = "通用 CSV") : ImportAdapter {
    override val supportNote = "读取 Excel / CSV 账单；识别后可调整时间、金额、方向和分类映射。"
    override fun canHandle(document: CsvImportDocument) = document.headers.size >= 2
    override fun parse(document: CsvImportDocument, options: ImportOptions) = CsvImportEngine.parse(document, options, id)
}

object CsvImportEngine {
    fun read(input: InputStream, name: String, encoding: String? = null): CsvImportDocument {
        val bytes = input.readBytesBounded(32 * 1024 * 1024)
        require(bytes.isNotEmpty()) { "文件为空" }
        fun decode(charset: String) = Charset.forName(charset).newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        val selected = encoding ?: if(runCatching { decode("UTF-8") }.isSuccess) "UTF-8" else "GB18030"
        val text = runCatching { decode(selected) }.getOrElse { error("无法按 $selected 解码，请重新选择文件编码") }
        require('\u0000' !in text && '\uFFFD' !in text) { "文件编码不支持，或文件不是 CSV；请导出 UTF-8 CSV" }
        val rows = CsvCodec.read(text.reader())
        require(rows.isNotEmpty()) { "CSV 没有记录" }
        val header = CsvColumnDetector.findHeader(rows)
        return CsvImportDocument(name, rows[header].map { it.trim() }, rows.drop(header + 1), header + 1, selected)
    }
    fun parse(doc: CsvImportDocument, options: ImportOptions, source: String,
              rowDirection: ((List<String>, Map<ImportField, Int>) -> TransactionType?)? = null,
              rowProblem: ((List<String>, Map<ImportField, Int>) -> String?)? = null,
              zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): ImportPreview {
        val map = options.mapping
        require(ImportField.TIME in map && ImportField.AMOUNT in map) { "请映射时间和金额列" }
        require(map.values.all { it in doc.headers.indices }) { "字段映射超出文件列数" }
        val records = ArrayList<CanonicalImportTransaction>(); val problems = ArrayList<ImportProblem>(); val warnings = linkedSetOf<String>()
        if(doc.encoding != "UTF-8" && doc.sheetName == null) warnings.add("当前编码 ${doc.encoding}，请核对中文；如乱码可返回重选编码")
        doc.rows.forEachIndexed { index, row ->
            fun cell(field: ImportField) = map[field]?.let { row.getOrNull(it)?.trim()?.removePrefix("\uFEFF") }.orEmpty()
            try {
                rowProblem?.invoke(row,map)?.let { error(it) }
                val time = requireNotNull(ImportDateParser.parse(cell(ImportField.TIME),zone)) { "日期格式无法识别" }
                val signed = requireNotNull(MoneyParser.parseImportAmount(cell(ImportField.AMOUNT))) { "金额为空或格式无效（仅支持人民币）" }
                require(signed.signum() != 0) { "金额为零，不生成账单" }
                val supplied = cell(ImportField.DIRECTION)
                val direction = rowDirection?.invoke(row,map) ?: direction(supplied) ?: options.directionOverride ?: if(supplied.isBlank()) {
                    warnings.add("无方向的记录按金额正负推断：负数支出、正数收入，请确认是否符合源文件约定")
                    if(signed.signum() < 0) TransactionType.EXPENSE else TransactionType.INCOME
                } else error("方向“$supplied”需要确认，请在映射页指定未知方向或修正文件")
                val merchant = cell(ImportField.MERCHANT).takeIf { it.isNotBlank() && it != "/" }
                val external = cell(ImportField.EXTERNAL_ID).takeIf { it.isNotBlank() && it != "/" && it != "-" }
                val fingerprint = if(external != null) "import:${Fingerprint.of(source, external, direction.name)}" else "import:${ImportIdentity.content(time, signed.abs(), direction, merchant)}"
                records.add(CanonicalImportTransaction(external,time,signed.abs(),direction,merchant,
                    cell(ImportField.CATEGORY).takeIf(String::isNotBlank),cell(ImportField.NOTE).takeIf(String::isNotBlank),
                    cell(ImportField.SOURCE).ifBlank { source },cell(ImportField.DESCRIPTION).takeIf(String::isNotBlank),source,fingerprint))
            } catch(e: IllegalArgumentException) { problems.add(ImportProblem(doc.headerRow + index + 1, e.message ?: "无效交易行")) }
            catch(e: IllegalStateException) { problems.add(ImportProblem(doc.headerRow + index + 1, e.message ?: "无效交易行")) }
        }
        return ImportPreview(records, problems, warnings.toList())
    }
    fun direction(value: String): TransactionType? = when(value.trim().lowercase()) {
        "支出", "expense" -> TransactionType.EXPENSE
        "收入", "income" -> TransactionType.INCOME
        "退款", "refund" -> TransactionType.REFUND
        "转账", "transfer", "不计收支", "不计入收支", "/" -> TransactionType.TRANSFER
        else -> null
    }
}

private fun InputStream.readBytesBounded(limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
    while(true) { val count=read(buffer); if(count < 0) break; require(output.size().toLong() + count <= limit) { "CSV 超过32MB，请按年份拆分" }; output.write(buffer,0,count) }
    return output.toByteArray()
}
