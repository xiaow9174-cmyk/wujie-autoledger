package com.autoledger.ui.ledger

import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.MatchField
import com.autoledger.data.model.RuleDirection
import com.autoledger.data.model.TransactionType
import com.autoledger.data.repository.TransactionRepository
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「要不要以后自动归类类似交易吗？」的判定。
 *
 * 这条提示的触发条件很挑，而且**只在用户刚改完分类时出现一次**——真机上很难稳定复现，
 * 所以把判定抽成纯函数，用单测锁住该弹和不该弹的边界。
 */
class AutoRuleOfferTest {

    private fun row(
        category: Category? = null,
        merchant: String? = null,
        source: String = "com.tencent.mm",
        type: TransactionType = TransactionType.EXPENSE,
    ) = TransactionEntity(
        amount = BigDecimal("9.00"),
        transactionType = type,
        merchant = merchant,
        occurredAt = 1_790_064_000_000L,
        sourcePackage = source,
        sourceNotificationKey = "key",
        sourceNotificationId = -1,
        rawNotificationText = "[11条]微信支付: 已支付¥9.00",
        category = category,
        userConfirmed = false,
        categoryOrigin = "NONE",
        fingerprint = "fp",
        createdAt = 0L,
    )

    @Test
    fun offersMerchantFirstWhenTheBillHasOne() {
        val offer = buildAutoRuleOffer(row(merchant = "暨南大学"), Category.FOOD)

        assertEquals(MatchField.MERCHANT, offer?.field)
        assertEquals("暨南大学", offer?.value)
        assertEquals(Category.FOOD, offer?.category)
        assertEquals(RuleDirection.EXPENSE, offer?.direction)
    }

    @Test
    fun fallsBackToSourceWhenThereIsNoMerchant() {
        // 微信支付通知没有商户——没有商户时退回来源，用户在编辑页还能改字段或直接放弃。
        val offer = buildAutoRuleOffer(row(merchant = null), Category.FOOD)

        assertEquals(MatchField.SOURCE, offer?.field)
        assertEquals("com.tencent.mm", offer?.value)
    }

    @Test
    fun aBlankMerchantIsTreatedAsNoMerchant() {
        assertEquals(
            MatchField.SOURCE,
            buildAutoRuleOffer(row(merchant = "   "), Category.FOOD)?.field,
        )
    }

    @Test
    fun doesNotOfferForABillThatAlreadyHadACategory() {
        // 只在「原本是未分类」时问。已经分类过的再问一遍就是骚扰。
        assertNull(buildAutoRuleOffer(row(category = Category.SHOPPING, merchant = "瑞幸咖啡"), Category.FOOD))
    }

    @Test
    fun doesNotOfferForManualEntries() {
        // 手动记账是用户亲手填的，没有「以后自动」这回事。
        assertNull(
            buildAutoRuleOffer(
                row(merchant = "瑞幸咖啡", source = TransactionRepository.MANUAL_SOURCE),
                Category.FOOD,
            ),
        )
    }

    @Test
    fun doesNotOfferWithoutARow() {
        assertNull(buildAutoRuleOffer(null, Category.FOOD))
    }

    @Test
    fun directionFollowsTheBillSoARuleDoesNotLeakIntoOtherDirections() {
        assertEquals(
            RuleDirection.INCOME,
            buildAutoRuleOffer(row(merchant = "某公司", type = TransactionType.INCOME), Category.HOUSING)?.direction,
        )
        assertEquals(
            RuleDirection.ANY,
            buildAutoRuleOffer(row(merchant = "某人", type = TransactionType.TRANSFER), Category.TRANSFER)?.direction,
        )
        assertEquals(
            RuleDirection.ANY,
            buildAutoRuleOffer(row(merchant = "某店", type = TransactionType.REFUND), Category.FOOD)?.direction,
        )
    }
}
