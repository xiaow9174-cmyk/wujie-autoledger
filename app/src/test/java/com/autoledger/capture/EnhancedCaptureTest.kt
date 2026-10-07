package com.autoledger.capture

import com.autoledger.data.local.PendingTransactionEntity
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 用合成文本树验证增强识别提取与合流语义（真实微信 UI 树待真机样本）。 */
class EnhancedCaptureTest {

    private class Node(
        override val text: String? = null,
        override val contentDescription: String? = null,
        override val className: String? = null,
        override val viewIdResourceName: String? = null,
        override val boundsInScreen: String? = null,
        override val children: List<TextNode> = emptyList(),
    ) : TextNode

    private fun tree(vararg texts: String): TextNode = Node(
        text = texts.firstOrNull(),
        children = texts.drop(1).map { Node(text = it) },
    )

    // ── WeChatTransferExtractor ──

    @Test
    fun extractsAmountFromSyntheticTransferDetailPage() {
        val root = tree("转账", "金额 ¥0.01", "已被接收", "王俊")
        val result = WeChatTransferExtractor().extract(root)

        assertTrue(result != null)
        assertEquals(BigDecimal("0.01"), result!!.amount)
    }

    @Test
    fun readsTheAmountFromContentDescriptionNotOnlyText() {
        // 微信不少金额挂在自定义控件的 contentDescription 上——只读 text 就会「读得到收款人、
        // 读不到金额」，这正是本轮要修的那类失败。
        val root = Node(
            text = "王俊",
            children = listOf(
                Node(text = null, contentDescription = "转账金额 ¥88.00", className = "android.widget.TextView"),
            ),
        )

        assertEquals(BigDecimal("88.00"), WeChatTransferExtractor().extract(root)?.amount)
    }

    @Test
    fun readsTheYuanFormNotOnlyTheYenForm() {
        val root = tree("转账", "转账金额 88.00元", "已被接收")
        assertEquals(BigDecimal("88.00"), WeChatTransferExtractor().extract(root)?.amount)
    }

    @Test
    fun readsCommaGroupedAmountsWholeInsteadOfCarvingASubstring() {
        // `¥1,234.56` 必须整段读成 1234.56，绝不能截成 234.56。
        val root = tree("转账", "转账金额 ¥1,234.56")
        assertEquals(BigDecimal("1234.56"), WeChatTransferExtractor().extract(root)?.amount)
    }

    @Test
    fun neverReadsTheAmountOutOfALongBareNumber() {
        // 没有货币标记的长数字不是金额：读错比读不出糟得多。
        val root = tree("转账编号 1234.5678", "已被接收")
        assertNull(WeChatTransferExtractor().extract(root))
    }

    @Test
    fun refusesToPickWhenTwoAmountsScoreTheSame() {
        // 分不出高下 → 不补全，待确认原样留着让用户选。
        val root = tree("转账", "消费 ¥35.60", "消费 ¥5.00")
        assertNull(WeChatTransferExtractor().extract(root))
    }

    @Test
    fun returnsNullWhenNoAmountOnThePage() {
        assertNull(WeChatTransferExtractor().extract(tree("转账", "已被接收")))
    }

    @Test
    fun aCompletedTransferDetailBecomesCompletePageEvidence() {
        val extracted = WeChatTransferExtractor().extract(
            tree(
                "转账给张三", "-0.10", "当前状态 已被接收",
                "转账时间 2026年10月03日 09:30:05", "转账单号 T202610030001",
            ),
        )

        assertTrue(extracted != null)
        val page = WeChatTransferExtractor().asPageEvidence(extracted!!)
        assertEquals(BigDecimal("0.10"), page.amount)
        assertEquals("张三", page.merchant)
        assertEquals("T202610030001", page.orderId)
        assertEquals(TransactionType.TRANSFER, page.transactionType)
        assertEquals(PageStatus.COMPLETED, page.status)
        assertTrue("页面明确标注了交易时间，才能在通知缺席时生成补记", page.paymentTimeHint != null)
    }

    @Test
    fun qrPaymentFieldLabelsDoNotBecomeATransfer() {
        assertNull(
            WeChatTransferExtractor().extract(
                tree(
                    "扫二维码付款-给张三", "-12.00", "支付成功",
                    "转账时间 2026年10月03日 09:30:05", "转账单号 T202610030001",
                ),
            ),
        )
    }

    @Test
    fun unfinishedOrFailedTransfersAreRecognisedButNeverCompleted() {
        val pending = WeChatTransferExtractor().extract(tree("转账给张三", "¥1.00", "待对方接收"))
        val failed = WeChatTransferExtractor().extract(tree("转账给张三", "¥1.00", "转账失败"))

        assertEquals(PageStatus.PENDING, pending!!.status)
        assertEquals(PageStatus.FAILED, failed!!.status)
    }

