package com.autoledger.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        DebugNotificationEntity::class,
        TransactionEntity::class,
        CategoryRuleEntity::class,
        PendingTransactionEntity::class,
        MerchantCategoryEntity::class,
        CategoryLearningEventEntity::class,
        CustomCategoryEntity::class,
        AutoCategoryRuleEntity::class,
        BudgetEntity::class,
        BudgetAlertRuleEntity::class,
        AlertTriggerEntity::class,
        com.autoledger.portability.RestoredSettings::class,
        DebugLogMetaEntity::class,
    ],
    version = 15,
    exportSchema = true,
)
@TypeConverters(
    BigDecimalConverter::class,
    CategoryConverters::class,
    BudgetConverters::class,
    AutoCategoryConverters::class,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun exchangeDao(): com.autoledger.portability.ExchangeDao
    abstract fun restoredSettingsDao(): com.autoledger.portability.RestoredSettingsDao

    abstract fun debugNotificationDao(): DebugNotificationDao

    abstract fun debugLogMetaDao(): DebugLogMetaDao

    abstract fun transactionDao(): TransactionDao

    abstract fun categoryRuleDao(): CategoryRuleDao

    abstract fun pendingTransactionDao(): PendingTransactionDao

    abstract fun merchantCategoryDao(): MerchantCategoryDao

    abstract fun categoryLearningDao(): CategoryLearningDao

    abstract fun customCategoryDao(): CustomCategoryDao

    abstract fun autoCategoryRuleDao(): AutoCategoryRuleDao

    abstract fun budgetDao(): BudgetDao

    abstract fun budgetAlertRuleDao(): BudgetAlertRuleDao

    abstract fun alertTriggerDao(): AlertTriggerDao

    companion object {
        private const val DB_NAME = "autoledger.db"

        /**
         * v2 新增 `transactions` 表。
         *
         * 这段 DDL 必须和 Room 依据实体生成的预期 schema 完全等价，否则升级时 Room 会在校验阶段
         * 抛 `IllegalStateException` 并让 App 起不来。表名、列名、可空性、默认值、索引名
         * （Room 的命名规则是 `index_<表名>_<列名>`）都要对上。
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `transactions` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`amount` TEXT NOT NULL, " +
                        "`merchant` TEXT, " +
                        "`occurredAt` INTEGER NOT NULL, " +
                        "`sourcePackage` TEXT NOT NULL, " +
                        "`sourceNotificationKey` TEXT NOT NULL, " +
                        "`sourceNotificationId` INTEGER NOT NULL, " +
                        "`rawNotificationText` TEXT NOT NULL, " +
                        "`fingerprint` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_transactions_fingerprint` " +
                        "ON `transactions` (`fingerprint`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_transactions_occurredAt` " +
                        "ON `transactions` (`occurredAt`)"
                )
            }
        }

        /**
         * v3 给交易加上分类，并新建分类规则表。
         *
         * `userConfirmed` 声明了 `@ColumnInfo(defaultValue = "0")`，所以这里的 ALTER 也必须带
         * `DEFAULT 0`——Room 会把实际默认值和预期默认值逐列比对，SQLite 又要求 NOT NULL 加列
         * 时必须给默认值，两边必须一致。
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `category` TEXT")
                db.execSQL(
                    "ALTER TABLE `transactions` ADD COLUMN `userConfirmed` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `category_rules` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`amountText` TEXT NOT NULL, " +
                        "`timeBucket` TEXT NOT NULL, " +
                        "`category` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "`index_category_rules_amountText_timeBucket` " +
                        "ON `category_rules` (`amountText`, `timeBucket`)"
                )
            }
        }

        /** v4 记录分类的来源，用来区分「规则推测」与「用户确认」以及旧版数据。 */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `transactions` ADD COLUMN `categoryOrigin` TEXT NOT NULL DEFAULT 'LEGACY'"
                )
            }
        }

        /**
         * v5 给调试日志补上取证字段。
         *
         * 全部是加列，不动既有数据。`flags` 与 `isGroupSummary` 是 NOT NULL，所以必须带
         * `DEFAULT 0`，理由同 v3 的 `userConfirmed`：Room 逐列比对默认值，缺了就在启动时崩。
         *
         * 已有行拿到的是 `flags = 0`（不是聚合摘要）——这是**推定值**，不是观测值。
         * 老行本来就没记过 flags，没有任何办法还原，只能这样。好在老行都是开发期的调试数据，
         * 真机取证要的是升级之后新收到的通知。
         */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `debug_notification` ADD COLUMN `flags` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `debug_notification` " +
                        "ADD COLUMN `isGroupSummary` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL("ALTER TABLE `debug_notification` ADD COLUMN `notificationGroup` TEXT")
                db.execSQL("ALTER TABLE `debug_notification` ADD COLUMN `groupKey` TEXT")
                db.execSQL("ALTER TABLE `debug_notification` ADD COLUMN `channelId` TEXT")
                db.execSQL("ALTER TABLE `debug_notification` ADD COLUMN `summaryText` TEXT")
                db.execSQL("ALTER TABLE `debug_notification` ADD COLUMN `infoText` TEXT")
                db.execSQL("ALTER TABLE `debug_notification` ADD COLUMN `formattedText` TEXT")
                db.execSQL("ALTER TABLE `debug_notification` ADD COLUMN `aggregatedCount` INTEGER")
            }
        }

        /**
         * v6 新增待确认表，并给账单加上交易类型列。
         *
         * `transactionType` 是 NOT NULL，必须带 `DEFAULT 'EXPENSE'`：加这一列之前能入账的只有支出，
         * 老行标为支出是当时唯一可能的值。这是**推定值**，不是观测值，但没有别的选择。
         *
         * 待确认表单独建，不复用 `transactions`：「这是不是一笔交易」和「分类有没有确认」
         * 是两件事，混成一个 boolean 之后「待确认金额」就没法统计了。
         */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `transactions` ADD COLUMN `transactionType` TEXT NOT NULL DEFAULT 'EXPENSE'"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `pending_transactions` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`fingerprint` TEXT NOT NULL, " +
                        "`amount` TEXT, " +
                        "`transactionType` TEXT, " +
                        "`merchant` TEXT, " +
                        "`occurredAt` INTEGER NOT NULL, " +
                        "`reason` TEXT NOT NULL, " +
                        "`parserId` TEXT NOT NULL, " +
                        "`parserVersion` INTEGER NOT NULL, " +
                        "`sourcePackage` TEXT NOT NULL, " +
                        "`sourceNotificationKey` TEXT NOT NULL, " +
                        "`sourceNotificationId` INTEGER NOT NULL, " +
                        "`rawNotificationText` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_pending_transactions_fingerprint` " +
                        "ON `pending_transactions` (`fingerprint`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_transactions_occurredAt` " +
                        "ON `pending_transactions` (`occurredAt`)"
                )
            }
        }

        /**
         * v7 为手动记账与退款关联预留字段。
         *
         * `note` 给手动记账的备注；自动记账保持 null——通知原文已在 `rawNotificationText`，
         * 参考项目把原文塞进用户备注字段的做法会污染数据（研究报告第 6.3 节）。
         * `relatedTransactionId` 是退款的关联预留。两者都可空，ALTER 不需要默认值。
         */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `note` TEXT")
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `relatedTransactionId` INTEGER")
            }
        }

        /**
         * v8 新增预算体系三张表：按月预算覆盖、预警规则、触发历史。
         * 全部是新表，不动既有数据；金额继续走字符串转换器。
         * 预警枚举的转换在 [BudgetConverters]。
         */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `budgets` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`yearMonth` TEXT NOT NULL, " +
                        "`amount` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_budgets_yearMonth` " +
                        "ON `budgets` (`yearMonth`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `budget_alert_rules` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`enabled` INTEGER NOT NULL, " +
                        "`thresholdType` TEXT NOT NULL, " +
                        "`thresholdPercent` INTEGER, " +
                        "`thresholdAmount` TEXT, " +
                        "`dayLimit` INTEGER, " +
                        "`messageTemplate` TEXT NOT NULL, " +
                        "`repeatPolicy` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `alert_trigger_history` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`ruleId` INTEGER NOT NULL, " +
                        "`yearMonth` TEXT NOT NULL, " +
                        "`triggeredAt` INTEGER NOT NULL, " +
                        "`expenseAtTrigger` TEXT NOT NULL, " +
                        "`message` TEXT NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_alert_trigger_history_ruleId_yearMonth` " +
                        "ON `alert_trigger_history` (`ruleId`, `yearMonth`)"
                )
            }
        }

        /**
         * v9 新增历史商户 → 分类映射（分类反馈学习）。
         *
         * 纯新增表，**不动既有数据**：老账的分类一个都不会被改写。学习只影响之后的交易——
         * 新规则让历史记录集体改分类不是「学习」，是篡改。
         */
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `merchant_category` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`merchantNormalized` TEXT NOT NULL, " +
                        "`category` TEXT NOT NULL, " +
                        "`hitCount` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_merchant_category_merchantNormalized` " +
                        "ON `merchant_category` (`merchantNormalized`)"
                )
            }
        }

        /**
         * v10 新增自动归类规则表。
         *
         * **纯新增表**：不碰既有数据，也不改任何已有列——用户的账单、分类、商户映射、
         * 预算规则在升级后一条都不会变。这类「用户主动配置」的表用正常迁移建出来即可，
         * 不需要 destructive fallback，也绝不能用。
         */
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `auto_category_rules` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`matchField` TEXT NOT NULL, " +
                        "`matchType` TEXT NOT NULL, " +
                        "`matchValue` TEXT NOT NULL, " +
                        "`transactionDirection` TEXT NOT NULL, " +
                        "`targetCategoryId` TEXT NOT NULL, " +
                        "`enabled` INTEGER NOT NULL, " +
                        "`priority` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL)"
                )
            }
        }

        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS restored_settings (id INTEGER NOT NULL, json TEXT NOT NULL, PRIMARY KEY(id))")
            }
        }
        /**
         * v12 新增分类学习证据表，并把旧的 `merchant_category` 计数迁进来。
         *
         * **纯新增表 + 数据搬运，不动任何既有表**：账单、分类、规则、预算、调试日志一条不改，
         * 老的 `merchant_category` 也原样保留（备份/恢复仍按旧结构读写，不需要格式变更）。
         *
         * 迁移的两个推定值，都写在这里以免以后被当成观测值：
         *
         * 1. **方向一律记 EXPENSE**。旧表没有方向列，而当时的映射对收入/支出都生效。
         *    收窄到支出只会让学习结果**少匹配**（收入侧要重新学），不会把支出习惯套到收入上——
         *    这正是引入方向维度要修的问题。支出也是自动记账的主场景。
         * 2. **`hitCount` 视作 `hitCount` 条独立证据**。旧表每次用户确认/修改都 +1，
         *    理论上同一笔账单反复改会被重复计数；但旧结构没有留下 transactionId，
         *    无从还原，只能按旧表自己的说法搬运。搬运后的证据行使用负的合成
         *    transactionId，与真实账单 ID（自增、从 1 起）不会冲突。
         */
        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `category_learning_events` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`transactionId` INTEGER NOT NULL, " +
                        "`merchantNormalized` TEXT NOT NULL, " +
                        "`direction` TEXT NOT NULL, " +
                        "`category` TEXT NOT NULL, " +
                        "`evidenceSource` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_category_learning_events_transactionId` " +
                        "ON `category_learning_events` (`transactionId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS " +
                        "`index_category_learning_events_merchantNormalized_direction` " +
                        "ON `category_learning_events` (`merchantNormalized`, `direction`)"
                )
                val hasLegacy = db.query(
                    "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'merchant_category'",
                ).use { it.moveToFirst() }
                if (!hasLegacy) return
                var synthetic = -1L
                db.query(
                    "SELECT merchantNormalized, category, hitCount, createdAt, updatedAt FROM merchant_category",
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val merchant = cursor.getString(0)
                        val category = cursor.getString(1)
                        val hits = cursor.getInt(2).coerceIn(1, SEED_HIT_CAP)
                        val createdAt = cursor.getLong(3)
                        val updatedAt = cursor.getLong(4)
                        repeat(hits) {
                            db.execSQL(
                                "INSERT INTO category_learning_events " +
                                    "(transactionId, merchantNormalized, direction, category, evidenceSource, createdAt, updatedAt) " +
                                    "VALUES (?, ?, 'EXPENSE', ?, 'MIGRATED', ?, ?)",
                                arrayOf(synthetic--, merchant, category, createdAt, updatedAt),
                            )
                        }
                    }
                }
            }

            /** 单个商户最多搬这么多条，防止异常计数把表撑大。 */
            private val SEED_HIT_CAP = 100
        }


        /**
         * v13 自定义分类。
         *
         * **纯新增**：建 `custom_categories` 表 + 给 `transactions` 加一列可空的
         * `customCategoryId` 和对应索引。既有账单的 `category` 枚举值一个都没动，
         * 所以升级后老账单读出来和升级前一模一样——这正是「并行一层而不是改枚举」要的效果。
         *
         * 新列可空且不带默认值：SQLite 的 `ADD COLUMN` 对可空列必须给默认值，
         * 不写就是 NULL；`@ColumnInfo` 也没声明默认值，Room 逐列比对时两边都为空才一致。
         */
        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `custom_categories` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`iconKey` TEXT NOT NULL, " +
                        "`tintKey` TEXT NOT NULL, " +
                        "`sortOrder` INTEGER NOT NULL, " +
                        "`enabled` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_custom_categories_name` " +
                        "ON `custom_categories` (`name`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_custom_categories_sortOrder` " +
                        "ON `custom_categories` (`sortOrder`)"
                )
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `customCategoryId` INTEGER")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_transactions_customCategoryId` " +
                        "ON `transactions` (`customCategoryId`)"
                )
            }
        }

        /**
         * v14 记录「用户亲手改过这笔账的商户字段」。
         *
         * 纯加列，`NOT NULL` 必须带 `DEFAULT 0`（理由同 v3 的 `userConfirmed`：Room 逐列比对默认值）。
         * 老行拿到 0，语义是「可以自动补商户」——这正是 v14 之前的实际行为，所以不是编的。
         *
         * 为什么需要这一列：`merchant` 为空有两种完全不同的含义——「还没人补过」与
         * 「用户主动清空了」。只看 `IS NULL` 分不开，而后者如果再被增强识别填回去，
         * 用户的明确动作就被无声推翻了。
         */
        private val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `transactions` ADD COLUMN `merchantEditedByUser` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        /**
         * v15 调试日志的分组、合并与保留策略。
         *
         * **全部加列 + 一张新表 + 一个索引，一条老行都不动**：
         * - `captureId` / `parentId`：一次处理过程的可关联标识，子通知挂到它的聚合摘要上；
         * - `version`：同一条通知的更新保留版本，不是覆盖旧版本；
         * - `stage` / `outcome`：识别结果与停止原因码（记录发生在解析之前，所以是可空的回填列）；
         * - `kind`：保留策略的分桶（支付证据 / 系统事件 / 页面诊断）；
         * - `dedupCount` / `firstSeenAt` / `lastSeenAt`：完全相同的重复内容合并成一行；
         * - `truncated`：入库时被长度上限截断——导出必须能如实标注。
         *
         * 两个推定值写在这里，避免以后被当成观测值：
         * 1. 老行的 `firstSeenAt` / `lastSeenAt` 回填为 `createdAt`（它们本来就是创建时刻）；
         * 2. `historyCountKnown = false`：旧版本清理过多少条**无从得知**，永久显示「未知」。
         */
        private val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `debug_notification` ADD COLUMN `captureId` TEXT")
                db.execSQL("ALTER TABLE `debug_notification` ADD COLUMN `parentId` TEXT")
                db.execSQL("ALTER TABLE `debug_notification` ADD COLUMN `version` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `debug_notification` ADD COLUMN `stage` TEXT")
                db.execSQL("ALTER TABLE `debug_notification` ADD COLUMN `outcome` TEXT")
                db.execSQL(
                    "ALTER TABLE `debug_notification` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'NOTIFICATION'",
                )
                db.execSQL("ALTER TABLE `debug_notification` ADD COLUMN `dedupCount` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `debug_notification` ADD COLUMN `firstSeenAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `debug_notification` ADD COLUMN `lastSeenAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `debug_notification` ADD COLUMN `truncated` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE `debug_notification` SET `firstSeenAt` = `createdAt`, `lastSeenAt` = `createdAt` " +
                        "WHERE `firstSeenAt` = 0",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_debug_notification_kind_postTime` " +
                        "ON `debug_notification` (`kind`, `postTime`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_debug_notification_captureId` " +
                        "ON `debug_notification` (`captureId`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `debug_log_meta` (" +
                        "`id` INTEGER NOT NULL, " +
                        "`lastCleanupAt` INTEGER NOT NULL, " +
                        "`lastCleanupCount` INTEGER NOT NULL, " +
                        "`lastCleanupFrom` INTEGER NOT NULL, " +
                        "`lastCleanupTo` INTEGER NOT NULL, " +
                        "`historyCountKnown` INTEGER NOT NULL DEFAULT 0, " +
                        "PRIMARY KEY(`id`))",
                )
            }
        }

        /** 全部迁移，按顺序。新增 schema 变更时在这里追加，不要用 destructive fallback。 */
        val MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10,
            MIGRATION_10_11,
            MIGRATION_11_12,
            MIGRATION_12_13,
            MIGRATION_13_14,
            MIGRATION_14_15,
        )

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DB_NAME,
                )
                    .addMigrations(*MIGRATIONS)
                    .build()
                    .also { instance = it }
            }
    }
}
