package com.autoledger.portability

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.autoledger.classify.MerchantNormalizer
import com.autoledger.data.local.AppDatabase
import com.autoledger.data.local.AutoCategoryRuleEntity
import com.autoledger.data.local.CategoryLearningEventEntity
import com.autoledger.data.local.CategoryLearningSource
import com.autoledger.data.model.Category
import com.autoledger.data.model.MatchField
import com.autoledger.data.model.MatchType
import com.autoledger.data.model.RuleDirection
import com.autoledger.data.model.TransactionType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigDecimal

/**
 * 导入写库的真机路径。全部跑在 **in-memory Room** 上，不碰用户数据库、不删任何数据。
 */
@RunWith(AndroidJUnit4::class)
class ImportRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun db() = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    private fun <T> withDb(block: suspend (AppDatabase) -> T): T = runBlocking {
        val target = db()
        try { block(target) } finally { target.close() }
    }

    private fun row(
        fingerprint: String, amount: String = "3.50", merchant: String? = "瑞幸咖啡",
        direction: TransactionType = TransactionType.EXPENSE, categoryName: String? = null,
        externalId: String? = null, dateTime: Long = 1_000L,
    ) = CanonicalImportTransaction(
        externalId, dateTime, BigDecimal(amount), direction, merchant, categoryName,
        null, null, null, "csv", fingerprint,
    )

    @Test fun batchImportWritesEveryRowInsideOneTransaction() = withDb { target ->
        val rows = listOf(row("import:1"), row("import:2", amount = "9.90", merchant = "星巴克"), row("import:3", direction = TransactionType.INCOME, amount = "100.00"))
        val result = ImportRepository(target).import(rows, skipDuplicates = true, categories = emptyMap())
        assertEquals(3, result.inserted); assertEquals(0, result.duplicates)
        val stored = target.exchangeDao().transactions()
        assertEquals(3, stored.size)
        assertTrue(stored.all { it.sourcePackage == "import:csv" })
        assertTrue(stored.all { it.rawNotificationText.isEmpty() && it.sourceNotificationKey.isEmpty() })
        assertEquals(setOf("import:1", "import:2", "import:3"), stored.map { it.fingerprint }.toSet())
    }

    @Test fun failureRollsBackTheWholeBatchInsteadOfWritingAPartOfIt() = withDb { target ->
        // 五行内容各不相同，确保它们确实都写进去过，才谈得上「整批回滚」。
        val rows = (1..5).map { row("import:$it", amount = "$it.00") }
        val result = runCatching {
            ImportRepository(target).import(rows, skipDuplicates = true, categories = emptyMap(),
                checkpoint = { error("disk failure after the last insert") })
        }
        assertTrue(result.isFailure)
        assertTrue("失败的导入不许留下部分账单", target.exchangeDao().transactions().isEmpty())
    }

    @Test fun previewingDuplicatesNeverWritesAnything() = withDb { target ->
        ImportRepository(target).import(listOf(row("import:1")), skipDuplicates = true, categories = emptyMap())
        val sameContent = row("import:1-again")
        val otherContent = row("import:2", merchant = "星巴克")
        assertEquals(1, ImportRepository(target).duplicates(listOf(sameContent, otherContent)))
        assertEquals(0, ImportRepository(target).duplicates(listOf(row("import:3", amount = "99.00"))))
        assertEquals(1, target.exchangeDao().transactions().size)
    }

    @Test fun skippingDuplicatesKeepsExistingRowsUntouched() = withDb { target ->
        val rows = listOf(row("import:1"), row("import:2", merchant = "星巴克"))
        ImportRepository(target).import(rows, skipDuplicates = true, categories = emptyMap())
        val again = ImportRepository(target).import(rows, skipDuplicates = true, categories = emptyMap())
        assertEquals(0, again.inserted); assertEquals(2, again.duplicates)
        val stored = target.exchangeDao().transactions()
        assertEquals(2, stored.size)
        assertEquals(setOf("import:1", "import:2"), stored.map { it.fingerprint }.toSet())
    }

    @Test fun duplicateContentIsAlsoSkippedWhenFingerprintsDiffer() = withDb { target ->
        // 同一来源换了导出批次会换单号指纹，但时间/金额/商户/方向一致仍应视为重复。
        ImportRepository(target).import(listOf(row("import:A")), skipDuplicates = true, categories = emptyMap())
        val result = ImportRepository(target).import(listOf(row("import:B")), skipDuplicates = true, categories = emptyMap())
        assertEquals(0, result.inserted); assertEquals(1, result.duplicates)
        assertEquals(1, target.exchangeDao().transactions().size)
    }

    @Test fun choosingToKeepDuplicatesGivesThemDistinctFingerprints() = withDb { target ->
        val rows = listOf(row("import:1"))
        ImportRepository(target).import(rows, skipDuplicates = false, categories = emptyMap())
        val again = ImportRepository(target).import(rows, skipDuplicates = false, categories = emptyMap())
        assertEquals(1, again.inserted); assertEquals(0, again.duplicates)
        val stored = target.exchangeDao().transactions()
        assertEquals(2, stored.size)
        // 指纹有唯一索引；重复导入必须换新指纹，否则第二次写入会撞唯一约束。
        assertEquals(2, stored.map { it.fingerprint }.toSet().size)
        assertTrue(stored.all { it.fingerprint.startsWith("import:1") })
    }

    @Test fun csvCategoryNameIsMappedAndMarkedUserConfirmed() = withDb { target ->
        val result = ImportRepository(target).import(
            listOf(row("import:1", categoryName = "餐饮美食")), skipDuplicates = true, categories = emptyMap())
        assertEquals(1, result.inserted)
        val stored = target.exchangeDao().transactions().single()
        assertEquals(Category.FOOD, stored.category)
        assertTrue(stored.userConfirmed); assertEquals("USER", stored.categoryOrigin)
    }

    @Test fun userChoseUncategorisedAndNoSuggestionOverrulesIt() = withDb { target ->
        target.exchangeDao().insertAutoRule(AutoCategoryRuleEntity(
            0, "咖啡到餐饮", MatchField.MERCHANT, MatchType.CONTAINS, "咖啡",
            RuleDirection.EXPENSE, Category.FOOD, true, 100, 1, 2))
        ImportRepository(target).import(
            listOf(row("import:1", categoryName = "我的自定义")),
            skipDuplicates = true, categories = mapOf("我的自定义" to null))
        val stored = target.exchangeDao().transactions().single()
        assertNull(stored.category); assertFalse(stored.userConfirmed)
    }

    @Test fun rowsWithoutCategoryFallBackToExistingAutoRules() = withDb { target ->
        target.exchangeDao().insertAutoRule(AutoCategoryRuleEntity(
            0, "咖啡到餐饮", MatchField.MERCHANT, MatchType.CONTAINS, "咖啡",
            RuleDirection.EXPENSE, Category.FOOD, true, 100, 1, 2))
        ImportRepository(target).import(
            listOf(row("import:1", categoryName = null)), skipDuplicates = true, categories = emptyMap())
        val stored = target.exchangeDao().transactions().single()
        assertEquals(Category.FOOD, stored.category)
        assertEquals("AUTO_RULE", stored.categoryOrigin)
        assertFalse(stored.userConfirmed)
    }

    @Test fun rowsWithoutCategoryUseLearnedHabit() = withDb { target ->
        // 用户已经在这个交易对方上养成了稳定习惯（导出语句里没有分类时，读它是安全的）。
        val key = requireNotNull(MerchantNormalizer.normalize("星巴克"))
        repeat(3) { index ->
            target.categoryLearningDao().insert(
                CategoryLearningEventEntity(
                    transactionId = -(index + 1L), merchantNormalized = key,
                    direction = TransactionType.EXPENSE, category = Category.SHOPPING,
                    evidenceSource = CategoryLearningSource.USER_EDIT, createdAt = 1, updatedAt = 1,
                ),
            )
        }
        ImportRepository(target).import(
            listOf(row("import:1", merchant = "星巴克", categoryName = null)), skipDuplicates = true, categories = emptyMap())
        val stored = target.exchangeDao().transactions().single()
        assertEquals(Category.SHOPPING, stored.category)
        assertEquals("LEARNED", stored.categoryOrigin)
    }

    @Test fun importedCategoriesNeverBecomeLearningEvidence() = withDb { target ->
        // 文件里的「餐饮美食」是别的 App 给的标签，不是这位用户当下的判断。
        // 让它进学习表等于凭空伪造一百次用户选择，系统会立刻以为自己很懂他。
        val rows = (1..100).map { row("import:$it", amount = "$it.00", categoryName = "餐饮美食") }
        val result = ImportRepository(target).import(rows, skipDuplicates = true, categories = emptyMap())

        assertEquals(100, result.inserted)
        assertEquals(100, target.exchangeDao().transactions().size)
        assertEquals("导入不得产生任何学习证据", 0, target.categoryLearningDao().total())
    }

    @Test fun importingDoesNotApplyLearnedHabitWhenTheUserTurnedLearningOff() = withDb { target ->
        // 用一个不在内置关键词表里的商户，否则「关掉学习」会被关键词层的命中掩盖过去。
        val key = requireNotNull(MerchantNormalizer.normalize("望京小馆"))
        repeat(3) { index ->
            target.categoryLearningDao().insert(
                CategoryLearningEventEntity(
                    transactionId = -(index + 1L), merchantNormalized = key,
                    direction = TransactionType.EXPENSE, category = Category.SHOPPING,
                    evidenceSource = CategoryLearningSource.USER_EDIT, createdAt = 1, updatedAt = 1,
                ),
            )
        }
        ImportRepository(target).import(
            listOf(row("import:1", merchant = "望京小馆", categoryName = null)),
            skipDuplicates = true, categories = emptyMap(), useLearnedCategories = false)
        assertNull("关掉学习就不该再用学习结果", target.exchangeDao().transactions().single().category)
    }

    @Test fun progressIsReportedThroughTheWholeBatch() = withDb { target ->
        val rows = (1..7).map { row("import:$it", amount = "$it.00") }
        val seen = mutableListOf<Int>()
        ImportRepository(target).import(rows, skipDuplicates = true, categories = emptyMap(),
            progress = { done, total -> seen.add(done); assertEquals(7, total) })
        assertEquals(listOf(1, 7), seen) // 每 200 行报一次，末行收尾报总行数
        assertEquals(7, target.exchangeDao().transactions().size)
    }
}
