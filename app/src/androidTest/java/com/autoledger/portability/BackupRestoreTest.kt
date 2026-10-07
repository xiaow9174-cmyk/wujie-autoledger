package com.autoledger.portability

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.autoledger.data.local.*
import com.autoledger.data.model.*
import com.autoledger.settings.AppSettings
import com.autoledger.settings.AppSettingsRepository
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.math.BigDecimal

@RunWith(AndroidJUnit4::class)
class BackupRestoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)
    private fun db() = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    private inline fun <T> AppDatabase.withDb(block: (AppDatabase) -> T): T = try { block(this) } finally { close() }
    private fun tx(id: Long, related: Long? = null) = TransactionEntity(id, BigDecimal("12.34"),
        if(related == null) TransactionType.EXPENSE else TransactionType.REFUND, "咖啡店", 1000,
        "manual", "secret", 0, "secret", Category.FOOD, true, "USER", "备注", related, "tx-$id", 1000)
    private fun source() = BackupSnapshot(listOf(tx(1), tx(2,1)), emptyList(),
        listOf(BudgetEntity(1,"2026-09",BigDecimal("2000.00"),1)),
        listOf(CategoryRuleEntity(1,"12.34",TimeBucket.entries.first(),Category.FOOD,1)),
        listOf(MerchantCategoryEntity(1,"咖啡店",Category.FOOD,3,2,1)),
        listOf(AutoCategoryRuleEntity(1,"咖啡",MatchField.MERCHANT,MatchType.CONTAINS,"咖啡",RuleDirection.EXPENSE,Category.FOOD,true,100,1,2)),
        listOf(BudgetAlertRuleEntity(1,"提醒",true,BudgetThresholdType.PERCENT,50,null,15,"提示",BudgetRepeatPolicy.ONCE_PER_MONTH,1)),
        listOf(AlertTriggerEntity(1,1,"2026-09",2,BigDecimal("1200.00"),"提示")),
        AppSettings(monthlyBudgetDefault="999.00",autoLedgerEnabled=false))
    private fun document(): BackupDocument { val out=ByteArrayOutputStream(); BackupFormat.write(source(),out,"test",12); return BackupFormat.read(out.toByteArray().inputStream()) }

    /** 带两条分类学习证据：分别挂在 tx-1 / tx-2 上（tx-1 是支出、tx-2 是退款）。 */
    private fun learning(row: Long, transactionId: Long, category: Category, direction: TransactionType) =
        CategoryLearningEventEntity(row, transactionId, "咖啡店", direction, category,
            CategoryLearningSource.USER_EDIT, 1000, 1000)

    private fun documentWithLearning(): BackupDocument {
        val snapshot = source().copy(learning = listOf(
            learning(1, transactionId = 1, category = Category.FOOD, direction = TransactionType.EXPENSE),
            learning(2, transactionId = 2, category = Category.ENTERTAINMENT, direction = TransactionType.REFUND),
        ))
        val out = ByteArrayOutputStream(); BackupFormat.write(snapshot, out, "test", 12)
        return BackupFormat.read(out.toByteArray().inputStream())
    }

    @Test fun learningEvidenceSurvivesBackupAndIsRemappedOntoNewTransactionIds() = runBlocking {
        db().withDb { target ->
            // 本机先有一笔，恢复进来的两笔因此拿到新的 ID——重映射必须真的发生，测才有意义。
            target.exchangeDao().insertTransaction(tx(1).copy(fingerprint = "local"))
            BackupRestoreManager(target).restore(documentWithLearning())

            val byFingerprint = target.exchangeDao().transactions().associateBy { it.fingerprint }
            val learning = target.categoryLearningDao().all()
            assertEquals(2, learning.size)
            assertEquals(
                setOf(byFingerprint.getValue("tx-1").id, byFingerprint.getValue("tx-2").id),
                learning.map { it.transactionId }.toSet(),
            )
            assertTrue("指向本机的无关账单就等于用别人的习惯给他分类", learning.none { it.transactionId == 1L })
            assertEquals(
                setOf(Category.FOOD, Category.ENTERTAINMENT),
                learning.map { it.category }.toSet(),
            )
        }
    }

    @Test fun repeatedRestoreDoesNotDuplicateLearningEvidence() = runBlocking {
        db().withDb { target ->
            BackupRestoreManager(target).restore(documentWithLearning())
            BackupRestoreManager(target).restore(documentWithLearning())
            assertEquals(2, target.categoryLearningDao().all().size)
        }
    }

    @Test fun learningEvidenceRollsBackWithTheRestOfTheTransaction() = runBlocking {
        db().withDb { target ->
            val result = runCatching {
                BackupRestoreManager(target).restore(documentWithLearning(), checkpoint = { error("disk failure") })
            }
            assertTrue(result.isFailure)
            assertEquals(0, target.categoryLearningDao().total())
        }
    }

    @Test fun backupsWrittenBeforeLearningExistedStillRestoreOnThisVersion() = runBlocking {
        db().withDb { target ->
            // 1.x 写出的备份没有 category_learning.json，也没有对应的清单项。
            // 那不是损坏，是当时确实没有学习数据——必须照常恢复，而不是拒绝整份备份。
            val legacy = withoutFiles(
                backupBytes(source().copy(learning = listOf(
                    learning(1, transactionId = 1, category = Category.FOOD, direction = TransactionType.EXPENSE),
                    learning(2, transactionId = 2, category = Category.ENTERTAINMENT, direction = TransactionType.REFUND),
                ))),
                "category_learning.json",
            )
            val restored = BackupRestoreManager(target).restore(legacy)
            assertEquals(2, restored.inserted)
            assertEquals(0, target.categoryLearningDao().total())
            assertEquals(2, target.exchangeDao().transactions().size)
        }
    }

    @Test fun orphanedLearningEvidenceIsDroppedInsteadOfBlockingTheWholeBackup() = runBlocking {
        db().withDb { target ->
            // 证据指向一笔备份里根本没有的账单：备份应当照常写得出来（丢掉那条），
            // 而不是让用户因为一条陈旧记录完全无法备份。
            val snapshot = source().copy(learning = listOf(
                learning(1, transactionId = 999, category = Category.FOOD, direction = TransactionType.EXPENSE),
            ))
            val out = ByteArrayOutputStream()
            BackupFormat.write(snapshot, out, "test", 12)
            assertEquals(0, BackupFormat.read(out.toByteArray().inputStream()).snapshot.learning.size)
        }
    }

    /** 带自定义分类的备份：分类 id = 1，账单引用它。 */
    private fun documentWithCustomCategory(): BackupDocument {
        val snapshot = source().copy(
            transactions = listOf(
                // 真实的自定义分类账单：category 列是兜底的 OTHER，分类由 id 决定。
                tx(1).copy(customCategoryId = 7, category = Category.OTHER),
                tx(2).copy(relatedTransactionId = 1, customCategoryId = null),
            ),
            customCategories = listOf(
                CustomCategoryEntity(7, "奶茶", "drink", "rose", 3, true, 1, 2),
            ),
        )
        val out = ByteArrayOutputStream()
        BackupFormat.write(snapshot, out, "test", 13)
        return BackupFormat.read(out.toByteArray().inputStream())
    }

    @Test fun customCategoryRestoresAlongsideItsBills() = runBlocking {
        db().withDb { target ->
            BackupRestoreManager(target).restore(documentWithCustomCategory())

            val categories = target.customCategoryDao().all()
            assertEquals(1, categories.size)
            assertEquals("奶茶", categories.single().name)
            assertEquals("drink", categories.single().iconKey)

            val restored = target.exchangeDao().transactions()
            assertEquals(2, restored.size)
            val custom = requireNotNull(restored.find { it.customCategoryId != null })
            val plain = requireNotNull(restored.find { it.customCategoryId == null })
            // ID 可能变，所以要用「恢复后的真实 id」对回去，不能假设它还是 7。
            assertEquals(categories.single().id, custom.customCategoryId)
            assertNull(plain.customCategoryId)
            assertEquals(Category.OTHER, custom.category)
        }
    }

    @Test fun mergeRestoreRemapsCustomCategoryIdsInsteadOfReusingLocalOnes() = runBlocking {
        db().withDb { target ->
            // 本机已经有 id=1 的别的分类——备份里的 id=1 是「奶茶」。
            // 直接照搬备份 ID 会让恢复出来的账单指到本机这条无关的分类上。
            target.customCategoryDao().insert(CustomCategoryEntity(1, "本地分类", "tag", "slate", 0, true, 1, 1))

            BackupRestoreManager(target).restore(documentWithCustomCategory())

            val categories = target.customCategoryDao().all()
            assertEquals("两个不同名字的分类都要在，不能因为 id 撞车合并", 2, categories.size)
            val restored = requireNotNull(categories.find { it.name == "奶茶" })
            val local = requireNotNull(categories.find { it.name == "本地分类" })
            assertEquals("id 1 归本机原有的那条", 1L, local.id)
            assertTrue("备份的分类必须拿到新的 id", restored.id != 1L)

            val custom = requireNotNull(target.exchangeDao().transactions().find { it.customCategoryId != null })
            assertEquals("账单要指向恢复出来的那条", restored.id, custom.customCategoryId)
            assertTrue("账单不能指到本机的无关分类上", custom.customCategoryId != local.id)
        }
    }

    @Test fun restoringTwiceDoesNotDuplicateCustomCategories() = runBlocking {
        db().withDb { target ->
            BackupRestoreManager(target).restore(documentWithCustomCategory())
            BackupRestoreManager(target).restore(documentWithCustomCategory())
            // 同名即同一分类（唯一索引在 name 上），重复恢复不该长出第二条。
            assertEquals(1, target.customCategoryDao().all().size)
        }
    }

    @Test fun customCategoryRestoreRollsBackWithEverythingElse() = runBlocking {
        db().withDb { target ->
            val result = runCatching {
                BackupRestoreManager(target).restore(documentWithCustomCategory(), checkpoint = { error("disk failure") })
            }
            assertTrue(result.isFailure)
            assertEquals("分类不能半恢复", 0, target.customCategoryDao().all().size)
            assertEquals(0, target.exchangeDao().transactions().size)
        }
    }

    /** 把新备份改写成「学习表还不存在」时代的样子：去掉文件与清单项。 */
    private fun backupBytes(snapshot: BackupSnapshot): ByteArray {
        val out = ByteArrayOutputStream()
        BackupFormat.write(snapshot, out, "test", 13)
        return out.toByteArray()
    }

    /**
     * 抽掉指定文件并同步改清单，模拟那些功能还不存在时写下的备份。
     *
     * 按**实际条目**复制而不是硬编码文件名——新增一种备份内容后，硬编码的清单就会漏写，
     * 读出来报「备份文件清单不一致」，让人以为是兼容性坏了。
     */
    private fun withoutFiles(original: ByteArray, vararg files: String): BackupDocument {
        val drop = files.toSet()
        val countKeys = drop.mapNotNull { file ->
            when (file) {
                "category_learning.json" -> "learning"
                "custom_categories.json" -> "customCategories"
                else -> null
            }
        }
        val entries = linkedMapOf<String, ByteArray>()
        java.util.zip.ZipInputStream(original.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
            }
        }
        val original = BackupFormat.gson.fromJson(
            String(entries.getValue("manifest.json"), Charsets.UTF_8), BackupManifest::class.java,
        )
        val manifest = original.copy(
            checksums = original.checksums - drop,
            counts = original.counts - countKeys,
        )
        val out = ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("manifest.json"))
            zip.write(BackupFormat.gson.toJson(manifest).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            entries.forEach { (name, bytes) ->
                if (name == "manifest.json" || name in drop) return@forEach
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return BackupFormat.read(out.toByteArray().inputStream())
    }

    @Test fun emptyDatabaseRoundTripPreservesAllEntitiesAndSettings() = runBlocking {
        db().withDb { target ->
            val result = BackupRestoreManager(target).restore(document())
            assertEquals(2,result.inserted)
            val restored = BackupManager(target,AppSettingsRepository(context,target)).snapshot()
            assertEquals(source().transactions.map { it.amount },restored.transactions.map { it.amount })
            assertEquals(restored.transactions.first().id,restored.transactions.last().relatedTransactionId)
            assertEquals(source().budgets,restored.budgets); assertEquals(source().merchants,restored.merchants)
            assertEquals(source().autoRules,restored.autoRules); assertEquals(source().categoryRules,restored.categoryRules)
            assertEquals(source().budgetRules,restored.budgetRules); assertEquals(source().triggers,restored.triggers)
            assertEquals(source().settings,restored.settings)
            val settings = AppSettingsRepository(context,target); settings.setWechatListeningEnabled(false)
            assertFalse(settings.settings.first().wechatListeningEnabled)
        }
    }
    @Test fun mergeRemapsIdsAndRepeatedRestoreIsIdempotent() = runBlocking {
        db().withDb { target ->
            target.exchangeDao().insertTransaction(tx(1).copy(fingerprint="local"))
            BackupRestoreManager(target).restore(document())
            val rows = target.exchangeDao().transactions()
            assertEquals(3,rows.size)
            assertEquals(rows.first { it.fingerprint=="tx-1" }.id,rows.first { it.fingerprint=="tx-2" }.relatedTransactionId)
            assertEquals(0,BackupRestoreManager(target).restore(document()).inserted)
            assertEquals(1,target.exchangeDao().budgetRules().size)
        }
    }
    @Test fun failureRollsBackEntitiesAndSettings() = runBlocking {
        db().withDb { target ->
            val result=runCatching { BackupRestoreManager(target).restore(document(), checkpoint={ error("disk failure") }) }
            assertTrue(result.isFailure)
            assertTrue(target.exchangeDao().transactions().isEmpty()); assertTrue(target.exchangeDao().budgets().isEmpty())
            assertTrue(target.exchangeDao().budgetRules().isEmpty()); assertNull(target.restoredSettingsDao().get())
        }
    }
    @Test fun migration10To12PreservesExistingData() {
        val name="portability-migration"
        helper.createDatabase(name,10).use { it.execSQL("INSERT INTO budgets(id,yearMonth,amount,createdAt) VALUES(1,'2026-09','2000.00',1)") }
        helper.runMigrationsAndValidate(name,12,true,*AppDatabase.MIGRATIONS).use { db ->
            db.query("SELECT amount FROM budgets WHERE id=1").use { assertTrue(it.moveToFirst()); assertEquals("2000.00",it.getString(0)) }
            db.query("SELECT COUNT(*) FROM restored_settings").use { assertTrue(it.moveToFirst()); assertEquals(0,it.getInt(0)) }
            db.query("SELECT COUNT(*) FROM category_learning_events").use { assertTrue(it.moveToFirst()); assertEquals(0,it.getInt(0)) }
        }
    }
}
