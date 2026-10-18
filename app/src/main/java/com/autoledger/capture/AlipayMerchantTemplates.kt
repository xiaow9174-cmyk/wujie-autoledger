package com.autoledger.capture

import java.math.BigDecimal

/** 根据脱敏真机页面独立实现；不是钱迹反编译代码。只在支付宝提取器内使用。 */
internal object AlipayMerchantTemplates {
    data class Match(val value: String, val nodeId: Int, val template: String)
    private val money = Regex("^[¥￥]?\\s*([0-9]+(?:\\.[0-9]{1,2})?)元?$")
    private val controls = setOf("回首页", "完成", "返回", "支付成功", "付款成功", "更改付款方式", "付款方式", "支付方式", "极速付款", "确认付款")
    private fun confirmationPair(lines: List<PageLine>): Pair<PageLine, BigDecimal>? {
        if (lines.none { it.text == "极速付款" } || lines.any { it.text == "支付成功" }) return null
        val anchor = lines.indexOfFirst { it.text == "更改付款方式" }
        if (anchor < 0) return null
        val name = lines.getOrNull(anchor + 1) ?: return null
        if (name.text.length !in 2..100 || name.text in controls) return null
        var index = anchor + 2
        if (lines.getOrNull(index)?.text in setOf("¥", "￥")) index++
        val price = lines.getOrNull(index) ?: return null
        val value = money.matchEntire(price.text)?.groupValues?.get(1)?.toBigDecimalOrNull() ?: return null
        if (value.signum() <= 0 || (name.parent != price.parent && name.parent !in price.ancestors)) return null
        if (name.bounds == "[0,0][0,0]" || price.bounds == "[0,0][0,0]") return null
        return name to value
    }
    fun confirmationAmount(lines: List<PageLine>): BigDecimal? = confirmationPair(lines)?.second

    fun find(lines: List<PageLine>, amount: BigDecimal, valid: (String) -> Boolean): Match? {
        val text = lines.joinToString(" ") { it.text }
        val template = when {
            lines.any { it.text in setOf("支付成功", "付款成功") } && lines.any { it.text == "回首页" } -> "alipay_success_title"
            text.contains("更改付款方式") && text.contains("极速付款") && !text.contains("支付成功") -> "alipay_confirmation_title"
            else -> return null
        }
        if (template == "alipay_confirmation_title") {
            val pair = confirmationPair(lines) ?: return null
            if (pair.second.compareTo(amount) != 0 || !valid(pair.first.text)) return null
            return Match(pair.first.text, pair.first.nodeId, template)
        }
        val found = mutableListOf<Match>()
        lines.forEachIndexed { index, line ->
            val number = money.matchEntire(line.text)?.groupValues?.get(1)?.toBigDecimalOrNull() ?: return@forEachIndexed
            if (number.compareTo(amount) != 0) return@forEachIndexed
            var before = index - 1
            if (before >= 0 && lines[before].text in setOf("¥", "￥")) before--
            val name = lines.getOrNull(before) ?: return@forEachIndexed
            val related = name.parent == line.parent || name.parent in line.ancestors
            if (!related || name.text in controls || !valid(name.text)) return@forEachIndexed
            if (listOf("银行", "储蓄卡", "信用卡", "账户", "支付中").any { name.text.contains(it) }) return@forEachIndexed
            if (name.bounds == "[0,0][0,0]" || line.bounds == "[0,0][0,0]") return@forEachIndexed
            found += Match(name.text, name.nodeId, template)
        }
        return found.distinctBy { it.value }.singleOrNull()
    }
}
