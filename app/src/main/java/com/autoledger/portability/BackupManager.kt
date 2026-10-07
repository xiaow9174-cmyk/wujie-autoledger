package com.autoledger.portability

import androidx.room.withTransaction
import com.autoledger.data.local.AppDatabase
import com.autoledger.settings.AppSettingsRepository
import kotlinx.coroutines.flow.first

class BackupManager(private val db: AppDatabase, private val settings: AppSettingsRepository) {
    suspend fun snapshot(): BackupSnapshot {
        val configuration = settings.settings.first()
        return db.withTransaction {
            val dao = db.exchangeDao()
            val consistentSettings=db.restoredSettingsDao().get()?.let { BackupFormat.gson.fromJson(it.json,com.autoledger.settings.AppSettings::class.java) } ?: configuration
            BackupSnapshot(dao.transactions(), dao.pending(), dao.budgets(), dao.categoryRules(), dao.merchants(), dao.autoRules(), dao.budgetRules(), dao.triggers(), consistentSettings,
                // 用户长期积累的分类习惯是他自己的东西，必须跟着备份走；它只进完整备份，
                // 不会出现在普通账单 CSV 导出里。
                db.categoryLearningDao().all(),
                // 自定义分类同理：账单靠 customCategoryId 引用它，不一起备份的话
                // 恢复出来的账单会指向一个不存在的分类，显示成兜底的「其他」。
                db.customCategoryDao().all())
        }
    }
}