    @Test
    fun snapshotCarriesEverythingNeededToDiagnoseAMissedAmount() {
        val root = Node(
            text = "转账金额",
            className = "android.widget.TextView",
            viewIdResourceName = "com.tencent.mm:id/amount",
            boundsInScreen = "[100,200][400,260]",
            children = listOf(Node(contentDescription = "¥88.00", className = "android.view.View")),
        )

        val snapshot = WeChatTransferExtractor().snapshot(root)

        assertEquals(2, snapshot.size)
        assertEquals("转账金额", snapshot[0].text)
        assertEquals("com.tencent.mm:id/amount", snapshot[0].viewIdResourceName)
        assertEquals("[100,200][400,260]", snapshot[0].boundsInScreen)
        // 第二个节点没有 text——只读 text 的实现会完全漏掉它。
        assertEquals("¥88.00", snapshot[1].contentDescription)
        assertNull(snapshot[1].text)
    }

    @Test
    fun snapshotIsBoundedSoOnePageCannotFloodTheLogTable() {
        val root = Node(children = (1..500).map { Node(text = "节点$it") })
        val snapshot = WeChatTransferExtractor().snapshot(root)

        assertTrue("转储必须有上限", snapshot.size <= WeChatTransferExtractor.DEFAULT_SNAPSHOT_LIMIT)
    }

    // ── TransferCompletionCorrelator ──

    private val hour = 3_600_000L

    private fun pending(
        id: Long,
        occurredAt: Long,
        type: TransactionType = TransactionType.TRANSFER,
        amount: BigDecimal? = null,
        merchant: String? = "王俊",
    ) = PendingTransactionEntity(
        id = id,
        fingerprint = "fp-$id",
        amount = amount,
        transactionType = type,
        merchant = merchant,
        occurredAt = occurredAt,
        reason = "微信好友转账",
        parserId = "wechat",
        parserVersion = 2,
        sourcePackage = "com.tencent.mm",
        sourceNotificationKey = "key-$id",
        sourceNotificationId = id.toInt(),
        rawNotificationText = "[转账] 已被接收",
        createdAt = 0,
    )

    private fun event(amount: String?, at: Long, counterparty: String? = null) = CapturedFinancialEvent(
        sourcePackage = "com.tencent.mm",
        captureMethod = CaptureMethod.ACCESSIBILITY,
        eventType = "TRANSFER",
        amount = amount?.let { BigDecimal(it) },
        counterparty = counterparty,
        occurredAt = at,
        rawText = "¥$amount",
    )

    @Test
    fun fillsTheRecentAmountlessTransferPending() {
        val match = TransferCompletionCorrelator.match(
            event = event("0.01", at = 10 * hour),
            pending = listOf(pending(1, occurredAt = 10 * hour - 60_000)),
        )

        assertTrue(match != null)
        assertEquals(1L, match!!.pendingId)
        assertEquals(BigDecimal("0.01"), match.amount)
    }

    @Test
    fun neverCreatesANewTransactionForPendingWithAmountAlready() {
        // 待确认已经有金额，增强事件不应再碰它——更不该生成第二笔账。
        assertNull(
            TransferCompletionCorrelator.match(
                event = event("0.01", at = 10 * hour),
                pending = listOf(pending(1, occurredAt = 10 * hour, amount = BigDecimal("0.01"))),
            ),
        )
    }

    @Test
    fun ignoresPendingsOutsideTheWindow() {
        assertNull(
            TransferCompletionCorrelator.match(
                event = event("0.01", at = 10 * hour),
                pending = listOf(pending(1, occurredAt = 10 * hour - 31 * 60_000)),
            ),
        )
    }

    @Test
    fun counterpartyMatchWinsOverRecency() {
        val p1 = pending(1, occurredAt = 10 * hour - 60_000, merchant = "张三")
        val p2 = pending(2, occurredAt = 10 * hour - 10 * 60_000, merchant = "王俊")
        val match = TransferCompletionCorrelator.match(event("0.01", 10 * hour, counterparty = "王俊"), listOf(p1, p2))

        assertEquals(2L, match!!.pendingId)
    }

    @Test
    fun pageCounterpartyCanEnrichOneUnnamedTransferNotification() {
        // 真机通知只有“[转账] 已被接收”，通常没有对象名；详情页读到对象后应能补上，
        // 但前提仍是窗口内只有这一条匿名转账通知。
        val match = TransferCompletionCorrelator.match(
            event("0.10", 10 * hour, counterparty = "张三"),
            listOf(pending(1, occurredAt = 10 * hour - 5_000, merchant = null)),
        )

        assertEquals(1L, match!!.pendingId)
    }

    @Test
    fun nonTransferPendingsAreNeverMatched() {
        assertNull(
            TransferCompletionCorrelator.match(
                event = event("9.00", at = 10 * hour),
                pending = listOf(pending(1, occurredAt = 10 * hour, type = TransactionType.EXPENSE, merchant = null)),
            ),
        )
    }

    @Test
    fun twoAmountlessTransfersAreAConflictInsteadOfPickingTheNearest() {
        val rows = listOf(
            pending(1, occurredAt = 10 * hour - 5_000, merchant = null),
            pending(2, occurredAt = 10 * hour - 10_000, merchant = null),
        )

        assertNull(TransferCompletionCorrelator.match(event("0.10", 10 * hour), rows))
    }

    @Test
    fun anExplicitCounterpartyNeverFallsBackToADifferentPerson() {
        val rows = listOf(pending(1, occurredAt = 10 * hour, merchant = "李四"))

        assertNull(TransferCompletionCorrelator.match(event("0.10", 10 * hour, counterparty = "张三"), rows))
    }
}
