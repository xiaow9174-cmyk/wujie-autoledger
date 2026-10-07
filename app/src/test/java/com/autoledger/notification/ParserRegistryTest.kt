package com.autoledger.notification

import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.model.NotificationData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ParserRegistryTest {

    private fun normalized(packageName: String, title: String? = "微信支付", text: String? = "微信支付: 已支付¥9.00") =
        NotificationNormalizer.normalize(
            NotificationData(
                packageName = packageName,
                notificationKey = "key",
                notificationId = 1,
                postTime = 1_790_064_000_000L,
                flags = 0,
                group = null,
                groupKey = null,
                channelId = null,
                title = title,
                text = text,
                subText = null,
                bigText = null,
                summaryText = null,
                infoText = null,
                template = null,
                textLines = emptyList(),
                extras = emptyMap(),
            )
        )

    private val wechat = WeChatParser()
    private val registry = ParserRegistry(listOf(wechat))

    @Test
    fun dispatchesByPackageName() {
        assertSame(wechat, registry.parserFor("com.tencent.mm"))
    }

    @Test
    fun anUnregisteredSourceGetsNoParser() {
        assertNull(registry.parserFor("com.eg.android.AlipayGphone"))
        assertNull(registry.parserFor("com.android.shell"))
    }

    @Test
    fun anUnregisteredSourceIsUnknownRatherThanSilentlyDropped() {
        val result = registry.parse(normalized("com.eg.android.AlipayGphone"))
        assertTrue("expected Unknown but was $result", result is ParseResult.Unknown)
        assertTrue((result as ParseResult.Unknown).reason.contains("com.eg.android.AlipayGphone"))
        assertEquals(ParserRegistry.REGISTRY_ID, result.parserId)
    }

    @Test
    fun registeredSourceGoesToItsParser() {
        assertTrue(registry.parse(normalized("com.tencent.mm")) is ParseResult.Success)
    }

    /** 第一个匹配的解析器胜出，注册顺序有意义。 */
    @Test
    fun firstMatchingParserWins() {
        val first = object : PaymentParser {
            override val id = "first"
            override val version = 1
            override val packages = setOf("com.tencent.mm")
            override val displayName = "第一个来源"
            override fun isEnabled(settings: com.autoledger.settings.AppSettings) = true
            override fun handles(packageName: String) = true
            override fun parse(notification: NormalizedNotification) =
                ParseResult.Ignore(id, version, "第一个命中")
        }
        val second = object : PaymentParser {
            override val id = "second"
            override val version = 1
            override val packages = setOf("com.tencent.mm")
            override val displayName = "第二个来源"
            override fun isEnabled(settings: com.autoledger.settings.AppSettings) = true
            override fun handles(packageName: String) = true
            override fun parse(notification: NormalizedNotification) =
                ParseResult.Ignore(id, version, "第二个命中")
        }
        val result = ParserRegistry(listOf(first, second)).parse(normalized("com.tencent.mm"))
        assertEquals("第一个命中", (result as ParseResult.Ignore).reason)
    }

    @Test
    fun theDefaultRegistryKnowsWeChat() {
        val default = ParserRegistry.default()
        assertEquals(WeChatParser.ID, default.parserFor("com.tencent.mm")?.id)
    }

    /** 支付宝与银行卡是本轮新增的渠道，默认注册表必须认得它们。 */
    @Test
    fun theDefaultRegistryKnowsAlipayAndBanks() {
        val default = ParserRegistry.default()
        assertEquals(AlipayParser.ID, default.parserFor("com.eg.android.AlipayGphone")?.id)
        assertEquals(BankPaymentParser.ID, default.parserFor("com.icbc")?.id)
        assertNull(default.parserFor("com.android.shell"))
    }

    /**
     * 监听服务的包名白名单从注册表派生——两份列表一旦不一致，
     * 表现就是「某个渠道永远不记账」，所以这里锁住它。
     */
    @Test
    fun supportedPackagesIsDerivedFromTheRegisteredParsers() {
        val supported = ParserRegistry.default().supportedPackages()
        assertTrue("com.tencent.mm" in supported)
        assertTrue("com.eg.android.AlipayGphone" in supported)
        assertTrue(BankPaymentParser.PREAMBLE.all { it in supported })
        assertFalse("com.android.shell" in supported)
    }
}
