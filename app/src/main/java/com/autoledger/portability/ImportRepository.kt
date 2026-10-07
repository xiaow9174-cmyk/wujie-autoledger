package com.autoledger.portability

import androidx.room.withTransaction
import com.autoledger.classify.MerchantCategoryPreference
import com.autoledger.classify.TransactionClassifier
import com.autoledger.classify.AutoCategoryRuleMatcher
import com.autoledger.data.local.*
import com.autoledger.data.model.*
import java.util.UUID

data class ImportResult(val inserted: Int, val duplicates: Int)

class ImportRepository(private val db: AppDatabase) {
    suspend fun duplicates(rows: List<CanonicalImportTransaction>): Int {
        val detector = ImportDuplicateDetector(db.exchangeDao().transactions())
        return rows.count { !detector.accept(it) }
    }

    /**
     * 批量写入导入的账单。
     *
     * **导入永远不产生学习证据。** 文件里的分类是别人/别的 App 给的，不是这位用户当下的判断；
     * 把一百行「餐饮」直接喂进学习表，等于伪造一百次用户选择，系统会立刻以为自己很懂他。
     * 只有用户导入之后又亲手改过某一笔，那一笔才会成为证据（走 [com.autoledger.data.repository.TransactionRepository]）。
     *
     * [useLearnedCategories] 为 true 时**读**用户已养成的习惯来补全没有分类的行——
     * 读是安全的，也是用户期望的（「它应该认得我常去的店」）。用户关掉学习开关时传 false。
     */
    suspend fun import(rows: List<CanonicalImportTransaction>, skipDuplicates: Boolean,
                       categories: Map<String,Category?>,
                       useLearnedCategories: Boolean = true,
                       progress: (Int,Int) -> Unit = { _,_ -> }, checkpoint: () -> Unit = {}): ImportResult = db.withTransaction {
        val dao = db.exchangeDao(); val detector = ImportDuplicateDetector(dao.transactions())
        val rules=dao.categoryRules(); val autoRules=dao.autoRules()
        val learned = if (useLearnedCategories)
            MerchantCategoryPreference.index(MerchantCategoryPreference.from(db.categoryLearningDao().counts()))
        else emptyMap()
        var inserted=0; var skipped=0
        rows.forEachIndexed { index, row ->
            val unique=detector.accept(row)
            if(!unique && skipDuplicates) skipped++ else {
                val categoryName=row.categoryName
                val suggestion = if(categoryName == null) TransactionClassifier.suggest(
                    amount = row.amount,
                    occurredAt = row.dateTime,
                    rules = rules,
                    merchant = row.merchant,
                    keywordText = listOfNotNull(row.merchant,row.rawDescription,row.note).joinToString(" "),
                    autoRules = autoRules,
                    subject = AutoCategoryRuleMatcher.Subject(row.source.orEmpty(),row.merchant.orEmpty(),row.rawDescription.orEmpty(),row.direction),
                    lowerLayers = row.direction == TransactionType.EXPENSE,
                    direction = row.direction,
                    learnedPreferences = learned,
                ) else null
                val category = if(categoryName != null) if(categories.containsKey(categoryName)) categories[categoryName] else ImportCategoryMapper.match(categoryName) else suggestion?.category
                dao.insertTransaction(TransactionEntity(amount=row.amount,transactionType=row.direction,merchant=row.merchant,
                    occurredAt=row.dateTime,sourcePackage="import:${row.originalSource}",sourceNotificationKey="",sourceNotificationId=0,
                    rawNotificationText="",category=category,userConfirmed=categoryName != null && category != null,
                    categoryOrigin=if(categoryName != null && category != null) "USER" else suggestion?.origin ?: "NONE",
                    note=listOfNotNull(row.note,row.rawDescription?.takeIf { it != row.note }).joinToString(" · ").takeIf(String::isNotBlank),
                    fingerprint=if(unique) row.importFingerprint else "${row.importFingerprint}:${UUID.randomUUID()}",createdAt=System.currentTimeMillis()))
                inserted++
            }
            if(index % 200 == 0 || index == rows.lastIndex) progress(index+1,rows.size)
        }
        checkpoint()
        ImportResult(inserted,skipped)
    }
}
