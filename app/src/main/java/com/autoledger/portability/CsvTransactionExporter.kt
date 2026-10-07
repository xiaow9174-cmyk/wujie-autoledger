package com.autoledger.portability

import com.autoledger.data.local.CustomCategoryEntity
import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.CategoryOption
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object CsvTransactionExporter {
    val columns = listOf("交易时间", "交易方向", "金额", "分类", "商户/对方", "来源", "备注", "记账方式", "创建时间")
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    fun date(time: Long): String = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(formatter)
    /**
     * 导出分类列。
     *
     * 自定义分类的账单必须导出**它的名字**，而不是兜底的「其他」或 `customCategoryId=17`——
     * CSV 是给别人看的，这一列写 id 或兜底值等于没写。
     */
    fun write(
        rows: List<TransactionEntity>,
        output: OutputStream,
        customCategories: List<CustomCategoryEntity> = emptyList(),
    ) {
        val customIndex = CategoryOption.customIndex(customCategories)
        val writer = output.writer(Charsets.UTF_8)
        writer.write("\uFEFF")
        CsvCodec.writeRow(writer, columns)
        rows.forEach { row ->
            CsvCodec.writeRow(writer, listOf(date(row.occurredAt), row.transactionType.name,
                row.amount.toPlainString(), CategoryOption.forTransaction(row, customIndex)?.name.orEmpty(), row.merchant.orEmpty(),
                sourceLabel(row.sourcePackage), row.note.orEmpty(),
                if (row.sourcePackage == "manual") "手动" else if (row.sourcePackage.startsWith("import:")) "导入" else "自动",
                date(row.createdAt)))
        }
        writer.flush()
    }
    /** 来源列：与界面共用同一份「包名 → 可读名称」映射，不在导出侧再维护一份。 */
    fun sourceLabel(source: String) = com.autoledger.notification.SourceName.forExport(source)
}
