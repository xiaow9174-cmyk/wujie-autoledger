package com.autoledger.util

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyParserTest {

    private fun unique(text: String): BigDecimal? = MoneyParser.uniqueAmount(text)

    @Test
    fun readsTheCurrencyFormsTheAppActuallyEncounters() {
        assertEquals(BigDecimal("3.50"), unique("已支付¥3.50"))
        assertEquals(BigDecimal("88.00"), unique("付款成功 ￥88.00"))
        assertEquals(BigDecimal("1299.00"), unique("1,299.00元"))
        assertEquals(BigDecimal("1299.00"), unique("¥1,299.00"))
        assertEquals(BigDecimal("35.60"), unique("您尾号1234账户消费人民币35.60元"))
    }

    @Test
    fun acceptsIntegersAndOneDecimalPlaces() {
        assertEquals(BigDecimal("88.00"), unique("转账给张三 ¥88"))
        assertEquals(BigDecimal("88.50"), unique("转账给张三 ¥88.5"))
        assertEquals(BigDecimal("8.00"), unique("消费8元"))
    }

    @Test
    fun normalizesToTwoDecimalsWithoutFloatingPoint() {
        // 全程 BigDecimal：0.1 + 0.2 这类浮点误差不允许出现在金额里。
        assertEquals("88.50", unique("付款成功¥88.5")!!.toPlainString())
        assertEquals(BigDecimal("0.01"), unique("已支付¥0.01"))
    }

    @Test
    fun refusesToCarveAValidAmountOutOfALongNumber() {
        // 长数字本身没有货币标记，不能被当成金额；带货币标记但小数位超界的也不能截断。
        assertNull(unique("订单流水 1234.5678"))
        assertNull(unique("已支付¥1234.5678"))
        assertNull(unique("已支付¥9.000"))
    }

    @Test
    fun rejectsMalformedThousandSeparatorsInsteadOfMisreadingThem() {
        // `12,34.56` 不是合法分组，静默去掉逗号会把 12.34 读成 1234.56。
        assertNull(unique("消费12,34.56元"))
        assertEquals(BigDecimal("1234.56"), unique("消费1,234.56元"))
    }

    @Test
    fun neverTreatsDollarAmountsAsRmb() {
        // 把美元当成人民币是金额错了，比识别不出来更糟。
        assertNull(unique("total $35.60"))
    }

    @Test
    fun picksTheAmountBoundToATransactionPhraseOverTheOneOnTheSide() {
        // 余额不是本笔金额；`消费` 紧挨着的那个才是。
        assertEquals(
            BigDecimal("35.60"),
            unique("您尾号1234账户消费人民币35.60元，可用余额5000.00元"),
        )
    }

    @Test
    fun reportsAmbiguityInsteadOfTakingTheFirstCandidate() {
        // 两笔消费各带一个金额，上下文强度完全一样——谁是本笔交易金额分不出来。
        val text = "消费 ¥35.60，消费 ¥5.00"
        val scan = MoneyParser.scan(text)
        assertTrue("expected Ambiguous but was $scan", scan is MoneyParser.Scan.Ambiguous)
        assertNull("平分秋色时绝不能返回某一个", MoneyParser.uniqueAmount(text))
    }

    @Test
    fun aClearWinnerIsStillPickedWhenTheContextsDiffer() {
        // 有强弱之分时可以判定：积分抵扣那个数没有交易动词，不该让人再选一次。
        assertEquals(BigDecimal("35.60"), unique("付款成功 ¥35.60，积分抵扣 ¥1.00"))
    }

    @Test
    fun doesNotConfuseTimeDateOrCardTailForAnAmount() {
        assertNull(unique("2026年9月25日 12:30"))
        assertNull(unique("尾号1234"))
        assertNull(unique("订单编号 88"))
        // 日期/时间出现在金额之前也不该把真实金额一起排掉——中间隔着交易动词。
        assertEquals(BigDecimal("35.60"), unique("2026年9月25日 消费 ¥35.60"))
    }

    @Test
    fun aBareNumberWithoutAnyMoneyMarkerIsNotACandidate() {
        assertNull(unique("本次步数 8800"))
        assertTrue(MoneyParser.candidates("本次步数 8800").isEmpty())
    }

    @Test
    fun candidateCarriesMarkersSoCallersCanExplainTheScore() {
        val candidate = MoneyParser.candidates("付款成功 ¥35.60").single()
        assertEquals(BigDecimal("35.60"), candidate.amount)
        assertTrue("应记录货币标记", candidate.markers.contains("¥"))
        assertTrue("应记录交易动词", candidate.markers.contains("付款"))
        assertTrue("动词 + 货币标记的分数应明显高于裸金额", candidate.score >= MoneyParser.MIN_SCORE)
    }

    @Test
    fun blankInputYieldsNothing() {
        assertTrue(MoneyParser.candidates("").isEmpty())
        assertTrue(MoneyParser.candidates("   ").isEmpty())
        assertEquals(MoneyParser.Scan.None, MoneyParser.scan(""))
    }
}
