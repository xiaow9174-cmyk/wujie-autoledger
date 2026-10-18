package com.autoledger.capture

/** 解析与诊断消费同一不可变快照，不重复访问活动节点。 */
class PageSnapshot private constructor(private val root: TextNode, val truncated: Boolean) : TextNode by root {
    private data class Node(
        override val text: String?, override val contentDescription: String?,
        override val className: String?, override val viewIdResourceName: String?,
        override val boundsInScreen: String?, override val children: List<TextNode>,
    ) : TextNode
    companion object {
        fun capture(root: TextNode, limit: Int = 800): PageSnapshot {
            require(limit > 0)
            var count = 0
            var cut = false
            fun copy(node: TextNode, depth: Int): TextNode? {
                if (count >= limit || depth > 60) { cut = true; return null }
                count++
                val text = node.text
                val desc = node.contentDescription
                val type = node.className
                val id = node.viewIdResourceName
                val bounds = node.boundsInScreen
                val children = node.children.mapNotNull { copy(it, depth + 1) }
                return Node(text, desc, type, id, bounds, children)
            }
            val frozen = checkNotNull(copy(root, 0))
            return PageSnapshot(frozen, cut)
        }
    }
}
