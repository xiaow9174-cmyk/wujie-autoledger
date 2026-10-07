package com.autoledger.portability

import androidx.room.withTransaction
import com.autoledger.data.local.AppDatabase

data class RestoreResult(val inserted: Int, val skipped: Int)

/** All writes, ID remapping, and effective settings switch share one Room transaction. */
class BackupRestoreManager(private val db: AppDatabase) {
    suspend fun restore(document: BackupDocument, restoreSettings: Boolean = true, checkpoint: () -> Unit = {}): RestoreResult {
        val s = document.snapshot
        BackupFormat.validate(s)
        return db.withTransaction {
            val dao = db.exchangeDao()
            var inserted = 0; var skipped = 0
            val existingTx = dao.transactions().associateBy { it.fingerprint }.toMutableMap()
            // 先恢复自定义分类，建好 oldId → newId 映射，账单才能跟着改。
            // 名字唯一（且大小写不敏感），所以同名即同一个分类；ID 不敢照搬——
            // 合并恢复时本机可能已经有 id 1 的别的分类了。
            val customDao = db.customCategoryDao()
            val existingByName = customDao.all().associateBy { it.name.lowercase() }
            val customIds = mutableMapOf<Long, Long>()
            s.customCategories.forEach { row ->
                customIds[row.id] = existingByName[row.name.lowercase()]?.id
                    ?: customDao.insert(row.copy(id = 0))
            }
            val txIds = mutableMapOf<Long, Long>()
            val newIds = mutableSetOf<Long>()
            s.transactions.forEach { row ->
                val old = existingTx[row.fingerprint]
                if (old != null) { txIds[row.id] = old.id; skipped++ }
                else {
                    val safe = row.copy(id=0, relatedTransactionId=null, rawNotificationText="", sourceNotificationKey="", sourceNotificationId=0,
                        // 备份里的自定义分类 id 是**那台设备上的** id，合并恢复时本机可能有
                        // 完全不同的一套；直接搬过来就会指到别的分类上。
                        customCategoryId = row.customCategoryId?.let { customIds[it] })
                    val id = dao.insertTransaction(safe); txIds[row.id] = id; newIds.add(row.id)
                    existingTx[row.fingerprint] = safe.copy(id=id); inserted++
                }
            }
            s.transactions.filter { it.id in newIds }.forEach { row -> dao.link(txIds.getValue(row.id), row.relatedTransactionId?.let { txIds.getValue(it) }) }
            val pendingKeys = dao.pending().map { it.fingerprint }.toMutableSet()
            s.pending.forEach { row -> if (row.fingerprint !in existingTx && pendingKeys.add(row.fingerprint)) dao.insertPending(row.copy(id=0, rawNotificationText="", sourceNotificationKey="", sourceNotificationId=0)) }
            val months = dao.budgets().map { it.yearMonth }.toMutableSet()
            s.budgets.forEach { if(months.add(it.yearMonth)) dao.insertBudget(it.copy(id=0)) }
            val ruleKeys = dao.categoryRules().map { it.amountText to it.timeBucket }.toMutableSet()
            s.categoryRules.forEach { if(ruleKeys.add(it.amountText to it.timeBucket)) dao.insertRule(it.copy(id=0)) }
            val merchants = dao.merchants().map { it.merchantNormalized }.toMutableSet()
            s.merchants.forEach { if(merchants.add(it.merchantNormalized)) dao.insertMerchant(it.copy(id=0)) }
            val autoKeys = dao.autoRules().map { it.copy(id=0) }.toMutableSet()
            s.autoRules.forEach { if(autoKeys.add(it.copy(id=0))) dao.insertAutoRule(it.copy(id=0)) }
            val alertRules = dao.budgetRules().associateBy { it.copy(id=0) }.toMutableMap()
            val alertIds = mutableMapOf<Long, Long>()
            s.budgetRules.forEach { row ->
                val key = row.copy(id=0)
                val id = alertRules[key]?.id ?: dao.insertBudgetRule(key).also { alertRules[key] = key.copy(id=it) }
                alertIds[row.id] = id
            }
            val triggerKeys = dao.triggers().map { it.ruleId to it.yearMonth }.toMutableSet()
            s.triggers.forEach { row -> val id = alertIds.getValue(row.ruleId); if(triggerKeys.add(id to row.yearMonth)) dao.insertTrigger(row.copy(id=0, ruleId=id)) }
            // 学习证据挂在账单上，而账单 ID 在合并恢复时会被重映射——证据必须跟着换成新 ID，
            // 否则它会指向本机另一笔无关的账单，用别人的习惯给这笔账分类。
            val learningDao = db.categoryLearningDao()
            val learningKeys = learningDao.transactionIds().toMutableSet()
            s.learning.forEach { row ->
                val mapped = if (row.transactionId < 0) row.transactionId else txIds[row.transactionId]
                // 正值却找不到对应账单：备份内部不一致，宁可丢掉这条，也不要瞎指一个 ID。
                if (mapped != null && learningKeys.add(mapped)) learningDao.insert(row.copy(id = 0, transactionId = mapped))
            }
            checkpoint() // Fault injection proves rollback after entity writes.
            if(restoreSettings) db.restoredSettingsDao().put(RestoredSettings(json=BackupFormat.gson.toJson(s.settings)))
            RestoreResult(inserted, skipped)
        }
    }
}
