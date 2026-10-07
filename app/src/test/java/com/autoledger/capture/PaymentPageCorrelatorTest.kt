package com.autoledger.capture

import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 页面证据与已有账单的关系判定。
 *
 * 这三件事的后果完全不同——补字段、什么都不做、生成一条待确认补记——
 * 而做错了都不会报错，只会静静地记错账，所以判据必须在 JVM 上被钉住。
 */
class PaymentPageCorrelatorTest {

    private fun row(
        id: Long,
        amount: String,
        type: TransactionType = TransactionType.EXPENSE,
        merchant: String? = null,
        merchantEditedByUser: Boolean = false,
        occurredAt: Long = 1_000L,
    ) = TransactionEntity(
        id = id,
        amount = BigDecimal(amount),
        transactionType = type,
        merchant = merchant,
        merchantEditedByUser = merchantEditedByUser,
        occurredAt = occurredAt,
        sourcePackage = "com.tencent.mm",
        sourceNotificationKey = "k$id",
        sourceNotificationId = 0,
        rawNotificationText = "",
        category = null,
        userConfirmed = false,
        fingerprint = "fp$id",
        createdAt = 1_000L,
    )

    @Test
    fun theSameAmountInTheOppositeDirectionIsADifferentTransaction() {
        val rows = listOf(
            row(1, "12.00", TransactionType.EXPENSE),
            row(2, "12.00", TransactionType.INCOME),
            row(3, "13.00", TransactionType.EXPENSE),
        )

        val same = PaymentPageCorrelator.sameAsPage(rows, BigDecimal("12.00"), TransactionType.EXPENSE)

        assertEquals("同额反向不是同一笔", listOf(1L), same.map { it.id })
    }

    @Test
    fun anAmountIsComparedNumericallyNotTextually() {
        val rows = listOf(row(1, "12.0"))

        val same = PaymentPageCorrelator.sameAsPage(rows, BigDecimal("12.00"), TransactionType.EXPENSE)

        assertEquals("12.0 与 12.00 是同一笔钱", 1, same.size)
    }

    @Test
    fun aBillTheUserTouchedIsNeverFillable() {
        val rows = listOf(
            row(1, "12.00", merchant = "已经有的商户"),
            row(2, "12.00"),
            row(3, "12.00", merchantEditedByUser = true),
        )

        val fillable = PaymentPageCorrelator.fillable(rows)

        assertTrue(
            "有商户的不能覆盖、用户清空过的不能填回去；只有「还没人补过」的那一笔可以",
            fillable.map { it.id } == listOf(2L),
        )
    }

    @Test
    fun twoFillableCandidatesAreAConflictNotAChoice() {
        // 两笔同额同向都没有商户：页面上的名字属于哪一笔无从判断。
        val rows = listOf(row(1, "12.00"), row(2, "12.00"))

        val fillable = PaymentPageCorrelator.fillable(
            PaymentPageCorrelator.sameAsPage(rows, BigDecimal("12.00"), TransactionType.EXPENSE),
        )

        assertEquals("保留冲突，交给上层什么都不做", 2, fillable.size)
    }

    @Test
    fun aBlankMerchantCountsAsStillEmpty() {
        val rows = listOf(row(1, "12.00", merchant = "   "))

        assertTrue("空白不是「用户填了名字」", PaymentPageCorrelator.fillable(rows).map { it.id } == listOf(1L))
    }

    @Test
    fun aNearbySameAmountBillIsOnlyACandidateNotAutomaticallyTheSamePayment() {
        val pageTime = 300_000L
        val rows = listOf(row(1, "12.00", occurredAt = pageTime - 120_000L))

        assertEquals(
            "相差两分钟的同额账单不能吞掉当前页面补记",
            null,
            PaymentPageCorrelator.uniqueLikelyBill(
                rows, BigDecimal("12.00"), TransactionType.EXPENSE, pageTime,
            ),
        )
    }

    @Test
    fun twoCloseSameAmountBillsAreAmbiguous() {
        val pageTime = 300_000L
        val rows = listOf(
            row(1, "12.00", occurredAt = pageTime - 5_000L),
            row(2, "12.00", occurredAt = pageTime + 5_000L),
        )

        assertEquals(
            "无法判断页面属于哪一笔时不替用户选择",
            null,
            PaymentPageCorrelator.uniqueLikelyBill(
                rows, BigDecimal("12.00"), TransactionType.EXPENSE, pageTime,
            ),
        )
    }

    @Test
    fun oneCloseBillWithTheSameDirectionIsAUniqueMatch() {
        val pageTime = 300_000L
        val rows = listOf(
            row(1, "12.00", occurredAt = pageTime + 5_000L),
            row(2, "12.00", type = TransactionType.INCOME, occurredAt = pageTime),
        )

        assertEquals(
            1L,
            PaymentPageCorrelator.uniqueLikelyBill(
                rows, BigDecimal("12.00"), TransactionType.EXPENSE, pageTime,
            )?.id,
        )
    }
}
