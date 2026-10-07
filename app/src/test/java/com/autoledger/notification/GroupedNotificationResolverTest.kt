package com.autoledger.notification

import com.autoledger.data.model.NotificationData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 聚合摘要的子通知枚举。
 *
 * 这里锁住两条**从参考项目缺陷里来的**约束：
 * 1. 只认 `groupKey`，**不做同包时间回退**（否则会把别的交易的金额安到这笔上）；
 * 2. **遍历全部**符合条件的子通知，不是取第一条（否则 `[N条]` 真聚合时只记 1 笔）。
 */
class GroupedNotificationResolverTest {

    private fun notification(
        key: String,
        text: String?,
        groupKey: String? = "grp-1",
        flags: Int = 0,
        postTime: Long = 1_000L,
        packageName: String = "com.tencent.mm",
        title: String? = "微信支付",
    ) = NotificationData(
        packageName = packageName,
        notificationKey = key,
        notificationId = 1,
        postTime = postTime,
        flags = flags,
        group = null,
        groupKey = groupKey,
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

    private fun summary(text: String?, groupKey: String? = "grp-1", flags: Int = 0) =
        notification("summary", text, groupKey, flags)

    @Test
    fun needsChildrenOnlyWhenGroupedAndWithoutAmount() {
        // 有金额的摘要不需要展开——那正是现有解析器已经处理正确的情形。
        assertFalse("正文自带金额就不用展开", GroupedNotificationResolver.needsChildren(summary("微信支付: 已支付¥9.00")))
        assertFalse("不是聚合通知就不用展开", GroupedNotificationResolver.needsChildren(summary("你好")))
        assertTrue(
            "系统摘要位 + 读不出金额 → 需要展开",
            GroupedNotificationResolver.needsChildren(summary("[11条] 微信支付", flags = NotificationData.FLAG_GROUP_SUMMARY)),
        )
        assertTrue(
            "文案像聚合 + 读不出金额 → 需要展开",
            GroupedNotificationResolver.needsChildren(summary("[3条] 微信支付")),
        )
    }

    @Test
    fun onlySameGroupKeyChildrenAreUsed() {
        val parent = summary("[3条] 微信支付", groupKey = "grp-1")
        val active = listOf(
            notification("child-a", "微信支付: 已支付¥27.50", groupKey = "grp-1", postTime = 2_000),
            notification("child-b", "微信支付: 已支付¥14.80", groupKey = "grp-OTHER", postTime = 2_100),
        )

        val children = GroupedNotificationResolver.paymentChildren(parent, active)

        // 「同包近 5 分钟」回退会把 child-b 也算进来，而它属于另一组——
        // 那等于把别的交易的金额安到这笔上。这里必须只认 grp-1。
        assertEquals(listOf("child-a"), children.map { it.notificationKey })
    }

    @Test
    fun allQualifyingChildrenAreReturnedNotJustTheFirst() {
        val parent = summary("[3条] 微信支付")
        val active = listOf(
            notification("child-1", "微信支付: 已支付¥10.00", postTime = 1_100),
            notification("child-2", "微信支付: 已支付¥20.00", postTime = 1_200),
            notification("child-3", "微信支付: 已支付¥30.00", postTime = 1_300),
        )

        val children = GroupedNotificationResolver.paymentChildren(parent, active)

        // SmartLedger 的 pickFrom() 第一个命中就 return，真聚合时最多记 1 笔。
        assertEquals(3, children.size)
        assertEquals(listOf("child-1", "child-2", "child-3"), children.map { it.notificationKey })
    }

    @Test
    fun childrenWithoutPaymentSignalOrAmountAreSkipped() {
        val parent = summary("[4条] 微信支付")
        val active = listOf(
            notification("promo", "点击领取优惠券", postTime = 1_100),
            notification("chat", "晚上一起吃饭", postTime = 1_200),
            notification("no-amount", "微信支付: 已支付", postTime = 1_300),
            notification("ok", "微信支付: 已支付¥27.50", postTime = 1_400),
        )

        assertEquals(listOf("ok"), GroupedNotificationResolver.paymentChildren(parent, active).map { it.notificationKey })
    }

    @Test
    fun summaryItselfAndNestedSummariesAreExcluded() {
        val parent = summary("[3条] 微信支付")
        val active = listOf(
            // 自己：key 相同
            notification("summary", "微信支付: 已支付¥1.00", postTime = 1_000),
            // 另一条摘要位通知：不该被当成子通知
            notification("nested", "微信支付: 已支付¥2.00", flags = NotificationData.FLAG_GROUP_SUMMARY, postTime = 1_100),
            notification("real", "微信支付: 已支付¥3.00", postTime = 1_200),
        )

        assertEquals(listOf("real"), GroupedNotificationResolver.paymentChildren(parent, active).map { it.notificationKey })
    }

    @Test
    fun otherPackagesAreIgnored() {
        val parent = summary("[3条] 微信支付")
        val active = listOf(
            notification("bank", "您尾号1234账户消费人民币35.60元", packageName = "com.icbc", postTime = 1_100),
            notification("alipay", "支付宝 付款成功 ¥5.00", packageName = "com.eg.android.AlipayGphone", postTime = 1_200),
        )

        assertTrue(GroupedNotificationResolver.paymentChildren(parent, active).isEmpty())
    }

    @Test
    fun missingGroupKeyMeansNoChildren() {
        // 拿不到分组键就没有同组证据。此时**什么都不做**，而不是退回时间窗。
        val parent = summary("[3条] 微信支付", groupKey = null)
        val active = listOf(notification("child", "微信支付: 已支付¥27.50", groupKey = null, postTime = 1_100))

        assertTrue(GroupedNotificationResolver.paymentChildren(parent, active).isEmpty())
    }

    @Test
    fun childrenAreCappedDefensively() {
        val parent = summary("[99条] 微信支付")
        val active = (1..40).map {
            notification("child-$it", "微信支付: 已支付¥$it.00", postTime = 1_000L + it)
        }

        // 触到上限说明同组判据选错了（比如把整个会话都算成一组），继续处理只会产生一堆错账。
        assertEquals(
            GroupedNotificationResolver.MAX_CHILDREN,
            GroupedNotificationResolver.paymentChildren(parent, active).size,
        )
    }

    @Test fun childrenWithAmountButWithoutCompletionPhraseStillReachTheParser() {
        // 旧的强信号预筛会把「有金额但完成词不在前文」的子通知整条滤掉——
        // 走到这里的前提是摘要自身没有金额可解析，于是这条真账无痕消失
        //（支付宝的「消费 ¥16」类子通知正是这种形态）。现在只拦营销噪声，判断交给解析器。
        val parent = notification(
            "summary", "[2条] 支付宝",
            packageName = "com.eg.android.AlipayGphone", title = "支付宝",
        )
        val active = listOf(
            notification(
                "store", "支付宝 消费 ¥16.00",
                packageName = "com.eg.android.AlipayGphone", title = "支付宝", postTime = 1_100,
            ),
            notification(
                "auto-pay", "你在湖南云数信息科技有限公司有一笔3.50元的免密/自动扣款支付",
                packageName = "com.eg.android.AlipayGphone", title = "支付宝", postTime = 1_200,
            ),
        )

        assertEquals(
            listOf("store", "auto-pay"),
            GroupedNotificationResolver.paymentChildren(parent, active).map { it.notificationKey },
        )
    }

    @Test fun noisyChildrenWithAmountAreStillSkipped() {
        // 「不是所有含金额的子通知都交给解析器」：营销噪声照旧拦下。
        val parent = notification(
            "summary", "[2条] 支付宝",
            packageName = "com.eg.android.AlipayGphone", title = "支付宝",
        )
        val active = listOf(
            notification(
                "coupon", "领取优惠券立减5元",
                packageName = "com.eg.android.AlipayGphone", title = "支付宝", postTime = 1_100,
            ),
        )

        assertTrue(GroupedNotificationResolver.paymentChildren(parent, active).isEmpty())
    }

    @Test fun weChatChildWithoutCompletionPhraseAlsoReachesTheParserNow() {
        // 微信回归（放宽后行为对照）：有金额无完成态的微信子通知同样交给解析器，
        // 由它决定 Unknown / NeedsReview，不再在聚合这一层无痕消失。
        val parent = summary("[2条] 微信支付")
        val active = listOf(notification("odd", "微信支付 交易金额 ¥7.77", postTime = 1_100))

        assertEquals(listOf("odd"), GroupedNotificationResolver.paymentChildren(parent, active).map { it.notificationKey })
    }

    // ── v4：与解析器共用同一份交易证据 ──

    @Test fun aChildWithAVerifiedSentenceAndPromotionAmountsIsNotFilteredEarly() {
        // 这是需求四.2：「真实付款 + 多个推广金额」的子通知，旧筛选按「整条文本必须有唯一金额」
        // 直接丢掉，而解析器明明认得那句——一笔真账在到达解析器之前就消失了。
        val parent = notification(
            "summary", "[2条] 支付宝",
            packageName = "com.eg.android.AlipayGphone", title = "支付宝",
        )
        val active = listOf(
            notification(
                "expense-claim", "支付宝 你有一笔12.70元的支出，领最高2.7元满5元提现",
                packageName = "com.eg.android.AlipayGphone", title = "支付宝", postTime = 1_100,
            ),
            notification(
                "quote", "59元/年起，保意外、医疗、重疾，全方位守护",
                packageName = "com.eg.android.AlipayGphone", title = "支付宝", postTime = 1_200,
            ),
            // 完全没有金额 → 聚合层就能判掉
            notification(
                "reminder", "支付宝服务提醒",
                packageName = "com.eg.android.AlipayGphone", title = "支付宝", postTime = 1_300,
            ),
        )

        val scan = GroupedNotificationResolver.scan(parent, active)

        // 带推广金额的真实付款必须活着到解析器：旧筛选的「整条文本唯一金额」会在这里丢掉它。
        assertTrue(
            "带句式的子通知不能被提前滤掉",
            scan.children.any { it.notificationKey == "expense-claim" },
        )
        assertEquals(3, scan.siblings)
        assertEquals(1, scan.rejected[GroupedNotificationResolver.REJECT_NO_EVIDENCE])
        assertFalse(
            "没有任何子通知被当成噪声",
            scan.rejected.containsKey(GroupedNotificationResolver.REJECT_NOISE),
        )
    }

    @Test fun needsChildrenIsFalseWhenTheSummaryItselfIsExactlyOneVerifiedTransaction() {
        // 摘要自身可独立识别为一笔 → 按它自己的证据处理，不展开（需求四.7）。
        val one = notification(
            "summary", "你有一笔12.70元的支出，领最高2.7元满5元提现",
            packageName = "com.eg.android.AlipayGphone", title = "支付宝",
            flags = NotificationData.FLAG_GROUP_SUMMARY,
        )
        assertFalse("单笔句式不需要展开", GroupedNotificationResolver.needsChildren(one))
    }

    @Test fun needsChildrenIsTrueWhenTheSummaryCarriesSeveralTransactions() {
        // 含多笔的摘要不能被强行当成一笔 → 展开（或由子通知/解析器分别处理）。
        val many = notification(
            "summary", "你有一笔12.70元的支出；你有一笔8.00元的支出",
            packageName = "com.eg.android.AlipayGphone", title = "支付宝",
            flags = NotificationData.FLAG_GROUP_SUMMARY,
        )
        assertTrue("多笔必须展开", GroupedNotificationResolver.needsChildren(many))
    }

    @Test fun scanCountsSiblingsAndRejectionReasonsForDiagnostics() {
        val parent = summary("[4条] 微信支付")
        val active = listOf(
            notification("ok", "微信支付: 已支付¥27.50", postTime = 1_400),
            notification("no-amount", "微信支付: 已支付", postTime = 1_300),
            notification("noisy", "领取优惠券立减5元", postTime = 1_200),
            // 别组的不算同组兄弟
            notification("other-group", "微信支付: 已支付¥99.00", groupKey = "grp-OTHER", postTime = 1_500),
        )

        val scan = GroupedNotificationResolver.scan(parent, active)

        assertEquals(1, scan.children.size)
        assertEquals("同组兄弟只数同组的", 3, scan.siblings)
        assertEquals(1, scan.rejected[GroupedNotificationResolver.REJECT_NO_EVIDENCE])
        assertEquals(1, scan.rejected[GroupedNotificationResolver.REJECT_NOISE])
        assertEquals(2, scan.rejectedCount)
    }

    @Test fun missingGroupKeyReportsNoSiblingsInsteadOfInventingThem() {
        val parent = summary("[3条] 微信支付", groupKey = null)
        val scan = GroupedNotificationResolver.scan(parent, listOf(notification("child", "微信支付: 已支付¥9.00", groupKey = null)))

        assertTrue(scan.children.isEmpty())
        assertEquals(0, scan.siblings)
        assertEquals(0, scan.rejectedCount)
    }


}
