package com.autoledger.util

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 金额的显示格式。
 *
 * 只用于展示——存储与运算始终用 [BigDecimal] 原值，不要把格式化后的字符串拿回去参与计算。
 */
object MoneyFormat {

    /**
     * 两位小数，带 ¥ 前缀。
     *
     * 求和结果的小数位继承自源数据（解析出的金额都是两位），这里统一到两位只是为了让
     * 「0」显示成「0.00」这样整齐。
     */
    fun display(amount: BigDecimal): String =
        "¥" + amount.setScale(2, RoundingMode.HALF_UP).toPlainString()
}
