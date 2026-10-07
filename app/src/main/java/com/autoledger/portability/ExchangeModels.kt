package com.autoledger.portability

import com.autoledger.data.model.Category
import com.autoledger.data.model.TransactionType
import com.autoledger.util.Fingerprint
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId

data class ExchangeRange(val start: LocalDate, val endInclusive: LocalDate) {
    init { require(!endInclusive.isBefore(start)) { "结束日期不能早于开始日期" } }
    fun startMillis() = start.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    fun endMillis() = endInclusive.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

data class CanonicalImportTransaction(
    val externalId: String?, val dateTime: Long, val amount: BigDecimal,
    val direction: TransactionType, val merchant: String?, val categoryName: String?,
    val note: String?, val source: String?, val rawDescription: String?,
    val originalSource: String, val importFingerprint: String,
)

data class ImportProblem(val row: Int, val reason: String)
data class ImportPreview(
    val records: List<CanonicalImportTransaction>, val problems: List<ImportProblem>,
    val warnings: List<String> = emptyList(),
)

object ImportIdentity {
    fun content(time: Long, amount: BigDecimal, direction: TransactionType, merchant: String?) =
        Fingerprint.of((time / 1000).toString(), amount.stripTrailingZeros().toPlainString(), direction.name,
            merchant.orEmpty().trim().lowercase().replace(Regex("\\s+"), " "))
}

object ImportCategoryMapper {
    fun match(name: String?): Category? {
        val value = name?.trim().orEmpty()
        return Category.entries.firstOrNull { it.label == value || it.name.equals(value, true) }
            ?: when (value) { "餐饮美食" -> Category.FOOD; "交通出行" -> Category.TRANSPORT; "教育培训" -> Category.EDUCATION; "医疗健康" -> Category.MEDICAL; "文化休闲", "休闲娱乐" -> Category.ENTERTAINMENT; "服饰装扮", "日用百货" -> Category.SHOPPING; "数码电器" -> Category.DIGITAL; "住房物业" -> Category.HOUSING; else -> null }
    }
}
