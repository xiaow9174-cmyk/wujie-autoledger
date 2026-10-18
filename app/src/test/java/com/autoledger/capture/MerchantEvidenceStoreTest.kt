package com.autoledger.capture

import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「页面先到、通知后到」的商户证据仓库。
 *
 * 锁住的是**边界**而不是「能存能取」：上限、有效期、认领即消费、候选不唯一就不补。
 * 这几条决定了它会不会把一页的信息补到另一笔账上——那是错账，比不补严重得多。
 */
class MerchantEvidenceStoreTest {

    @Test
    fun sameAmountAndMerchantAtDifferentTimesAreNotCollapsed() {
        val store = MerchantEvidenceStore()
        store.record(evidence(occurredAt = 1_000L), now = 1_000L)
        store.record(evidence(occurredAt = 121_001L, observedAt = 121_001L), now = 121_001L)
        assertEquals(2, store.size())
        assertEquals(1_000L, store.claim("com.tencent.mm", BigDecimal("27.50"), TransactionType.EXPENSE,
            now = 121_001L, occurredAt = 1_000L)?.occurredAt)
        assertEquals(121_001L, store.claim("com.tencent.mm", BigDecimal("27.50"), TransactionType.EXPENSE,
            now = 121_001L, occurredAt = 121_001L)?.occurredAt)
    }

    @Test
    fun retainedEvidenceOutsideTransactionWindowIsNotClaimed() {
        val store = MerchantEvidenceStore()
        store.record(evidence(), now = 1_000L)
        assertNull(store.claim("com.tencent.mm", BigDecimal("27.50"), TransactionType.EXPENSE,
            now = 62_000L, occurredAt = 62_000L))
        assertEquals(1, store.size())
    }

    private fun evidence(
        merchant: String = "遇见小面",
        amount: String = "27.50",
        source: String = "com.tencent.mm",
        occurredAt: Long = 1_000L,
        observedAt: Long = 1_000L,
        type: TransactionType = TransactionType.EXPENSE,
    ) = MerchantEvidenceStore.Evidence(
        sourcePackage = source,
        amount = BigDecimal(amount),
        merchant = merchant,
        occurredAt = occurredAt,
        observedAt = observedAt,
        transactionType = type,
    )

    @Test
    fun anEvidenceIsClaimedOnceAndNeverReused() {
        val store = MerchantEvidenceStore()
        store.record(evidence(), now = 1_000L)

        assertEquals("遇见小面", store.claim("com.tencent.mm", BigDecimal("27.50"), TransactionType.EXPENSE, now = 1_100L)?.merchant)
        assertNull("同一条证据不能被第二笔账再领一次", store.claim("com.tencent.mm", BigDecimal("27.50"), TransactionType.EXPENSE, now = 1_200L))
        assertEquals(0, store.size())
    }

    @Test
    fun amountsAreComparedAsMoneyNotAsText() {
        // `27.5` 与 `27.50` 是同一笔钱。文本比较会让它们互相错过。
        val store = MerchantEvidenceStore()
        store.record(evidence(amount = "27.5"), now = 1_000L)

        assertEquals("遇见小面", store.claim("com.tencent.mm", BigDecimal("27.50"), TransactionType.EXPENSE, now = 1_100L)?.merchant)
    }

    @Test
    fun sourceAndDirectionMustMatch() {
        val store = MerchantEvidenceStore()
        store.record(evidence(), now = 1_000L)

        assertNull("别的来源不认", store.claim("com.eg.android.AlipayGphone", BigDecimal("27.50"), TransactionType.EXPENSE, now = 1_100L))
        assertNull("方向不同不认（支付页读到的是支出，不能补到一笔收入上）", store.claim("com.tencent.mm", BigDecimal("27.50"), TransactionType.INCOME, now = 1_100L))
        assertEquals("都没消费掉，证据还在", 1, store.size())
    }

    @Test
    fun twoCandidatesWithTheSameAmountAreNotGuessedBetween() {
        // 同一来源同一金额的两条证据：哪一条属于这笔账无从判断，宁可都不补。
        val store = MerchantEvidenceStore()
        store.record(evidence(merchant = "遇见小面"), now = 1_000L)
        store.record(evidence(merchant = "瑞幸咖啡"), now = 1_100L)

        assertNull(store.claim("com.tencent.mm", BigDecimal("27.50"), TransactionType.EXPENSE, now = 1_200L))
        assertEquals("不猜，也不消耗", 2, store.size())
    }

    @Test
    fun evidenceExpiresAndIsPurgedOnUse() {
        val store = MerchantEvidenceStore(ttlMillis = 60_000L)
        store.record(evidence(), now = 1_000L)

        assertNull(store.claim("com.tencent.mm", BigDecimal("27.50"), TransactionType.EXPENSE, now = 1_000L + 60_001L))
        assertEquals("过期即丢弃，不留待下次", 0, store.size())
    }

    @Test
    fun theStoreIsBounded() {
        val store = MerchantEvidenceStore(capacity = 3)
        repeat(10) { index ->
            store.record(evidence(amount = "${index + 1}.00", observedAt = 1_000L), now = 1_000L)
        }

        assertEquals(3, store.size())
        // 留下的是最近的三条（金额 8.00 / 9.00 / 10.00）：老的先被挤掉。
        assertNull(store.claim("com.tencent.mm", BigDecimal("1.00"), TransactionType.EXPENSE, now = 1_000L))
        assertEquals("遇见小面", store.claim("com.tencent.mm", BigDecimal("10.00"), TransactionType.EXPENSE, now = 1_000L)?.merchant)
    }

    @Test
    fun repeatingTheSamePageEventDoesNotFillUpTheStore() {
        // 无障碍会对同一个页面回调多次，重复的同一条证据不该挤掉别的证据。
        val store = MerchantEvidenceStore(capacity = 3)
        store.record(evidence(amount = "11.00"), now = 1_000L)
        repeat(5) { store.record(evidence(), now = 1_000L + it) }
        store.record(evidence(amount = "12.00"), now = 1_100L)

        assertEquals(3, store.size())
        assertTrue(store.pendingSources().all { it == "com.tencent.mm" })
    }

    @Test
    fun restartingTheAppDropsEverything() {
        // 明确的行为：证据只在进程内。新实例就是空的——不落库是刻意的取舍。
        val store = MerchantEvidenceStore()
        store.record(evidence(), now = 1_000L)
        assertEquals(1, store.size())

        val afterRestart = MerchantEvidenceStore()

        assertEquals(0, afterRestart.size())
        assertNull(afterRestart.claim("com.tencent.mm", BigDecimal("27.50"), TransactionType.EXPENSE, now = 1_100L))
    }
}
