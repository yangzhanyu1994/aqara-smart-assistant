package com.aqaraassistant.agent

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeStatusIntentTest {
    @Test fun exactReadOnlyCommands() {
        assertTrue(HomeStatusIntent.matches("查看全屋设备状态"))
        assertTrue(HomeStatusIntent.matches("请帮我 查询所有设备状态？"))
        assertFalse(HomeStatusIntent.matches("查看全屋设备状态然后关闭所有灯"))
        assertFalse(HomeStatusIntent.matches("不要查看全屋设备状态"))
        assertFalse(HomeStatusIntent.matches("如果查看全屋设备状态"))
        assertFalse(HomeStatusIntent.matches("查看客厅设备状态"))
    }

    @Test fun partialAndTimedOutQueriesNeverClaimAllDevicesVerified() {
        val report = HomeStatusIntent.summarize(listOf(
            HomeStatusIntent.Reading("客厅", "灯", "已开启"),
            HomeStatusIntent.Reading("卧室", "灯", null),
        ), timedOut = true)
        assertTrue(report.contains("已读取 1/2 台"))
        assertTrue(report.contains("1 台状态未知"))
        assertTrue(report.contains("时间上限"))
        assertTrue(report.contains("卧室：灯：状态未知"))
    }

    @Test fun noFreshResultsAreUnknown() {
        assertTrue(HomeStatusIntent.summarize(
            listOf(HomeStatusIntent.Reading("", "灯", null)), false
        ).startsWith("【结果未知】"))
    }
}
