package com.autoledger.capture

/** parent 是真实布局父节点 id，不能用最近带文本祖先代替。 */
internal class PageLine(val text: String, val parent: Int, val nodeId: Int, val ancestors: List<Int>, val bounds: String? = null)
internal object PageTextLines {
    fun read(root: TextNode, limit: Int = 1600): List<PageLine> {
        val out = mutableListOf<PageLine>()
        var nextId = 0
        fun walk(node: TextNode, depth: Int, parentId: Int, ancestors: List<Int>) {
            if (out.size >= limit || depth > 60) return
            val id = nextId++
            listOfNotNull(node.text?.trim(), node.contentDescription?.trim())
                .filter { it.isNotEmpty() }.distinct().forEach {
                    if (out.size < limit) out += PageLine(it, parentId, id, ancestors, node.boundsInScreen)
                }
            node.children.forEach { walk(it, depth + 1, id, ancestors + id) }
        }
        walk(root, 0, -1, emptyList())
        return out
    }
}
