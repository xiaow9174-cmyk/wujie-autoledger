package com.autoledger.classify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MerchantNormalizerTest {

    @Test
    fun punctuationAndSpacingDoNotSplitTheSameShop() {
        assertEquals(MerchantNormalizer.normalize("瑞幸咖啡望京店"), MerchantNormalizer.normalize("瑞幸咖啡（望京店）"))
        assertEquals(MerchantNormalizer.normalize("瑞幸咖啡望京店"), MerchantNormalizer.normalize("瑞幸咖啡 望京店"))
        assertEquals(MerchantNormalizer.normalize("starbucks"), MerchantNormalizer.normalize("STARBUCKS"))
        assertEquals(MerchantNormalizer.normalize("starbucks"), MerchantNormalizer.normalize("Star bucks"))
    }

    @Test
    fun differentShopsMustNotBeMergedByOverCleaning() {
        // 过度清洗把两个不同的商户合成一个，比漏匹配更难发现——这条是红线。
        assertNotEquals(MerchantNormalizer.normalize("Apple Store"), MerchantNormalizer.normalize("Apple Music"))
        assertNotEquals(MerchantNormalizer.normalize("星巴克广州天河店"), MerchantNormalizer.normalize("星巴克广州石牌店"))
        assertNotEquals(MerchantNormalizer.normalize("京东"), MerchantNormalizer.normalize("京东健康"))
    }

    @Test
    fun paymentChannelsAreNotMerchants() {
        // 微信支付通知的标题就是「微信支付」，照单全收会让所有微信支出共用一个学习键。
        listOf("微信支付", "微信", "支付宝", "Alipay", "云闪付", "银联", "银行卡").forEach {
            assertNull("「$it」是支付渠道，不是交易对方", MerchantNormalizer.normalize(it))
        }
    }

    @Test
    fun channelPrefixIsStrippedToReachTheRealMerchant() {
        assertEquals(MerchantNormalizer.normalize("瑞幸咖啡"), MerchantNormalizer.normalize("支付宝-瑞幸咖啡"))
        assertEquals(MerchantNormalizer.normalize("瑞幸咖啡"), MerchantNormalizer.normalize("微信支付：瑞幸咖啡"))
        assertEquals(MerchantNormalizer.normalize("暨南大学第二食堂"), MerchantNormalizer.normalize("支付宝·暨南大学第二食堂"))
    }

    @Test
    fun unclearChannelWordingIsLeftAloneRatherThanGuessed() {
        // 没有分隔符就不知道后面跟的是不是交易对方，宁可学不到，也不要剥错。
        assertEquals("微信支付给暨南大学第二食堂", MerchantNormalizer.normalize("微信支付给暨南大学第二食堂"))
    }

    @Test
    fun blankInputHasNoLearningKey() {
        assertNull(MerchantNormalizer.normalize(null))
        assertNull(MerchantNormalizer.normalize(""))
        assertNull(MerchantNormalizer.normalize("   "))
        assertNull(MerchantNormalizer.normalize("（）"))
    }
}
