package com.aqaraassistant.agent

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeStatusIntentTest {
    @Test fun onlyReadCurrentLights() {
        assertTrue(HomeStatusIntent.asksLightsOn("家里哪些灯还开着"))
        assertTrue(HomeStatusIntent.asksLightsOn("请问哪些灯还亮着？"))
        for (s in listOf("哪些灯还开着就关掉", "卧室哪些灯还开着", "哪些灯还开着，打开客厅灯")) {
            assertFalse(HomeStatusIntent.asksLightsOn(s))
        }
        val dark = HomeStatusIntent.Light("卧室灯", false)
        val missing = HomeStatusIntent.Light("门厅灯", null)
        val on = HomeStatusIntent.Light("客厅射灯", true)
        val result = HomeStatusIntent.summarizeLights(listOf(on, dark, missing), true)
        assertTrue("客厅射灯" in result && "卧室灯" !in result && "1 盏灯状态未知" in result && "超时" in result)
        assertFalse("关闭" in HomeStatusIntent.summarizeLights(listOf(missing), false))
    }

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
