package com.autoledger.capture

import com.autoledger.notification.PaymentSignal

/**
 * 一次页面读取**读到了什么状态**。
 *
 * ## 为什么必须分开
 *
 * 「读不到金额」这四个字把好几种完全不同的情况混成了一件：窗口还没出现、页面还没有文字、
 * 页面还在加载、页面有交易文本但格式不认识、这根本就是一个普通页面。
 * 它们的排查方向和修复手段各不相同，混成一条诊断只会把人指错方向——
 * 真机日志里那条「窗口节点存在但没有任何可读文本」和后面那条「只有微信支付和进度条」
 * 就是被混在一起的两件事。
 *
 * 前三种（[ROOT_MISSING] / [NO_TEXT] / [LOADING]）是**暂时的**，用有界重试跨过去；
 * 后两种是**结论**，直接决定要不要记诊断。
 */
enum class PageReadState {
    /** 根节点暂时不存在（窗口正在切换、页面还没挂上）。 */
    ROOT_MISSING,

    /** 根节点存在，但整棵树没有任何可读文字。 */
    NO_TEXT,

    /** 正在加载：只有加载文案（例如「微信支付」）或进度控件。 */
    LOADING,

    /** 已有可识别的交易内容（完成态短语或金额）。 */
    TRANSACTION,

    /** 普通非交易页面：聊天、公众号文章、列表。 */
    NON_TRANSACTION,
}

/**
 * 页面状态判定。**纯函数**，只依赖可读文本与节点类型，因此能用合成树在 JVM 上测。
 */
internal object PageReadClassifier {

    fun classify(root: TextNode): PageReadState {
        val text = PageTextLines.read(root).joinToString(" ") { it.text }
        val progress = hasProgressIndicator(root)
        return when {
            // 页面还没有文字：有进度控件就是「在加载」，没有就是「什么都没读到」。
            // 这两者的区别在真机日志里是「要不要再等一会儿」和「这一页确实读不出东西」。
            text.isBlank() && progress -> PageReadState.LOADING
            text.isBlank() -> PageReadState.NO_TEXT
            // **交易内容优先于进度控件**：页面上还有别的地方在转圈（推荐位、刷新按钮）
            // 时不能因此把一整页真实交易忽略掉。
            hasTransactionContent(text) -> PageReadState.TRANSACTION
            progress || isPlaceholderOnly(text) -> PageReadState.LOADING
            else -> PageReadState.NON_TRANSACTION
        }
    }

    /**
     * 「这一页有交易内容」= 有完成态短语，或有一个带货币符号的金额。
     *
     * 与解析器的判据同源（[PaymentSignal.hasStrongSignal]）：两者不一致时，
     * 状态会说「有交易内容」而解析器说「认不出」，那正是 `PAGE_UNSUPPORTED` 要报的情况。
     */
    fun hasTransactionContent(text: String): Boolean =
        PaymentSignal.hasStrongSignal(text) || CURRENCY_AMOUNT.containsMatchIn(text)

    /** 深度优先找进度控件。`ProgressBar` 是系统控件名，子类也带这个词。 */
    fun hasProgressIndicator(root: TextNode): Boolean {
        fun walk(node: TextNode, depth: Int): Boolean {
            if (depth > MAX_DEPTH) return false
            if (node.className?.contains(PROGRESS_CLASS) == true) return true
            return node.children.any { walk(it, depth + 1) }
        }
        return walk(root, 0)
    }

    /**
     * 整页只有渠道名或明确的加载文案——**没有任何可读内容的占位态**。
     *
     * 真机日志里那一页在正文出现之前读到的是唯一一行「微信支付」和一个进度条；
     * 进度条不一定每次都出现，所以这一条是补充判据，不是主要判据。
     */
    private fun isPlaceholderOnly(text: String): Boolean =
        text.trim() in PLACEHOLDER_ONLY

    private const val MAX_DEPTH = 40
    private const val PROGRESS_CLASS = "ProgressBar"

    private val CURRENCY_AMOUNT = Regex("""(?:¥|￥)\s*\d""")

    private val PLACEHOLDER_ONLY = setOf(
        "微信支付", "微信", "支付宝", "Alipay", "支付",
        "加载中", "正在加载", "请稍候", "Loading",
    )
}
