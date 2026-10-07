package com.autoledger.data.local

import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 真实迁移测试：用导出的 schema 建出旧版本数据库，跑迁移，再让 Room 校验结果 schema。
 *
 * 这比人工「装旧版 APK 再覆盖安装」可靠得多——那种做法只能验证一条链路，而且每次都要手动操作。
 * 之所以之前做不到，是因为 `exportSchema = false`，没有 schema 文件就没法自动建旧库。
 *
 * `runMigrationsAndValidate` 会拿迁移后的实际 schema 与 Room 依据当前实体生成的预期 schema
 * **逐列逐索引比对**，默认值不一致也会失败。这正是历史上最容易踩的坑（`userConfirmed` 的
 * `DEFAULT 0`），现在由测试兜住。
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    private companion object {
        const val DB_NAME = "migration-test.db"
    }

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    /** v4 的 `debug_notification` 没有取证列，迁移后老行必须还在，且新列取默认值。 */
    @Test
    fun migrate4To5KeepsExistingRowsAndAddsDiagnosticColumns() {
        helper.createDatabase(DB_NAME, 4).use { db ->
            db.execSQL(
                "INSERT INTO debug_notification " +
                    "(fingerprint, packageName, notificationKey, notificationId, postTime, title, text, " +
                    "looksLikePayment, createdAt) " +
                    "VALUES ('fp-1', 'com.tencent.mm', 'key-1', -1, 1000, '微信支付', " +
                    "'[11条]微信支付: 已支付¥9.00', 1, 1000)"
            )
        }

        val migrated = helper.runMigrationsAndValidate(DB_NAME, 5, true, *AppDatabase.MIGRATIONS)

        migrated.query(
            "SELECT packageName, text, flags, isGroupSummary, aggregatedCount, " +
                "notificationGroup, groupKey, channelId FROM debug_notification"
        ).use { cursor ->
            assertTrue("existing row must survive the migration", cursor.moveToFirst())
            assertEquals("com.tencent.mm", cursor.getString(0))
            assertEquals("[11条]微信支付: 已支付¥9.00", cursor.getString(1))
            // 老行没有观测过 flags，只能取默认值——这是推定，不是观测。
            assertEquals(0, cursor.getInt(2))
            assertEquals(0, cursor.getInt(3))
            assertTrue(cursor.isNull(4))
            assertTrue(cursor.isNull(5))
            assertTrue(cursor.isNull(6))
            assertTrue(cursor.isNull(7))
            assertEquals(1, cursor.count)
        }
        migrated.close()
    }

    /** 交易与规则表不受 v5 影响，但也一并确认没被破坏。 */
    @Test
    fun migrate4To5LeavesTransactionDataUntouched() {
        helper.createDatabase(DB_NAME, 4).use { db ->
            db.execSQL(
                "INSERT INTO transactions (amount, merchant, occurredAt, sourcePackage, " +
                    "sourceNotificationKey, sourceNotificationId, rawNotificationText, category, " +
                    "userConfirmed, categoryOrigin, fingerprint, createdAt) " +
                    "VALUES ('9.00', NULL, 1000, 'com.tencent.mm', 'key-1', -1, 'raw', 'FOOD', " +
                    "1, 'USER', 'fp-1', 1000)"
            )
        }

        val migrated = helper.runMigrationsAndValidate(DB_NAME, 5, true, *AppDatabase.MIGRATIONS)
        migrated.query("SELECT amount, category, userConfirmed, categoryOrigin FROM transactions")
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("9.00", cursor.getString(0))
                assertEquals("FOOD", cursor.getString(1))
                assertEquals(1, cursor.getInt(2))
                assertEquals("USER", cursor.getString(3))
            }
        migrated.close()
    }

    /** v6 给账单加类型列、新建待确认表。老账单一律标为支出——加这列之前只有支出能入账。 */
    @Test
    fun migrate5To6AddsTypeColumnAndPendingTable() {
        helper.createDatabase(DB_NAME, 5).use { db ->
            db.execSQL(
                "INSERT INTO transactions (amount, merchant, occurredAt, sourcePackage, " +
                    "sourceNotificationKey, sourceNotificationId, rawNotificationText, category, " +
                    "userConfirmed, categoryOrigin, fingerprint, createdAt) " +
                    "VALUES ('9.00', NULL, 1000, 'com.tencent.mm', 'key-1', -1, 'raw', 'FOOD', " +
                    "1, 'USER', 'fp-1', 1000)"
            )
        }

        val migrated = helper.runMigrationsAndValidate(DB_NAME, 6, true, *AppDatabase.MIGRATIONS)

        migrated.query("SELECT amount, category, transactionType FROM transactions").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("9.00", cursor.getString(0))
            assertEquals("FOOD", cursor.getString(1))
            assertEquals("EXPENSE", cursor.getString(2))
        }
        // 待确认表必须真的存在且可写：金额与方向都可以是 null（读不出来时不猜）。
        migrated.execSQL(
            "INSERT INTO pending_transactions (fingerprint, amount, transactionType, merchant, " +
                "occurredAt, reason, parserId, parserVersion, sourcePackage, sourceNotificationKey, " +
                "sourceNotificationId, rawNotificationText, createdAt) " +
                "VALUES ('pfp-1', NULL, NULL, NULL, 1000, '金额被截断', 'wechat', 1, " +
                "'com.tencent.mm', 'key-1', -1, 'raw', 1000)"
        )
        migrated.query("SELECT COUNT(*), MAX(amount) FROM pending_transactions").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
            assertTrue("读不出的金额必须能存成 NULL", cursor.isNull(1))
        }
        migrated.close()
    }

    /** v7 为手动记账加 note 与退款关联预留列。都是可空列，老行取 NULL。 */
    @Test
    fun migrate6To7AddsNoteAndRelatedTransactionColumns() {
        helper.createDatabase(DB_NAME, 6).use { db ->
            db.execSQL(
                "INSERT INTO transactions (amount, merchant, occurredAt, sourcePackage, " +
                    "sourceNotificationKey, sourceNotificationId, rawNotificationText, category, " +
                    "userConfirmed, categoryOrigin, transactionType, fingerprint, createdAt) " +
                    "VALUES ('9.00', NULL, 1000, 'com.tencent.mm', 'key-1', -1, 'raw', 'FOOD', " +
                    "1, 'USER', 'EXPENSE', 'fp-1', 1000)"
            )
        }

        val migrated = helper.runMigrationsAndValidate(DB_NAME, 7, true, *AppDatabase.MIGRATIONS)

        migrated.query("SELECT amount, note, relatedTransactionId FROM transactions").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("9.00", cursor.getString(0))
            assertTrue("老账单没有备注", cursor.isNull(1))
            assertTrue("老账单没有退款关联", cursor.isNull(2))
        }
        // 新列必须真的可写（手动记账路径要用）。
        migrated.execSQL(
            "UPDATE transactions SET note = '包子', relatedTransactionId = 3 WHERE fingerprint = 'fp-1'"
        )
        migrated.query("SELECT note, relatedTransactionId FROM transactions").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("包子", cursor.getString(0))
            assertEquals(3, cursor.getLong(1))
        }
        migrated.close()
    }

    /** v8 新增预算三表。老数据不受影响，新表可写、唯一索引生效。 */
    @Test
    fun migrate7To8CreatesBudgetTables() {
        helper.createDatabase(DB_NAME, 7).use { db ->
            db.execSQL(
                "INSERT INTO transactions (amount, merchant, occurredAt, sourcePackage, " +
                    "sourceNotificationKey, sourceNotificationId, rawNotificationText, category, " +
                    "userConfirmed, categoryOrigin, transactionType, fingerprint, createdAt) " +
                    "VALUES ('9.00', NULL, 1000, 'com.tencent.mm', 'key-1', -1, 'raw', 'FOOD', " +
                    "1, 'USER', 'EXPENSE', 'fp-1', 1000)"
            )
        }

        val migrated = helper.runMigrationsAndValidate(DB_NAME, 8, true, *AppDatabase.MIGRATIONS)

        migrated.execSQL(
            "INSERT INTO budgets (yearMonth, amount, createdAt) VALUES ('2026-09', '2000.00', 1000)"
        )
        migrated.execSQL(
            "INSERT INTO budget_alert_rules (name, enabled, thresholdType, thresholdPercent, " +
                "thresholdAmount, dayLimit, messageTemplate, repeatPolicy, createdAt) " +
                "VALUES ('默认预算预警', 1, 'PERCENT', 50, NULL, 15, '富公哦，这么奢侈~', 'ONCE_PER_MONTH', 1000)"
        )
        migrated.execSQL(
            "INSERT INTO alert_trigger_history (ruleId, yearMonth, triggeredAt, expenseAtTrigger, message) " +
                "VALUES (1, '2026-09', 1000, '1001.00', '富公哦，这么奢侈~')"
        )
        // 同月同规则的第二次触发必须被唯一索引拒绝——这就是「同月只提醒一次」的底线。
        var rejected = false
        try {
            migrated.execSQL(
                "INSERT INTO alert_trigger_history (ruleId, yearMonth, triggeredAt, expenseAtTrigger, message) " +
                    "VALUES (1, '2026-09', 2000, '1100.00', 'x')"
            )
        } catch (_: android.database.sqlite.SQLiteConstraintException) {
            rejected = true
        }
        assertTrue("同月同规则不允许第二条触发历史", rejected)
        migrated.query("SELECT COUNT(*) FROM transactions").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("老账单不受 v8 影响", 1, cursor.getInt(0))
        }
        migrated.close()
    }

    /**
     * v9 新增历史商户 → 分类映射表。
     *
     * 纯新增表，**既有账单与分类规则一个都不能动**：分类反馈学习只影响之后的交易，
     * 老数据被改写就是数据事故。唯一索引也要生效，否则同一家店会攒出多条互相打架的映射。
     */
    @Test
    fun migrate8To9CreatesMerchantCategoryTableWithoutTouchingHistory() {
        helper.createDatabase(DB_NAME, 8).use { db ->
            db.execSQL(
                "INSERT INTO transactions (amount, merchant, occurredAt, sourcePackage, " +
                    "sourceNotificationKey, sourceNotificationId, rawNotificationText, category, " +
                    "userConfirmed, categoryOrigin, transactionType, fingerprint, createdAt) " +
                    "VALUES ('9.00', NULL, 1000, 'com.tencent.mm', 'key-1', -1, 'raw', 'FOOD', " +
                    "1, 'USER', 'EXPENSE', 'fp-1', 1000)"
            )
            db.execSQL(
                "INSERT INTO category_rules (amountText, timeBucket, category, createdAt) " +
                    "VALUES ('9.00', 'NOON', 'FOOD', 1000)"
            )
        }

        val migrated = helper.runMigrationsAndValidate(DB_NAME, 9, true, *AppDatabase.MIGRATIONS)

        migrated.execSQL(
            "INSERT INTO merchant_category (merchantNormalized, category, hitCount, updatedAt, createdAt) " +
                "VALUES ('瑞幸咖啡', 'FOOD', 1, 1000, 1000)"
        )
        // 同商户不允许第二条映射——两条互相矛盾的映射等于没有映射。
        var rejected = false
        try {
            migrated.execSQL(
                "INSERT INTO merchant_category (merchantNormalized, category, hitCount, updatedAt, createdAt) " +
                    "VALUES ('瑞幸咖啡', 'SHOPPING', 1, 2000, 2000)"
            )
        } catch (_: android.database.sqlite.SQLiteConstraintException) {
            rejected = true
        }
        assertTrue("同一商户只能有一条映射", rejected)

        migrated.query(
            "SELECT (SELECT COUNT(*) FROM transactions), " +
                "(SELECT category FROM transactions LIMIT 1), " +
                "(SELECT COUNT(*) FROM category_rules)",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("老账单不受 v9 影响", 1, cursor.getInt(0))
            assertEquals("老账单的分类不能被学习过程改写", "FOOD", cursor.getString(1))
            assertEquals("分类规则不受 v9 影响", 1, cursor.getInt(2))
        }
        migrated.close()
    }

    /**
     * v10 新增自动归类规则表。
     *
     * 同样是**纯新增表**：账单、分类规则、商户映射、预算三表全部原样保留。
     * 用户写死的分类规则如果在升级中丢掉，表现是「规则还在列表里但再也不生效」——
     * 那比崩溃难查得多，所以这里连唯一索引一起验。
     */
    @Test
    fun migrate9To10CreatesAutoCategoryRuleTableWithoutTouchingHistory() {
        helper.createDatabase(DB_NAME, 9).use { db ->
            db.execSQL(
                "INSERT INTO transactions (amount, merchant, occurredAt, sourcePackage, " +
                    "sourceNotificationKey, sourceNotificationId, rawNotificationText, category, " +
                    "userConfirmed, categoryOrigin, transactionType, fingerprint, createdAt) " +
                    "VALUES ('9.00', '瑞幸咖啡', 1000, 'com.eg.android.AlipayGphone', 'key-1', -1, 'raw', " +
                    "NULL, 0, 'NONE', 'EXPENSE', 'fp-1', 1000)"
            )
            db.execSQL(
                "INSERT INTO merchant_category (merchantNormalized, category, hitCount, updatedAt, createdAt) " +
                    "VALUES ('瑞幸咖啡', 'FOOD', 2, 1000, 1000)"
            )
        }

        val migrated = helper.runMigrationsAndValidate(DB_NAME, 10, true, *AppDatabase.MIGRATIONS)

        migrated.execSQL(
            "INSERT INTO auto_category_rules (name, matchField, matchType, matchValue, " +
                "transactionDirection, targetCategoryId, enabled, priority, createdAt, updatedAt) " +
                "VALUES ('学校食堂', 'SOURCE', 'CONTAINS', '暨南大学', 'EXPENSE', 'FOOD', 1, 100, 1000, 1000)"
        )
        migrated.query(
            "SELECT (SELECT COUNT(*) FROM transactions), " +
                "(SELECT category FROM merchant_category LIMIT 1), " +
                "(SELECT COUNT(*) FROM auto_category_rules)",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("老账单不受 v10 影响", 1, cursor.getInt(0))
            assertEquals("商户映射不受 v10 影响", "FOOD", cursor.getString(1))
            assertEquals("新规则写得进去", 1, cursor.getInt(2))
        }
        migrated.close()
    }

    /**
     * 完整链路：v1 一路升到当前版本（v10），确认没有中间断点。
     *
     * v1 的 schema 文件不存在——当年 `exportSchema = false`，历史 schema 没有留下来，所以
     * `createDatabase(name, 1)` 拿不到 1.json。这里改用原始 SQLite 手工建出 v1 的库：
     * v1 到 v4 期间 `debug_notification` 从未改过结构，所以它的 DDL 就是当前实体减去 v5 新增列。
     *
     * `runMigrationsAndValidate` 只依赖**目标**版本的 schema 做校验，不依赖源版本，
     * 所以这条链路仍然能被真实覆盖。
     */
    /**
     * v12 新增分类学习证据表，并把旧的 `merchant_category` 计数搬进来。
     *
     * 两个关键点：**既有账单/映射一条不少**，以及搬运出来的证据确实是旧表自己说的那个次数
     * （方向只能是推定的 EXPENSE，旧表根本没有这一列）。
     */
    @Test
    fun migrate11To12CreatesLearningTableAndSeedsFromMerchantCategory() {
        helper.createDatabase(DB_NAME, 11).use { db ->
            db.execSQL(
                "INSERT INTO merchant_category (merchantNormalized, category, hitCount, updatedAt, createdAt) " +
                    "VALUES ('瑞幸咖啡', 'FOOD', 3, 200, 100)"
            )
            db.execSQL(
                "INSERT INTO merchant_category (merchantNormalized, category, hitCount, updatedAt, createdAt) " +
                    "VALUES ('滴滴出行', 'TRANSPORT', 1, 300, 200)"
            )
            db.execSQL(
                "INSERT INTO transactions (amount, transactionType, merchant, occurredAt, sourcePackage, " +
                    "sourceNotificationKey, sourceNotificationId, rawNotificationText, category, userConfirmed, " +
                    "categoryOrigin, fingerprint, createdAt) " +
                    "VALUES ('12.34', 'EXPENSE', '瑞幸咖啡', 1000, 'com.tencent.mm', 'k', 0, 'text', 'FOOD', 1, 'USER', 'fp-1', 1000)"
            )
        }

        val migrated = helper.runMigrationsAndValidate(DB_NAME, 12, true, *AppDatabase.MIGRATIONS)

        migrated.query(
            "SELECT merchantNormalized, direction, category, evidenceSource, transactionId " +
                "FROM category_learning_events WHERE merchantNormalized = '瑞幸咖啡'"
        ).use { cursor ->
            assertEquals("旧表的 hitCount 就是证据条数", 3, cursor.count)
            val ids = mutableSetOf<Long>()
            while (cursor.moveToNext()) {
                assertEquals("EXPENSE", cursor.getString(1)) // 旧表无方向列，推定为支出
                assertEquals("FOOD", cursor.getString(2))
                assertEquals("MIGRATED", cursor.getString(3))
                ids.add(cursor.getLong(4))
            }
            assertEquals("每条证据要有独立的合成 transactionId，否则撞唯一索引", 3, ids.size)
            assertTrue("合成 ID 必须落在真实账单 ID 之外", ids.all { it < 0 })
        }
        migrated.query("SELECT COUNT(*) FROM merchant_category").use {
            assertTrue(it.moveToFirst())
            assertEquals("旧表原样保留，不做破坏性清理", 2, it.getInt(0))
        }
        migrated.query("SELECT COUNT(*) FROM transactions").use {
            assertTrue(it.moveToFirst())
            assertEquals("账单一条都不能少", 1, it.getInt(0))
        }
        migrated.close()
    }

    @Test
    fun migrate11To12WorksWhenThereIsNothingToMigrate() {
        helper.createDatabase(DB_NAME, 11).use { }
        val migrated = helper.runMigrationsAndValidate(DB_NAME, 12, true, *AppDatabase.MIGRATIONS)
        migrated.query("SELECT COUNT(*) FROM category_learning_events").use {
            assertTrue(it.moveToFirst())
            assertEquals(0, it.getInt(0))
        }
        migrated.close()
    }

    /**
     * v13 自定义分类：建表 + 给 `transactions` 加可空列。
     *
     * 关键是**老账单一行不动**——升级前的 `category` 枚举值必须原样读得出来，
     * 这是「并行一层而不是改枚举」这条设计的验收点。
     */
    @Test
    fun migrate12To13AddsCustomCategoryTableAndKeepsExistingBills() {
        helper.createDatabase(DB_NAME, 12).use { db ->
            db.execSQL(
                "INSERT INTO transactions (amount, transactionType, merchant, occurredAt, sourcePackage, " +
                    "sourceNotificationKey, sourceNotificationId, rawNotificationText, category, " +
                    "userConfirmed, categoryOrigin, fingerprint, createdAt) " +
                    "VALUES ('12.34', 'EXPENSE', '老账单', 1000, 'com.tencent.mm', 'k', 0, 'text', 'FOOD', " +
                    "1, 'USER', 'fp-old-1', 1000)"
            )
            db.execSQL(
                "INSERT INTO transactions (amount, transactionType, merchant, occurredAt, sourcePackage, " +
                    "sourceNotificationKey, sourceNotificationId, rawNotificationText, category, " +
                    "userConfirmed, categoryOrigin, fingerprint, createdAt) " +
                    "VALUES ('9.90', 'EXPENSE', '未分类账', 2000, 'com.tencent.mm', 'k', 0, 'text', NULL, " +
                    "0, 'NONE', 'fp-old-2', 2000)"
            )
        }

        val migrated = helper.runMigrationsAndValidate(DB_NAME, 13, true, *AppDatabase.MIGRATIONS)

        migrated.query(
            "SELECT COUNT(*), SUM(CASE WHEN category = 'FOOD' THEN 1 ELSE 0 END), " +
                "SUM(CASE WHEN category IS NULL THEN 1 ELSE 0 END), " +
                "SUM(CASE WHEN customCategoryId IS NULL THEN 1 ELSE 0 END) FROM transactions"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("老账单不能丢", 2, c.getInt(0))
            assertEquals("内置分类必须原样读出，不能变 null", 1, c.getInt(1))
            assertEquals("原本未分类的还是未分类", 1, c.getInt(2))
            assertEquals("老账单的自定义分类列必须是 NULL，而不是默认指向别的分类", 2, c.getInt(3))
        }
        migrated.query("SELECT COUNT(*) FROM custom_categories").use {
            assertTrue(it.moveToFirst()); assertEquals(0, it.getInt(0))
        }
        migrated.close()
    }

    /**
     * v14 记录「用户亲手改过商户字段」。纯加列，关键是**老账一列不改**：
     * 升级后 `merchant` 还是原来的值，新列拿到 0（= 仍可被自动补全，正是 v14 之前的行为）。
     */
    @Test
    fun migrate13To14AddsMerchantOwnershipColumnWithoutTouchingBills() {
        helper.createDatabase(DB_NAME, 13).use { db ->
            db.execSQL(
                "INSERT INTO transactions (amount, transactionType, merchant, occurredAt, sourcePackage, " +
                    "sourceNotificationKey, sourceNotificationId, rawNotificationText, category, " +
                    "userConfirmed, categoryOrigin, fingerprint, createdAt, customCategoryId) " +
                    "VALUES ('12.34', 'EXPENSE', '老商户', 1000, 'com.tencent.mm', 'k', 0, 'text', 'FOOD', " +
                    "1, 'USER', 'fp-v13-1', 1000, NULL)"
            )
            db.execSQL(
                "INSERT INTO transactions (amount, transactionType, merchant, occurredAt, sourcePackage, " +
                    "sourceNotificationKey, sourceNotificationId, rawNotificationText, category, " +
                    "userConfirmed, categoryOrigin, fingerprint, createdAt, customCategoryId) " +
                    "VALUES ('9.90', 'EXPENSE', NULL, 2000, 'com.tencent.mm', 'k', 0, 'text', NULL, " +
                    "0, 'NONE', 'fp-v13-2', 2000, NULL)"
            )
        }

        val migrated = helper.runMigrationsAndValidate(DB_NAME, 14, true, *AppDatabase.MIGRATIONS)

        migrated.query(
            "SELECT COUNT(*), " +
                "SUM(CASE WHEN merchant = '老商户' THEN 1 ELSE 0 END), " +
                "SUM(CASE WHEN merchantEditedByUser = 0 THEN 1 ELSE 0 END) FROM transactions"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("老账单不能丢", 2, c.getInt(0))
            assertEquals("已有商户必须原样读出", 1, c.getInt(1))
            assertEquals("老行拿到 0：仍可被自动补全，正是升级前的行为", 2, c.getInt(2))
        }
        migrated.close()
    }

    /**
     * v15 调试日志的分组 / 合并 / 保留列 + `debug_log_meta` 表。
     *
     * 关键点：**老行一条不丢、内容不变**，新列全部按声明的默认值落地，
     * `firstSeenAt` 用 `createdAt` 回填（老行本来就没有这两个时刻）。
     */
    @Test
    fun migrate14To15AddsCaptureAndRetentionColumnsWithoutLosingLogs() {
        helper.createDatabase(DB_NAME, 14).use { db ->
            db.execSQL(
                "INSERT INTO debug_notification (fingerprint, packageName, notificationKey, notificationId, " +
                    "postTime, flags, isGroupSummary, looksLikePayment, createdAt) " +
                    "VALUES ('fp-log-1', 'com.tencent.mm', 'k-1', 1, 1000, 0, 0, 1, 1000)"
            )
            db.execSQL(
                "INSERT INTO debug_notification (fingerprint, packageName, notificationKey, notificationId, " +
                    "postTime, flags, isGroupSummary, looksLikePayment, createdAt) " +
                    "VALUES ('fp-log-2', 'com.eg.android.AlipayGphone', 'k-2', 2, 2000, 512, 1, 0, 2000)"
            )
        }

        val migrated = helper.runMigrationsAndValidate(DB_NAME, 15, true, *AppDatabase.MIGRATIONS)

        migrated.query(
            "SELECT COUNT(*), " +
                "SUM(CASE WHEN stage IS NULL THEN 1 ELSE 0 END), " +
                "SUM(CASE WHEN kind = 'NOTIFICATION' THEN 1 ELSE 0 END), " +
                "SUM(CASE WHEN firstSeenAt = createdAt THEN 1 ELSE 0 END), " +
                "SUM(CASE WHEN version = 1 THEN 1 ELSE 0 END) FROM debug_notification"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("老日志一条不能丢", 2, c.getInt(0))
            assertEquals("stage 是回填列，老行为空", 2, c.getInt(1))
            assertEquals("kind 落到默认值", 2, c.getInt(2))
            assertEquals("firstSeenAt 回填为 createdAt", 2, c.getInt(3))
            assertEquals("version 落到默认值", 2, c.getInt(4))
        }
        // 清理记录表必须存在，而且初始状态是「旧版本清理的数量不可考」。
        migrated.query("SELECT COUNT(*) FROM debug_log_meta").use {
            assertTrue(it.moveToFirst())
            assertEquals(0, it.getInt(0))
        }
        migrated.close()
    }

    @Test
    fun migrateFrom1To15WorksInOneRun() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.getDatabasePath(DB_NAME)
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()

        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `debug_notification` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`fingerprint` TEXT NOT NULL, `packageName` TEXT NOT NULL, " +
                    "`notificationKey` TEXT NOT NULL, `notificationId` INTEGER NOT NULL, " +
                    "`postTime` INTEGER NOT NULL, `title` TEXT, `text` TEXT, `subText` TEXT, " +
                    "`bigText` TEXT, `template` TEXT, `textLines` TEXT, `extras` TEXT, " +
                    "`looksLikePayment` INTEGER NOT NULL, `matchedKeywords` TEXT, " +
                    "`createdAt` INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_debug_notification_fingerprint` " +
                    "ON `debug_notification` (`fingerprint`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_debug_notification_postTime` " +
                    "ON `debug_notification` (`postTime`)"
            )
            db.execSQL(
                "INSERT INTO debug_notification (fingerprint, packageName, notificationKey, " +
                    "notificationId, postTime, looksLikePayment, createdAt) " +
                    "VALUES ('fp-1', 'com.tencent.mm', 'key-1', -1, 1000, 0, 1000)"
            )
            db.execSQL("PRAGMA user_version = 1")
        }

        val migrated = helper.runMigrationsAndValidate(DB_NAME, 15, true, *AppDatabase.MIGRATIONS)
        migrated.query(
            "SELECT (SELECT COUNT(*) FROM debug_notification), " +
                "(SELECT COUNT(*) FROM transactions), " +
                "(SELECT COUNT(*) FROM category_rules), " +
                "(SELECT COUNT(*) FROM pending_transactions), " +
                "(SELECT COUNT(*) FROM budget_alert_rules)"
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("the v1 row must survive fourteen migrations", 1, cursor.getInt(0))
            assertEquals(0, cursor.getInt(1))
            assertEquals(0, cursor.getInt(2))
            assertEquals(0, cursor.getInt(3))
        }
        migrated.close()
    }
}
