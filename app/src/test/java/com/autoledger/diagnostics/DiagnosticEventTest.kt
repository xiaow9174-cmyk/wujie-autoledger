package com.autoledger.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 诊断事件的标题会被写进数据库并显示给用户，改了文案就会让历史日志与新日志对不上。
 * 所以这里把它们固定住——不是测实现，是测「这些文案是契约」。
 */
class DiagnosticEventTest {

    @Test
    fun titlesAreUniqueSoCountsPerTypeStayMeaningful() {
        val titles = DiagnosticEvent.entries.map { it.title }
        assertEquals(titles.size, titles.toSet().size)
    }

    @Test
    fun everyTitleIsNonBlankAndInChinese() {
        DiagnosticEvent.entries.forEach { event ->
            assertTrue("${event.name} 的标题不能为空", event.title.isNotBlank())
            assertTrue(
                "${event.name} 的标题应当有中文，便于用户理解",
                event.title.any { it.code in 0x4E00..0x9FFF },
            )
        }
    }

    @Test
    fun theTitlesThePipelineEmitsArePinned() {
        // 这些字符串会出现在真机导出的日志里，测试与验证记录都按它们核对。
        assertEquals("记账成功", DiagnosticEvent.TRANSACTION_SAVED.title)
        assertEquals("未新增账单：重复通知", DiagnosticEvent.TRANSACTION_DUPLICATE.title)
        assertEquals("记账失败", DiagnosticEvent.TRANSACTION_SAVE_FAILED.title)
        assertEquals("未记账：解析器无法判断", DiagnosticEvent.PARSE_UNKNOWN.title)
        assertEquals("通知监听服务已连接", DiagnosticEvent.LISTENER_CONNECTED.title)
        assertEquals("通知监听服务已断开", DiagnosticEvent.LISTENER_DISCONNECTED.title)
    }

    @Test
    fun thePageDumpTitleIsNeutralAboutTheSource() {
        // 2026-10-09 的真机导出里，支付宝页面的转储被写成了「已转储微信页面节点」，
        // 排查时被这条标题带偏。标题必须来源中立；来源由每行的 `来源:` 与详情里的
        // `sourcePackage` 说明。
        assertEquals("增强识别未命中：已转储支付页面节点", DiagnosticEvent.ACCESSIBILITY_DUMP.title)
        assertTrue(
            "页面转储的标题不能写死某一个来源",
            !DiagnosticEvent.ACCESSIBILITY_DUMP.title.contains("微信"),
        )
    }

    @Test
    fun theLiveFlowTitlesSpellOutWhetherMoneyWasBooked() {
        // 这五条是「下一份日志能不能直接回答『为什么用了观察时间』」的关键，
        // 所以它们既要说清楚阶段，也不能让人误以为已经记账。
        assertEquals("增强识别：已记录支付宝付款前页面，未记账", DiagnosticEvent.ALIPAY_PRE_PAYMENT_OBSERVED.title)
        assertEquals(
            "增强识别：实时完成页已生成待确认补记",
            DiagnosticEvent.ALIPAY_LIVE_COMPLETION_PENDING_SAVED.title,
        )
        assertEquals(
            "增强识别：支付宝完成页没有可对应的近期付款流程",
            DiagnosticEvent.ALIPAY_LIVE_FLOW_EXPIRED.title,
        )
        assertEquals(
            "增强识别：支付宝完成页对应到多条付款流程，未记账",
            DiagnosticEvent.ALIPAY_LIVE_FLOW_AMBIGUOUS.title,
        )
        assertEquals(
            "增强识别：历史页面缺交易时间，未使用当前时间补记",
            DiagnosticEvent.ALIPAY_HISTORICAL_PAGE_TIME_MISSING.title,
        )
    }

    @Test
    fun noTitleLeaksAContentFieldName() {
        // 标题是「发生了什么」，不是「内容是什么」。出现这些词说明有人开始往标题里塞正文。
        val forbidden = listOf("金额", "商户", "原文", "extras", "正文")
        DiagnosticEvent.entries.forEach { event ->
            forbidden.forEach { word ->
                assertTrue(
                    "${event.name} 的标题里不该出现「$word」——标题只描述事件类型",
                    !event.title.contains(word),
                )
            }
        }
    }
}
