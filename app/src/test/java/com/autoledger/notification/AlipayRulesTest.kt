package com.autoledger.notification

import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.model.NotificationData
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 已验证交易句式白名单。
 *
 * 样本来源分两类，测试注释里逐条标明：
 * - **截图转录**：`samples/2026-09-29-alipay-expense-claim-1270.txt`
 * - **真机原文**：`samples/2026-09-28-alipay-350-mypay.txt`
 * 其余为**合成边界**，只用来守住规则边界，不声称是真实格式。
 */
class AlipayRulesTest {

    private fun notification(
        title: String? = null,
        text: String? = null,
        bigText: String? = null,
        textLines: List<String> = emptyList(),
        messages: List<String> = emptyList(),
    ): NormalizedNotification = NotificationNormalizer.normalize(
        NotificationData(
            packageName = AlipayParser.PACKAGE,
            notificationKey = "0|${AlipayParser.PACKAGE}|1|null|10000",
            notificationId = 1,
            postTime = 1_790_064_000_000L,
            flags = 0,
            group = null,
            groupKey = null,
            channelId = null,
            title = title,
            text = text,
            subText = null,
            bigText = bigText,
            summaryText = null,
            infoText = null,
            template = null,
            textLines = textLines,
            extras = emptyMap(),
            messages = messages,
        ),
    )

    private fun hits(n: NormalizedNotification) = AlipayRules.transactions(AlipayRules.fieldsOf(n))

    @Test
    fun theTemplateWhitelistMatchesTheVerifiedSamplesOnly() {
        // 一条样本一条句式；这个列表是契约，扩表必须先加样本与说明。
        assertEquals(
            listOf(AlipayRules.TEMPLATE_AUTO_PAY, AlipayRules.TEMPLATE_EXPENSE_CLAIM),
            AlipayRules.templateIds,
        )
    }

    @Test
    fun theScreenshotSampleYieldsOnlyTheAmountInsideTheSentence() {
        // 截图转录样本：三个金额，交易金额只有句式内部的 12.70。
        val hit = hits(notification(text = "你有一笔12.70元的支出，领最高2.7元满5元提现")).single()

        assertEquals(BigDecimal("12.70"), hit.amount)
        assertEquals(AlipayRules.TEMPLATE_EXPENSE_CLAIM, hit.templateId)
        assertEquals(TransactionType.EXPENSE, hit.type)
        assertFalse(hit.blocked)
    }

    @Test
    fun theVerifiedAutoPaySampleStillCarriesItsMerchant() {
        // 真机样本：商户位置在句式里，必须原样带出。
        val hit = hits(
            notification(text = "你在湖南云数信息科技有限公司有一笔3.50元的免密/自动扣款支付，点此查看详情。"),
        ).single()

        assertEquals(BigDecimal("3.50"), hit.amount)
        assertEquals("湖南云数信息科技有限公司", hit.merchant)
        assertEquals(AlipayRules.TEMPLATE_AUTO_PAY, hit.templateId)
    }

    @Test
    fun whitespaceNewlineAndFullWidthDigitsAreNormalisedBeforeMatching() {
        // 格式差异（空格 / 换行 / 全角数字与小数点）不该让同一句话匹配不到。
        // 这些是**归一化的合成形式**，不是新的真实格式声明。
        val variants = listOf(
            "你有一笔 12.70 元的支出",
            "你有一笔12.70元的\n支出",
            "你有一笔１２．７０元的支出",
            "你有一笔12.70元支出",
        )
        variants.forEach { text ->
            val hit = hits(notification(text = text)).singleOrNull()
            assertEquals("「$text」应命中", BigDecimal("12.70"), hit?.amount)
        }
    }

    @Test
    fun theSameSentenceRepeatedInSeveralFieldsIsOneTransaction() {
        // 同一句被 title 与 text 各写一遍是**一条**通知内容，不是两笔交易。
        val repeated = hits(
            notification(
                title = "支付宝",
                text = "你有一笔12.70元的支出，领最高2.7元满5元提现",
                bigText = "你有一笔12.70元的支出，领最高2.7元满5元提现",
            ),
        )

        assertEquals(1, repeated.size)
    }

    @Test
    fun twoDifferentAmountsFromTwoSentencesStayTwoHits() {
        // 真的出现两条金额不同的句式 → 上层决定不任意挑一笔。
        val found = hits(notification(text = "你有一笔12.70元的支出；你有一笔8.00元的支出"))

        assertEquals(2, found.size)
    }

    @Test
    fun sentencesSplitAcrossFieldsAreNeverStitchedTogether() {
        // 「title = 你有一笔」+「text = 12.70元的支出」是两个无关片段，
        // 拼接后虽然长得像一句，但没有任何一个字段里真的有这句。
        val split = hits(
            notification(title = "你有一笔", text = "12.70元的支出"),
        )

        assertTrue("跨字段拼句必须失败，but was $split", split.isEmpty())
    }

