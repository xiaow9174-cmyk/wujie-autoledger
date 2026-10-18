package com.autoledger.capture

/** 明确字段按角色取值；商品与支付机构不作为商户。 */
internal object MerchantFieldReader {
    sealed interface Result {
        data class Found(val value: String, val label: String, val nodeId: Int) : Result
        data class Conflict(val count: Int) : Result
        data object Missing : Result
        data object Rejected : Result
    }
    private val tiers = listOf(
        listOf("商户全称", "收款方全称"),
        listOf("商户名称", "商家名称", "商户", "商家"),
        listOf("收款方", "收款人", "付款给", "转账给", "交易对方", "付款对象", "对方"),
    )
    private val boundaries = tiers.flatten() + listOf(
        "商品", "商品说明", "当前状态", "支付时间", "付款时间", "交易时间", "转账时间",
        "支付方式", "付款方式", "收单机构", "订单号", "交易单号", "商户单号", "备注", "收款方备注",
    )
    private fun normalLabel(text: String) = text.trim().trimEnd(':', '：').trim()
    fun describe(result: Result): String = when (result) {
        is Result.Found -> "明确字段=${result.label}；取值节点=${result.nodeId}"
        is Result.Conflict -> "商户字段冲突；不同候选=${result.count}"
        Result.Rejected -> "商户标签存在，但同字段区域没有有效值（边界/值校验拒绝）"
        Result.Missing -> "没有明确商户标签；使用现有描述/页面规则，缺失时不猜"
    }
    fun read(lines: List<PageLine>, valid: (String) -> Boolean): Result {
        val found = mutableListOf<Result.Found>()
        var labelled = false
        for (labels in tiers) {
            lines.forEachIndexed { index, line ->
                labels.forEach { label ->
                    val inline = Regex("^${Regex.escape(label)}(?:\\s*[:：]\\s*|\\s+)(.+)$")
                        .matchEntire(line.text)?.groupValues?.get(1)?.trim()
                    if (inline != null || normalLabel(line.text) == label) labelled = true
                    if (inline != null && valid(inline)) found += Result.Found(inline, label, line.nodeId)
                    if (normalLabel(line.text) == label) {
                        for (next in lines.drop(index + 1).take(4)) {
                            val inField = next.parent == line.parent || line.nodeId in next.ancestors ||
                                (line.parent > 0 && line.parent in next.ancestors) || next.nodeId == line.nodeId
                            if (!inField) break
                            if (normalLabel(next.text) in boundaries) break
                            if (next.text in setOf("帮助", "说明", "查看", "详情", "ⓘ", "i")) continue
                            if (valid(next.text)) found += Result.Found(next.text, label, next.nodeId)
                            break
                        }
                    }
                }
            }
        }
        val distinct = found.distinctBy { it.value }
        if (distinct.size > 1) {
            val legal = distinct.filter { it.label in tiers.first() }.singleOrNull()
            if (legal != null && distinct.all { it == legal || (it.label in tiers[1] && legal.value.contains(it.value)) }) return legal
            return Result.Conflict(distinct.size)
        }
        return distinct.singleOrNull() ?: if (labelled) Result.Rejected else Result.Missing
    }
}
