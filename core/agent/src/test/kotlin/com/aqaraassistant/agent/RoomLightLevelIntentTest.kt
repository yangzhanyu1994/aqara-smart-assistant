package com.aqaraassistant.agent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RoomLightLevelIntentTest {
    @Test fun aSingleRoomExplicitOnAndLevelAreAllRequired() {
        listOf(
            "把客厅所有灯亮度都调到100%，打开。",
            "打开客厅所有的灯，把亮度调到100%",
            "请将客厅的全部灯都打开并调到１００％！",
            "帮我打开客厅所有灯具，亮度设为 100 %。",
        ).forEach { text ->
            assertEquals(RoomLightLevelCommand("客厅", 100), RoomLightLevelIntent.parse(text), text)
            assertNull(BulkLightIntent.parse(text), text)
        }
        assertEquals(RoomLightLevelCommand("主卧", 1), RoomLightLevelIntent.parse("把主卧所有灯打开并调到1%"))
    }

    @Test fun neverInferPowerAllLightsOrAnotherRoom() {
        listOf(
            "打开客厅所有灯", "客厅所有灯调到100%", "关闭客厅所有灯，亮度设为100%",
            "打开客厅灯，亮度设为100%", "打开客厅所有灯带，亮度设为100%",
            "打开全屋所有灯，亮度设为100%", "打开所有灯，亮度设为100%",
            "打开客厅和主卧所有灯，亮度设为100%", "不要打开客厅所有灯，亮度设为100%",
            "不要把客厅所有灯调到100%并打开", "打开客厅所有灯，亮度设为100%？",
            "客厅所有灯打开并调到0%", "客厅所有灯打开并调到101%", "客厅所有灯打开并调到10.5%",
            "客厅所有灯打开并调到80%再调到100%", "客厅所有灯打开并调到80%再关闭",
            "打开客厅所有灯，调到100%并设置色温", "明天把客厅所有灯调到100%并打开",
            "如果客厅所有灯亮度都调到100%，打开。", "把客厅所有灯调到100%，别打开。",
        ).forEach { assertNull(RoomLightLevelIntent.parse(it), it) }
    }

    @Test fun proposalsRequireExactTypedFieldsNoCoercionOrExtraWrites() {
        fun parse(s: String) = RoomLightLevelIntent.commandFromArguments(Json.parseToJsonElement(s).jsonObject)
        assertEquals(RoomLightLevelCommand("客厅", 100), parse("""{"room":"客厅","brightness":100}"""))
        listOf(
            """{"brightness":100}""", """{"room":"客厅"}""", """{"room":null,"brightness":100}""",
            """{"room":"","brightness":100}""", """{"room":"全屋","brightness":100}""",
            """{"room":"客厅","brightness":"100"}""", """{"room":"客厅","brightness":100.0}""",
            """{"room":"客厅","brightness":101}""", """{"room":"客厅","brightness":0}""",
            """{"room":"客厅","brightness":100,"power":"off"}""",
            """{"room":"客厅","brightness":100,"device_ids":["other"]}""",
        ).forEach { assertNull(parse(it), it) }
    }
}