    @Test
    fun aConditionalOrExampleSentenceIsNotACompletedTransaction() {
        listOf(
            "如果你有一笔5.00元的支出",
            "举例：你有一笔5.00元的支出",
            "假设你有一笔5.00元的支出",
        ).forEach { text ->
            val hit = hits(notification(text = text)).single()
            assertTrue("「$text」应被判为非完成语境", hit.blocked)
        }
    }

    @Test
    fun aFailedOrFutureSentenceIsNotACompletedTransaction() {
        listOf(
            "你有一笔50.00元的支出，扣款失败",
            "你有一笔50.00元的支出，将于下月自动扣款",
            "你有一笔50.00元的支出，待付款",
        ).forEach { text ->
            val hit = hits(notification(text = text)).single()
            assertTrue("「$text」应被判为非完成语境", hit.blocked)
        }
    }

    @Test
    fun aCleanSentenceIsNotBlockedByUnrelatedWords() {
        // 保护面：正常回执不能因为出现无关词被拦。
        val hit = hits(
            notification(text = "你有一笔12.70元的支出，领最高2.7元满5元提现"),
        ).single()

        assertFalse(hit.blocked)
    }

    @Test
    fun thePromotionTailIsNeverReadAsAMerchant() {
        // 句式里没有商户位置 → merchant 恒为 null，**不许**把推广尾文当商户。
        val hit = hits(
            notification(text = "你有一笔12.70元的支出，领最高2.7元满5元提现"),
        ).single()

        assertEquals(null, hit.merchant)
    }

    @Test
    fun fieldsOfKeepsEverySupportedFieldAndDropsBlankOnes() {
        val n = notification(
            title = "支付宝",
            text = null,
            textLines = listOf("第1行", ""),
            messages = listOf("消息1"),
        )

        val fields = AlipayRules.fieldsOf(n)

        assertTrue(fields.contains("支付宝"))
        assertTrue(fields.contains("第1行"))
        assertTrue(fields.contains("消息1"))
        assertFalse(fields.contains(""))
    }

    @Test
    fun theSameAmountIsNotCollapsedWhenTheMerchantsDiffer() {
        // 按金额去重会把「两笔同额、不同商户」的证据吞掉，让上层以为只有一笔。
        // 只有**金额相同且商户也相同**（同一笔被多字段重复书写）才算一笔。
        val found = hits(
            notification(
                text = "你在湖南云数信息科技有限公司有一笔3.50元的免密/自动扣款支付",
                bigText = "你在广州某某科技有限公司有一笔3.50元的免密/自动扣款支付",
            ),
        )

        assertEquals("同额不同商户必须保留两条，交给上层保留歧义", 2, found.size)
        assertEquals(
            setOf("湖南云数信息科技有限公司", "广州某某科技有限公司"),
            found.mapNotNull { it.merchant }.toSet(),
        )
    }

    @Test
    fun theSameSentenceInSeveralFieldsIsStillOneHit() {
        val found = hits(
            notification(
                text = "你在湖南云数信息科技有限公司有一笔3.50元的免密/自动扣款支付",
                bigText = "你在湖南云数信息科技有限公司有一笔3.50元的免密/自动扣款支付",
            ),
        )

        assertEquals(1, found.size)
    }

    @Test
    fun aLabelledMerchantInAnotherFieldIsUsedWhenItIsTheOnlyOne() {
        // 句式里没有商户位，但同一条通知的另一个字段带明确标签 → 有证据就用，
        // 丢掉它等于白白少一个分类依据。
        val n = notification(
            text = "你有一笔43.00元的支出，点此查看详情。",
            bigText = "商户：中国铁路网络有限公司",
        )

        assertEquals("中国铁路网络有限公司", AlipayRules.merchantFor(hits(n).single(), AlipayRules.fieldsOf(n)))
    }

    @Test
    fun twoLabelledMerchantsAcrossFieldsAreNeverGuessedBetween() {
        // 两个标签 → 无法证明哪一个属于这一笔（摘要可能把另一笔的商户也带进来了）。
        val n = notification(
            text = "你有一笔43.00元的支出",
            bigText = "商户：中国铁路网络有限公司",
            textLines = listOf("收款方：某某科技有限公司"),
        )

        assertEquals(null, AlipayRules.merchantFor(hits(n).single(), AlipayRules.fieldsOf(n)))
    }

    @Test
    fun thePaymentChannelIsNeverTakenAsTheMerchant() {
        // 渠道名、系统服务名、包名出现在标签位也不是收款对象。
        listOf("支付宝", "微信支付", "服务通知", "com.eg.android.AlipayGphone").forEach { fake ->
            val n = notification(text = "你有一笔43.00元的支出", bigText = "商户：$fake")
            assertEquals("「$fake」不是商户", null, AlipayRules.merchantFor(hits(n).single(), AlipayRules.fieldsOf(n)))
        }
    }
}
