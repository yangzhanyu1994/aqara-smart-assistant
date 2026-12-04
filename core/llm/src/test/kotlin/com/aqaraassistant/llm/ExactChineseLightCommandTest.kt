package com.aqaraassistant.llm

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ExactChineseLightCommandTest {
    private val strip = LocalDeviceTarget("synthetic-1", "床边灯带", LocalDeviceKind.LIGHT)

    @Test fun explicitSpeechCanOnlyProposeTheExactLamp() {
        val on = assertNotNull(ExactChineseLightCommand.match("请打开床边灯带。", listOf(strip)))
        val off = assertNotNull(ExactChineseLightCommand.match("关闭床边灯带", listOf(strip)))
        assertSame(strip, on.target)
        assertEquals(LocalLightPower.ON, on.desired)
        assertEquals(LocalLightPower.OFF, off.desired)
        assertTrue(strip.alias !in on.toString() && strip.localId !in on.toString())
    }

    @Test fun rejectsAmbiguityPartialQueriesAndCompoundCommands() {
        val sameAlias = LocalDeviceTarget("synthetic-2", strip.alias, LocalDeviceKind.OTHER)
        assertNull(ExactChineseLightCommand.match("打开床边灯带", listOf(strip, sameAlias)))
        assertNull(ExactChineseLightCommand.match("打开床边灯带", listOf(sameAlias)))
        for (text in listOf("打开床边", "别打开床边灯带", "打开床边灯带？", "打开床边灯带，再关客厅灯",
            "打开所有灯", "请 打开床边灯带", "打开床边灯带\n", "请关闭床边灯带。。")) {
            assertNull(ExactChineseLightCommand.match(text, listOf(strip)))
        }
    }
}
