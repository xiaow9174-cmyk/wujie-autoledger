package com.autoledger.diagnostics

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 诊断写入的有界出口。
 *
 * 要防的是一条**递归**：诊断写在数据库里，而「写诊断失败」最常见的原因恰恰是数据库不可用。
 * 不做处理就会变成「写诊断失败 → 记一条失败诊断 → 又失败 → …」。
 */
class DiagnosticSinkTest {

    private class Clock(var now: Long = 1_000L) {
        fun advance(ms: Long) {
            now += ms
        }
    }

    private class Fake(val clock: Clock = Clock()) {
        var fail: Boolean = false
        val written = mutableListOf<String>()
        val suspended = mutableListOf<String>()
        val sink = DiagnosticSink(
            write = { title, _, _ ->
                if (fail) throw IllegalStateException("数据库不可用")
                written += title
            },
            onSuspended = { suspended += it },
            failureLimit = 3,
            cooldownMs = 60_000L,
            now = { clock.now },
        )
    }

    @Test
    fun aSuccessfulWriteResetsTheFailureCounter() = runBlocking {
        val fake = Fake()
        fake.fail = true
        assertFalse(fake.sink.record("一次失败", "x"))
        fake.fail = false
        assertTrue(fake.sink.record("恢复了", "x"))
        fake.fail = true
        assertFalse(fake.sink.record("又失败", "x"))
        assertFalse(fake.sink.record("再失败", "x"))
        assertFalse("两次失败不该触发冷却（计数已在上一次成功时清零）", fake.sink.suspended())
        assertEquals(emptyList<String>(), fake.suspended)
    }

    @Test
    fun consecutiveFailuresSuspendFurtherAttemptsInsteadOfRetryingForever() = runBlocking {
        val fake = Fake()
        fake.fail = true

        repeat(3) { assertFalse(fake.sink.record("失败 $it", "x")) }

        assertTrue("连续 3 次失败后进入冷却", fake.sink.suspended())
        assertEquals(1, fake.suspended.size)
        assertTrue("通告必须说清是有界暂停", fake.suspended.single().contains("已暂停"))

        // 冷却期内**不再尝试**写库：这才是「不递归、不无限重试」的关键。
        fake.fail = false
        assertFalse("冷却期内不该写", fake.sink.record("冷却期内", "x"))
        assertTrue(fake.written.isEmpty())

        fake.clock.advance(60_001)
        assertTrue("冷却结束后允许一次探针写入", fake.sink.record("探针", "x"))
        assertEquals(listOf("探针"), fake.written)
    }

    @Test
    fun theSuspensionIsAnnouncedOnlyOnce() = runBlocking {
        val fake = Fake()
        fake.fail = true

        repeat(3) { fake.sink.record("失败", "x") }
        fake.clock.advance(60_001)
        repeat(3) { fake.sink.record("又失败", "x") }

        assertEquals("重复进入冷却不该反复刷同一条通告", 1, fake.suspended.size)
    }

    @Test
    fun aSuccessfulProbeReArmsTheCounter() = runBlocking {
        val fake = Fake()
        fake.fail = true
        repeat(3) { fake.sink.record("失败", "x") }

        fake.clock.advance(60_001)
        fake.fail = false
        assertTrue(fake.sink.record("探针成功", "x"))
        assertFalse(fake.sink.suspended())
    }

    @Test
    fun aSuccessfulWriteIsReportedSoCallersDoNotNeedTheirOwnTryCatch() = runBlocking {
        val fake = Fake()
        assertTrue(fake.sink.record("记账成功", "x"))
        assertEquals(listOf("记账成功"), fake.written)
    }
}
