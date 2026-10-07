package com.autoledger.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 采集状态的文案。
 *
 * 界面卡片与导出文件头共用这一段，两处各写一份必然漂移，
 * 而漂移的表现是「测试者截图里的状态和导出文件里的状态不一致」。
 *
 * 这一组用例同时钉住两条诚实性要求：
 * 1. 状态必须**带时间**，不能只报一个「已连接」；
 * 2. **没有通知不等于断开**，这句话必须出现在文案里。
 */
class ServiceStatusTextTest {

    private val format: (Long) -> String = { "T$it" }

    private fun lines(status: ServiceStatus, granted: Boolean = true, connected: Boolean = true) =
        ServiceStatusText.lines(status, granted, connected, format)

    @Test
    fun nothingObservedYetIsSaidAsNeverRatherThanInvented() {
        val text = lines(ServiceStatus(), granted = false, connected = false).joinToString("\n")

        assertTrue(text.contains("系统通知使用权：未授予"))
        assertTrue(text.contains("本进程监听连接：尚未观测到连接"))
        assertTrue(text.contains("最近一次连接：从未"))
        assertTrue(text.contains("最近一次来源通知回调：从未"))
        assertTrue(text.contains("最近一次页面读取：从未"))
        assertTrue(text.contains("最近一次识别或失败：从未"))
    }

    @Test
    fun everyObservationCarriesItsTime() {
        val text = lines(
            ServiceStatus(
                listenerConnectedAt = 10L,
                listenerDisconnectedAt = 20L,
                lastNotificationAt = 30L,
                lastNotificationSource = "com.tencent.mm",
                lastPageReadAt = 40L,
                lastPageReadResult = PageReadResult.LOADING.text,
                lastOutcomeAt = 50L,
                lastOutcome = "记账成功",
            ),
        ).joinToString("\n")

        assertTrue(text.contains("最近一次连接：T10"))
        assertTrue(text.contains("最近一次断开：T20"))
        assertTrue(text.contains("最近一次来源通知回调：T30（微信）"))
        assertTrue(text.contains("最近一次页面读取：T40（页面仍在加载）"))
        assertTrue(text.contains("最近一次识别或失败：T50（记账成功）"))
    }

    @Test
    fun connectionIsReportedFromThisProcessObservationNotFromAPastRun() {
        val disconnected = lines(
            ServiceStatus(listenerConnectedAt = 10L, listenerDisconnectedAt = 20L),
            connected = false,
        ).joinToString("\n")
        assertTrue(disconnected.contains("本进程监听连接：已断开"))

        // 上个进程连过、这个进程还没连：不许说「已连接」，也不许冒充「已断开」。
        val unknown = lines(ServiceStatus(listenerConnectedAt = 10L), connected = false).joinToString("\n")
        assertTrue(unknown.contains("本进程监听连接：尚未观测到连接"))
    }

    @Test
    fun theTextSaysOutLoudThatSilenceIsNotDisconnection() {
        val text = lines(ServiceStatus()).joinToString("\n")

        assertTrue(
            "没有通知回调不代表服务断开——这句必须留着，否则文案本身就在诱导错误的结论",
            text.contains("不代表") && text.contains("服务已断开"),
        )
    }

    @Test
    fun theRebindLineShowsHowManyAttemptsWereSpent() {
        val text = lines(
            ServiceStatus(lastRebindAt = 99L, rebindAttemptsInWindow = 2, rebindWindowStartedAt = 50L),
        ).joinToString("\n")

        assertTrue(text.contains("最近一次重新绑定：T99（本时段已试 2/3 次）"))
    }

    @Test
    fun anUnknownSourceIsShownAsItsPackageNameRatherThanGuessed() {
        val text = lines(
            ServiceStatus(lastNotificationAt = 1L, lastNotificationSource = "com.example.unknown"),
        ).joinToString("\n")

        assertTrue(text.contains("com.example.unknown"))
        assertTrue("认不出来就如实显示包名，不编一个「其他」", !text.contains("（其他）"))
    }

    @Test
    fun everyPageReadResultHasItsOwnWords() {
        val words = PageReadResult.entries.map { it.text }
        assertEquals("每一种结果都必须有自己的说法", words.size, words.toSet().size)
        assertTrue(words.all { it.isNotBlank() })
    }
}
