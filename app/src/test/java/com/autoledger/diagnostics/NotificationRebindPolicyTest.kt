package com.autoledger.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 通知监听重新绑定的**有界**策略。
 *
 * 要防的是**循环重绑**：用户已经撤销权限、或系统明确拒绝时，一个没有上限的重试会一直试下去，
 * 白耗电还刷日志。进程重启也不能把计数清零——那正是「每次被系统拉起都重来一轮」的成因
 * （计数持久化在 [ServiceStatus.rebindAttemptsInWindow] 里）。
 */
class NotificationRebindPolicyTest {

    private val start = 1_700_000_000_000L

    @Test
    fun theFirstAttemptsBackOffInsteadOfHammeringTheSystem() {
        val first = NotificationRebindPolicy.decide(ServiceStatus(), start)
        assertTrue(first.allowed)
        assertTrue("第一次要等一小会儿再请求", first.delayMs > 0)

        val second = NotificationRebindPolicy.decide(
            ServiceStatus(rebindAttemptsInWindow = 1, rebindWindowStartedAt = start),
            start + 1,
        )
        val third = NotificationRebindPolicy.decide(
            ServiceStatus(rebindAttemptsInWindow = 2, rebindWindowStartedAt = start),
            start + 2,
        )
        assertTrue("退避必须递增", second.delayMs < third.delayMs)
    }

    @Test
    fun attemptsAreCappedWithinTheWindow() {
        val exhausted = ServiceStatus(
            rebindAttemptsInWindow = NotificationRebindPolicy.MAX_ATTEMPTS_PER_WINDOW,
            rebindWindowStartedAt = start,
        )

        val decision = NotificationRebindPolicy.decide(exhausted, start + 1_000)

        assertFalse("本轮不再重试", decision.allowed)
        assertTrue("必须说明为什么停，以及该去检查什么", decision.reason.contains("通知使用权"))
    }

    @Test
    fun aLaterWindowAllowsTryingAgain() {
        val exhausted = ServiceStatus(
            rebindAttemptsInWindow = NotificationRebindPolicy.MAX_ATTEMPTS_PER_WINDOW,
            rebindWindowStartedAt = start,
        )

        val later = NotificationRebindPolicy.decide(
            exhausted,
            start + NotificationRebindPolicy.WINDOW_MS,
        )

        assertTrue("窗口过去之后重新计数——不是永久封顶", later.allowed)
    }

    @Test
    fun everyDecisionExplainsItselfInChinese() {
        val allowed = NotificationRebindPolicy.decide(ServiceStatus(), start)
        val denied = NotificationRebindPolicy.decide(
            ServiceStatus(
                rebindAttemptsInWindow = NotificationRebindPolicy.MAX_ATTEMPTS_PER_WINDOW,
                rebindWindowStartedAt = start,
            ),
            start + 1,
        )

        assertEquals("第 1/3 次重新绑定", allowed.reason)
        assertTrue(denied.reason.isNotBlank())
    }
}
