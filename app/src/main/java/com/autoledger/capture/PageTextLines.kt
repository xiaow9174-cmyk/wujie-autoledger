package com.autoledger.capture

/**
 * 一行可读文本，外加它在树里最近**产生文本的祖先**下标（根为 -1）。
 *
 * 保留父子关系是因为商户名常常被拆成两层，或「标签」与「值」分处两个文本节点：
 * 只把所有文本拼成一整段，就没有「行」与「行之间关系」这两个概念了，只剩按文字猜。
 */
internal class PageLine(val text: String, val parent: Int)

/**
 * 节点树 → 逐行可读文本。微信与支付宝两个提取器共用这一层。
 *
 * 为什么共用：把 `text` 与 `contentDescription` 一视同仁、并逐节点保留父子下标，
 * 是**读不读得到金额 / 商户**的分水岭。两个提取器各写一份，迟早会在「读哪些字段」上漂移，
 * 而漂移的表现是「同一个来源在只读 text 的实现下悄悄开始漏账」。
 */
internal object PageTextLines {
    /** 防御性上限：真实支付页不该有这么深；触到就说明树结构和预期不符。 */
    private const val MAX_DEPTH = 40

    /** 逐行上限：一页几百行已经远超真实支付页，再多只会拖慢读取。 */
    private const val MAX_LINES = 200

    /**
     * 深度优先收集非空可读文本，`text` 与 `contentDescription` 都算。
     *
     * 逐节点保留而不是拼成一个大字符串：商户候选的判断要看「这一行本身像不像名字」。
     */
    fun read(root: TextNode, limit: Int = MAX_LINES): List<PageLine> {
        val out = mutableListOf<PageLine>()

        fun walk(node: TextNode, depth: Int, parentIndex: Int) {
            if (out.size >= limit || depth > MAX_DEPTH) return
            val own = listOfNotNull(
                node.text?.trim()?.takeIf { it.isNotEmpty() },
                node.contentDescription?.trim()?.takeIf { it.isNotEmpty() },
            ).distinct()

            // 一个节点同时在 text 与 contentDescription 上有内容时，后一行把前一行当父节点：
            // 这样「标签在上、值在下」的父子关系在两种字段上都能成立。
            var childParent = parentIndex
            own.forEach { value ->
                out += PageLine(value, parentIndex)
                childParent = out.lastIndex
            }
            node.children.forEach { walk(it, depth + 1, childParent) }
        }

        walk(root, 0, -1)
        return out
    }
}
