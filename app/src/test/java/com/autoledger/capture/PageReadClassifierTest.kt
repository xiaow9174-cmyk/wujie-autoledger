package com.autoledger.capture

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 页面读取状态的判定。
 *
 * 这一组用例把真机日志里的三种「读不到内容」拆开：**窗口没出现**、**窗口在但没有文字**、
 * **只有加载内容**。旧实现把它们混成一句「窗口节点存在但没有任何可读文本」，
 * 事后完全看不出当时卡在哪一步。
 */
class PageReadClassifierTest {

    private class Node(
        override val text: String? = null,
        override val contentDescription: String? = null,
        override val className: String? = null,
        override val children: List<TextNode> = emptyList(),
    ) : TextNode

    @Test
    fun aTreeWithNoReadableTextAndNoProgressIsJustEmptyNotLoading() {
        val root = Node(
            className = "android.widget.FrameLayout",
            children = listOf(Node(className = "android.widget.LinearLayout"), Node()),
        )

        assertEquals(PageReadState.NO_TEXT, PageReadClassifier.classify(root))
    }

    @Test
    fun theRealLoadingWindowReadsAsLoading() {
        // 真机日志 2026-10-02 23:24:17 那一页：一个 FrameLayout，里面只有「微信支付」和进度条。
        val root = Node(
            className = "android.widget.FrameLayout",
            children = listOf(
                Node(text = "微信支付", className = "android.widget.TextView"),
                Node(className = "android.widget.ProgressBar"),
            ),
        )

        assertEquals(PageReadState.LOADING, PageReadClassifier.classify(root))
    }

    @Test
    fun aPlaceholderWithNoProgressControlAlsoCountsAsLoading() {
        // 进度控件不一定每次都出现在树里，所以「整页只有支付渠道名」也算占位态。
        val root = Node(text = "微信支付")

        assertEquals(PageReadState.LOADING, PageReadClassifier.classify(root))
    }

    @Test
    fun aProgressBarElsewhereOnThePageNeverHidesRealTransactionContent() {
        // 「不能因为出现一个 ProgressBar 就忽略整页」。
        val root = Node(
            className = "android.widget.FrameLayout",
            children = listOf(
                Node(text = "支付成功", className = "android.widget.TextView"),
                Node(text = "-12.00", className = "android.widget.TextView"),
                Node(className = "android.widget.ProgressBar"),
            ),
        )

        assertEquals(PageReadState.TRANSACTION, PageReadClassifier.classify(root))
    }

    @Test
    fun aCompletedPaymentPageIsTransactionContent() {
        assertEquals(
            PageReadState.TRANSACTION,
            PageReadClassifier.classify(Node(text = "当前状态 支付成功")),
        )
    }

    @Test
    fun anAmountOnItsOwnIsEnoughToCallThePageTransactionShaped() {
        // 有金额但没有完成态短语：状态说「像交易」，由提取器说「认不出」并记 PAGE_UNSUPPORTED。
        assertEquals(
            PageReadState.TRANSACTION,
            PageReadClassifier.classify(Node(text = "合计 ¥36.80")),
        )
    }

    @Test
    fun aChatPageIsPlainNonTransaction() {
        assertEquals(
            PageReadState.NON_TRANSACTION,
            PageReadClassifier.classify(Node(text = "王俊", children = listOf(Node(text = "晚上一起吃饭")))),
        )
        assertEquals(
            PageReadState.NON_TRANSACTION,
            PageReadClassifier.classify(Node(text = "付款对象是谁？")),
        )
    }

    @Test
    fun contentDescriptionCountsJustLikeText() {
        val root = Node(
            className = "android.widget.FrameLayout",
            children = listOf(Node(contentDescription = "支付成功")),
        )

        assertEquals(PageReadState.TRANSACTION, PageReadClassifier.classify(root))
    }

    @Test
    fun progressDetectionWalksTheWholeTree() {
        val deep = Node(
            className = "android.widget.FrameLayout",
            children = listOf(
                Node(className = "android.widget.LinearLayout", children = listOf(
                    Node(className = "android.widget.RelativeLayout", children = listOf(
                        Node(className = "android.widget.ProgressBar"),
                    )),
                )),
            ),
        )

        assertEquals(PageReadState.LOADING, PageReadClassifier.classify(deep))
    }

    @Test
    fun anEmptyRootIsNotLoading() {
        assertEquals(PageReadState.NO_TEXT, PageReadClassifier.classify(Node()))
    }
}
