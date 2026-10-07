package com.autoledger.util

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Test

class MoneyFormatTest {

    @Test
    fun padsToTwoDecimals() {
        assertEquals("¥9.00", MoneyFormat.display(BigDecimal("9")))
        assertEquals("¥0.01", MoneyFormat.display(BigDecimal("0.01")))
    }

    @Test
    fun zeroShowsAsTwoDecimals() {
        // 空汇总传进来的是 BigDecimal.ZERO，标度为 0，直接 toPlainString 会显示成「¥0」
        assertEquals("¥0.00", MoneyFormat.display(BigDecimal.ZERO))
    }
}
