package com.autoledger.data.local

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.model.NotificationData
import com.autoledger.data.repository.TransactionRepository
import com.autoledger.notification.NotificationNormalizer
import com.autoledger.notification.ParseConfidence
import com.autoledger.notification.ParseResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 待确认交易必须活过进程重启。
 *
 * 这一条只能在真实数据库上验证：参考项目把待确认放在进程内的 `ConcurrentHashMap` 里，
 * 进程一被杀就全丢，用户还没来得及看这笔账就消失了。内存数据库测不出这件事——
 * 关掉再打开就什么都没了，等于没测。
 *
 * 所以这里用**文件数据库**：写入 → 关闭 → 重新打开 → 确认还在。
 */
@RunWith(AndroidJUnit4::class)
class PendingTransactionPersistenceTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val dbName = "pending-persistence-test.db"

    private fun open(): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(*AppDatabase.MIGRATIONS)
            .build()

    private fun repositoryOf(db: AppDatabase) =
        TransactionRepository(db.transactionDao(), db.categoryRuleDao(), db.pendingTransactionDao())

    private fun notification(postTime: Long = 1_790_064_000_000L): NormalizedNotification =
        NotificationNormalizer.normalize(
            NotificationData(
                packageName = "com.tencent.mm",
                notificationKey = "0|com.tencent.mm|-1|null|10310",
                notificationId = -1,
                postTime = postTime,
                flags = 0,
                group = null,
                groupKey = null,
                channelId = null,
                title = "微信支付",
                text = "微信支付: 已支付¥12...",
                subText = null,
                bigText = null,
                summaryText = null,
                infoText = null,
                template = null,
                textLines = emptyList(),
                extras = emptyMap(),
            )
        )

    private fun review() = ParseResult.NeedsReview(
        parserId = "test",
        parserVersion = 1,
        reason = "金额被截断，读不出完整数值",
        amount = null,
        transactionType = null,
        merchant = null,
        occurredAt = 1_790_064_000_000L,
        confidence = ParseConfidence.LOW,
    )

    @Test
    fun aPendingTransactionSurvivesClosingAndReopeningTheDatabase() = runBlocking {
        context.deleteDatabase(dbName)
        val first = open()
        try {
            assertTrue(repositoryOf(first).savePending(review(), notification()))
        } finally {
            first.close()
        }

        val second = open()
        try {
            val rows = repositoryOf(second).observePending().first()
            assertEquals("待确认项必须在数据库重开后仍然存在", 1, rows.size)
            assertEquals("金额被截断，读不出完整数值", rows.single().reason)
            assertNull("读不出的金额保持为 null，不猜", rows.single().amount)
            assertEquals("微信支付: 已支付¥12...", rows.single().rawNotificationText)
        } finally {
            second.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun thePendingTableKeepsOneRowPerNotification() = runBlocking {
        context.deleteDatabase(dbName)
        val db = open()
        try {
            val repository = repositoryOf(db)
            assertTrue(repository.savePending(review(), notification()))
            assertTrue("同一条通知的重复投递不该产生第二条待确认", !repository.savePending(review(), notification()))
            assertEquals(1, repository.observePending().first().size)
        } finally {
            db.close()
            context.deleteDatabase(dbName)
        }
    }
}
