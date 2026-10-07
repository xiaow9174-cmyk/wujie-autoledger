package com.autoledger.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 页面读取的调度策略。
 *
 * 全部用**可控时钟**：整套时序在 JVM 上确定性地复现，不靠真实睡眠碰运气。
 *
 * 这一组用例对应真机日志里的现象——那一页先读到的是「微信支付 + 进度条」，
 * 正文是后来的，而旧实现在读取期间把事件**直接丢掉**，于是永远读不到正文。
 */
class PageReadGateTest {

    private class Clock(var now: Long = 1_000_000L) {
        fun advance(ms: Long) {
            now += ms
        }
    }

    private fun gate(clock: Clock) = PageReadGate(
        minIntervalMs = 300L,
        maxReadsPerBurst = 6,
        burstWindowMs = 15_000L,
        now = { clock.now },
    )

    @Test
    fun aReadStartsImmediatelyAndTheNextOneHasToWaitForTheThrottleWindow() {
        val clock = Clock()
        val gate = gate(clock)

        assertEquals(PageReadGate.Decision.Start, gate.request())
        gate.finish()

        clock.advance(100)
        assertEquals(
            "限流窗口内不是「丢掉」，而是明确说出还要等多久",
            PageReadGate.Decision.Wait(200),
            gate.request(),
        )

        clock.advance(200)
        assertEquals(PageReadGate.Decision.Start, gate.request())
    }

    @Test
    fun aSecondReadIsRefusedWhileOneIsStillInFlight() {
        val clock = Clock()
        val gate = gate(clock)

        assertEquals(PageReadGate.Decision.Start, gate.request())
        clock.advance(1_000)
        assertEquals(
            "同一时刻只允许一个读取任务；调用方据此把「又变了」记成待处理状态",
            PageReadGate.Decision.Stop,
            gate.request(),
        )
        assertTrue(gate.busy())

        gate.finish()
        clock.advance(300)
        assertEquals(PageReadGate.Decision.Start, gate.request())
    }

    @Test
    fun aBurstHasATotalReadLimit() {
        val clock = Clock()
        val gate = gate(clock)

        repeat(6) {
            assertEquals(PageReadGate.Decision.Start, gate.request())
            gate.finish()
            clock.advance(300)
        }

        assertEquals("一阵最多 6 次", 6, gate.readsInBurst())
        assertEquals(
            "配额用完就必须明确放弃，而不是继续读下去",
            PageReadGate.Decision.Stop,
            gate.request(),
        )
    }

    @Test
    fun aNewBurstStartsAfterTheWindowExpiresSoALaterPageChangeIsStillRead() {
        val clock = Clock()
        val gate = gate(clock)

        repeat(6) {
            gate.request()
            gate.finish()
            clock.advance(300)
        }
        assertEquals(PageReadGate.Decision.Stop, gate.request())

        // 页面在很久之后又变了：上一阵已经过期，允许重新开一阵。
        clock.advance(15_001)
        assertEquals(PageReadGate.Decision.Start, gate.request())
        assertEquals(1, gate.readsInBurst())
    }

    /**
     * 这一条是需求里最关键的那一句：**读取期间到达的更新必须保留到最后仍被处理**。
     *
     * 用「合并通道 + 单工作者」的同一套时序在测试里重放：事件在读取进行中连续到达，
     * 只保留最后一条；读取结束后在限流窗口过去时把它读掉。
     */
    @Test
    fun anUpdateArrivingDuringTheReadIsStillProcessedAfterTheThrottleWindow() {
        val clock = Clock()
        val gate = gate(clock)
        val base = clock.now
        val events = listOf(0L, 10L, 20L, 30L).map { base + it } // 一次渲染里连发的多个事件
        val readDurationMs = 50L

        var nextEvent = 0
        var pending: Long? = null
        val startedAt = mutableListOf<Long>()

        fun deliverUpTo(t: Long) {
            while (nextEvent < events.size && events[nextEvent] <= t) {
                pending = events[nextEvent] // 合并：只保留最新
                nextEvent++
            }
        }

        deliverUpTo(clock.now)
        while (pending != null) {
            when (val decision = gate.request()) {
                PageReadGate.Decision.Stop -> break
                is PageReadGate.Decision.Wait -> {
                    clock.advance(decision.ms)
                    deliverUpTo(clock.now)
                }
                PageReadGate.Decision.Start -> {
                    pending = null
                    startedAt += clock.now
                    clock.advance(readDurationMs)
                    deliverUpTo(clock.now)
                    gate.finish()
                }
            }
        }

        assertEquals(
            "第一次读取立刻发生，最后一次更新在限流窗口过去后被读掉——不是被丢弃",
            listOf(base, base + 300L),
            startedAt,
        )
    }

    @Test
    fun continuousPageChurnCannotBecomeEndlessReading() {
        val clock = Clock()
        val gate = gate(clock)
        var reads = 0

        // 页面一直在变：每 10ms 一个事件，持续 10 秒。
        repeat(1_000) {
            clock.advance(10)
            when (gate.request()) {
                PageReadGate.Decision.Start -> {
                    reads++
                    gate.finish()
                }
                else -> Unit
            }
        }

        assertTrue("持续变化也必须停在总次数上限内，实际读了 $reads 次", reads <= 6)
    }
}
