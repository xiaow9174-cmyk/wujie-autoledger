package com.autoledger.data.local

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.autoledger.data.model.Category
import com.autoledger.data.model.CategorySelection
import com.autoledger.data.model.TransactionType
import com.autoledger.data.repository.CustomCategoryRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigDecimal

/**
 * 自定义分类的真机行为。全部跑在 **in-memory Room** 上，不碰用户数据库。
 *
 * 这一组测试最关心的是那条红线：**删分类绝不删账单**，
 * 以及改绑与删除必须原子完成。
 */
@RunWith(AndroidJUnit4::class)
class CustomCategoryRepositoryTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun db() = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()

    private fun <T> withDb(block: suspend (AppDatabase) -> T): T = runBlocking {
        val target = db()
        try { block(target) } finally { target.close() }
    }

    private fun tx(target: AppDatabase, fingerprint: String, customCategoryId: Long? = null): Long =
        runBlocking {
            target.transactionDao().insert(
                TransactionEntity(
                    amount = BigDecimal("12.34"), transactionType = TransactionType.EXPENSE,
                    merchant = "奶茶店", occurredAt = 1000, sourcePackage = "manual",
                    sourceNotificationKey = "", sourceNotificationId = 0, rawNotificationText = "",
                    category = Category.OTHER, userConfirmed = true, categoryOrigin = "USER",
                    note = null, relatedTransactionId = null, fingerprint = fingerprint,
                    createdAt = 1000, customCategoryId = customCategoryId,
                ),
            )
        }

    // ── 基础 CRUD ────────────────────────────────────────────────

    @Test fun createsReadsAndUpdatesWithoutTouchingId() = withDb { target ->
        val repo = CustomCategoryRepository(target)
        val id = repo.create("奶茶", "drink", "rose")

        val created = requireNotNull(repo.find(id))
        assertEquals("奶茶", created.name)
        assertEquals("drink", created.iconKey)
        assertEquals("rose", created.tintKey)

        repo.update(id, "咖啡奶茶", "coffee", "amber")
        val updated = requireNotNull(repo.find(id))
        assertEquals("改名后 id 必须不变，否则账单引用会断", id, updated.id)
        assertEquals("咖啡奶茶", updated.name)
        assertEquals("coffee", updated.iconKey)
        assertEquals("amber", updated.tintKey)
        assertEquals(1, repo.all().size)
    }

    @Test fun rejectsBlankTooLongDuplicateAndBuiltinNames() = withDb { target ->
        val repo = CustomCategoryRepository(target)
        listOf("   ", "").forEach {
            try { repo.create(it, "tag", "slate"); fail("空白名应被拒绝：$it") }
            catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("不能为空")) }
        }
        try { repo.create("一".repeat(17), "tag", "slate"); fail("超长名应被拒绝") }
        catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("最多")) }
        try { repo.create("餐饮", "tag", "slate"); fail("与内置分类同名应被拒绝") }
        catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("系统分类")) }

        val tea = repo.create("Tea", "tag", "slate")
        val coffee = repo.create("Coffee", "tag", "slate")
        // 数据库唯一索引只认逐字相同，大小写靠仓库侧补上。
        try { repo.create("tea", "tag", "slate"); fail("大小写不同的重名应被拒绝") }
        catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("已存在")) }
        try { repo.update(tea, "COFFEE", "tag", "slate"); fail("改名撞上别人应被拒绝") }
        catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("已存在")) }
        // 改成自己的原名（只换大小写）不算撞名。
        repo.update(tea, "TEA", "tag", "slate")
        assertEquals("TEA", repo.find(tea)!!.name)
        // 撞名被拒之后，另一个分类一个字都不能被动过。
        assertEquals("Coffee", repo.find(coffee)!!.name)
    }

    @Test fun unknownIconOrTintKeyIsNormalisedToDefault() = withDb { target ->
        val repo = CustomCategoryRepository(target)
        val id = repo.create("测试", "not-an-icon", "not-a-tint")
        val row = requireNotNull(repo.find(id))
        assertEquals("tag", row.iconKey)
        assertEquals("slate", row.tintKey)
    }

    // ── 引用与删除 ──────────────────────────────────────────────

    @Test fun countsEveryBillUsingTheCategory() = withDb { target ->
        val repo = CustomCategoryRepository(target)
        val id = repo.create("奶茶", "drink", "rose")
        repeat(5) { tx(target, "fp-$it", customCategoryId = id) }

        assertEquals(5, repo.usageCount(id))
        assertEquals(0, repo.usageCount(id + 999))
    }

    @Test fun refusesToDeleteACategoryBillsStillUse() = withDb { target ->
        val repo = CustomCategoryRepository(target)
        val id = repo.create("奶茶", "drink", "rose")
        repeat(3) { tx(target, "fp-$it", customCategoryId = id) }

        try { repo.deleteUnused(id); fail("正在使用的分类不能直接删") }
        catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("3 笔账单")) }
        // 拒绝之后什么都没动。
        assertEquals("分类还留着", 1, repo.all().size)
        assertEquals("账单也没被动过", 3, target.exchangeDao().transactions().size)
        assertEquals(3, repo.usageCount(id))
    }

    @Test fun deletesUnusedCategory() = withDb { target ->
        val repo = CustomCategoryRepository(target)
        val id = repo.create("奶茶", "drink", "rose")
        repo.deleteUnused(id)
        assertEquals(0, repo.all().size)
    }

    @Test fun replaceAndDeleteRebindsEveryBillAndKeepsThem() = withDb { target ->
        val repo = CustomCategoryRepository(target)
        val id = repo.create("奶茶", "drink", "rose")
        val ids = (0 until 5).map { tx(target, "fp-$it", customCategoryId = id) }

        repo.replaceAndDelete(id, CategorySelection.BuiltIn(Category.FOOD))

        assertEquals("分类必须被删掉", 0, repo.all().size)
        val rows = target.exchangeDao().transactions()
        assertEquals("一笔账单都不能少", 5, rows.size)
        assertTrue(rows.all { it.category == Category.FOOD })
        assertTrue("改绑后不能再指向已删除的 id", rows.all { it.customCategoryId == null })
        assertTrue(ids.all { id -> rows.any { it.id == id } })
        // 改绑不改变「用户确认过」这个事实。
        assertTrue(rows.all { it.userConfirmed && it.categoryOrigin == "USER" })
    }

    @Test fun replaceAndDeleteToAnotherCustomCategory() = withDb { target ->
        val repo = CustomCategoryRepository(target)
        val a = repo.create("奶茶", "drink", "rose")
        val b = repo.create("咖啡", "coffee", "amber")
        repeat(5) { tx(target, "fp-$it", customCategoryId = a) }

        repo.replaceAndDelete(a, CategorySelection.Custom(b))

        assertEquals("A 应被删除", null, repo.find(a))
        assertEquals("B 必须保留", "咖啡", repo.find(b)!!.name)
        val rows = target.exchangeDao().transactions()
        assertEquals(5, rows.size)
        assertTrue(rows.all { it.customCategoryId == b })
        assertTrue(rows.all { it.category == Category.OTHER })
        assertEquals(0, repo.usageCount(a))
        assertEquals(5, repo.usageCount(b))
    }

    @Test fun failingDuringReplaceRollsBackBothSides() = withDb { target ->
        val repo = CustomCategoryRepository(target)
        val id = repo.create("奶茶", "drink", "rose")
        repeat(4) { tx(target, "fp-$it", customCategoryId = id) }

        val result = runCatching {
            repo.replaceAndDelete(id, CategorySelection.BuiltIn(Category.FOOD)) { error("disk failure") }
        }
        assertTrue(result.isFailure)
        assertEquals("分类必须还在", 1, repo.all().size)
        val rows = target.exchangeDao().transactions()
        assertEquals("账单分类不能被改到一半", 4, rows.size)
        assertTrue("改绑要整体回滚", rows.all { it.customCategoryId == id })
        assertTrue(rows.all { it.category == Category.OTHER })
    }

    @Test fun cannotReplaceOntoTheCategoryBeingDeleted() = withDb { target ->
        val repo = CustomCategoryRepository(target)
        val id = repo.create("奶茶", "drink", "rose")
        runCatching { repo.replaceAndDelete(id, CategorySelection.Custom(id)) }
            .onSuccess { fail("把账单改绑回正在删除的分类应被拒绝") }
            .onFailure { assertTrue(it.message!!.contains("正在删除")) }
        assertEquals("分类没有被误删", 1, repo.all().size)
        assertEquals(0, target.exchangeDao().transactions().size)
    }
}
