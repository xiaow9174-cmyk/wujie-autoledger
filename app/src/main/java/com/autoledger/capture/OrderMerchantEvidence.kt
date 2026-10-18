package com.autoledger.capture

import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal

/** 订单提供对象元数据，不证明资金交易成立；只能补已有唯一支出。 */
data class OrderMerchantEvidence(val merchant: String, val amount: BigDecimal, val orderedAt: Long, val paymentPackage: String?) {
    fun matchingBill(rows: List<TransactionEntity>): TransactionEntity? = rows.filter {
        it.transactionType == TransactionType.EXPENSE && it.amount.compareTo(amount) == 0 &&
            it.occurredAt >= orderedAt && it.occurredAt - orderedAt <= WINDOW_MILLIS
    }.singleOrNull()

    companion object { const val WINDOW_MILLIS = 60_000L }
}

object OrderMerchantExtractor {
    private val payment = Regex("(?:在线支付|微信支付|支付宝支付)\\s*[¥￥]\\s*([0-9]+(?:\\.[0-9]{1,2})?)")
    private val name = Regex("^[一-龥A-Za-z][一-龥A-Za-z0-9（）()· .-]{1,79}$")
    private val blocked = Regex("待支付|待付款|未支付|支付失败|交易关闭|已取消|退款成功")
    fun extract(root: TextNode): OrderMerchantEvidence? {
        val lines = PageTextLines.read(root)
        val texts = lines.map { it.text }
        val all = texts.joinToString(" ")
        if ("订单详情" !in texts || "订单信息" !in texts || blocked.containsMatchIn(all)) return null
        val greeting = texts.indexOfFirst { it.startsWith("感谢光临") && it.contains("送餐") }
        val info = texts.indexOf("订单信息")
        if (greeting < 0 || info <= greeting) return null
        val candidate = lines.drop(greeting + 1).take(info - greeting - 1)
            .firstOrNull { !it.text.contains("去评价") && it.text.any { ch -> ch in '一'..'龥' || ch.isLetter() } } ?: return null
        if (!name.matches(candidate.text) || Regex("订单|支付|推荐|优惠|领取|总价|返回|评价").containsMatchIn(candidate.text)) return null
        if (candidate.bounds == "[0,0][0,0]") return null
        val payments = payment.findAll(all).toList()
        if (payments.size != 1) return null
        val amount = payments.single().groupValues[1].toBigDecimalOrNull()?.setScale(2) ?: return null
        if (amount.signum() <= 0) return null
        if (all.split("下单时间").size != 2) return null
        val orderedAt = LabelledPageTime.parse("创建时间" + all.substringAfter("下单时间")) ?: return null
        val channel = when {
            payments.single().value.startsWith("支付宝") -> "com.eg.android.AlipayGphone"
            payments.single().value.startsWith("微信") -> "com.tencent.mm"
            else -> null
        }
        return OrderMerchantEvidence(candidate.text, amount, orderedAt, channel)
    }
}
