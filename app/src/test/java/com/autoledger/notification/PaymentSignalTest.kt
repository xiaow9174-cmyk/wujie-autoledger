package com.autoledger.notification

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 支付信号判定。
 *
 * 这套词表的每一行都直接决定「一条通知要不要继续往下走」，而两种错误代价不对称：
 * 漏掉真账用户对账时能发现，误放营销进待确认只是多看一眼——
 * **但把真账判成噪声就直接少一笔账**，所以强信号与噪声的优先级必须写死。
 */
class PaymentSignalTest {

    @Test
    fun strongSignalsCoverTheVerifiedFormats() {
        listOf(
            "微信支付: 已支付¥9.00",
            "支付宝 付款成功",
            "您尾号1234账户消费人民币35.60元",
            "已到账",
            "退款成功",
            "交易成功",
        ).forEach { assertTrue("「$it」应判为强支付信号", PaymentSignal.hasStrongSignal(it)) }
    }

    @Test
    fun bareChannelNameAndAmountIsNotEnough() {
        // SmartLedger 踩过的坑：企业号「每天5元干饭」这类文案里有「微信支付」也有「元」，
        // 但没有一个说明交易已完成的动词。
        assertFalse(PaymentSignal.hasStrongSignal("微信支付 满5元减2元"))
        assertFalse(PaymentSignal.hasStrongSignal("微信支付 每天5元干饭"))
        assertFalse(PaymentSignal.hasStrongSignal("支付宝 预计可用额度 20 元"))
    }

    @Test
    fun promoWordsAreNoiseOnlyWhenNoStrongSignal() {
        assertTrue(PaymentSignal.looksLikeNoise("点击领取优惠券"))
        assertTrue(PaymentSignal.looksLikeNoise("您的快递已发货"))
        assertTrue(PaymentSignal.looksLikeNoise("验证码 123456"))
        assertTrue(PaymentSignal.looksLikeNoise("额度提升至 50000 元"))
    }

    @Test
    fun strongSignalAlwaysBeatsNoiseWords() {
        // 「已优惠」会出现在真实支付回执里。噪声判定让位于强信号，
        // 否则会把真账过滤掉——那比误记更难被发现。
        val realPayment = "微信支付: 已支付¥9.00，已优惠2.00元"
        assertTrue(PaymentSignal.hasStrongSignal(realPayment))
        assertFalse("有强信号就不算噪声", PaymentSignal.looksLikeNoise(realPayment))
        assertTrue(PaymentSignal.isPaymentLike(realPayment))
    }

    @Test
    fun blankTextIsNeitherSignalNorNoise() {
        assertFalse(PaymentSignal.hasStrongSignal(""))
        assertFalse(PaymentSignal.hasStrongSignal("   "))
        assertFalse(PaymentSignal.looksLikeNoise(""))
        assertFalse(PaymentSignal.isPaymentLike(""))
    }

    @Test
    fun isPaymentLikeRequiresBothConditions() {
        assertTrue(PaymentSignal.isPaymentLike("付款成功 ¥12.00"))
        assertFalse("纯营销不是支付", PaymentSignal.isPaymentLike("限时活动 抽奖"))
        assertFalse("没有完成态动词的不是支付", PaymentSignal.isPaymentLike("微信支付 5元"))
    }
}
