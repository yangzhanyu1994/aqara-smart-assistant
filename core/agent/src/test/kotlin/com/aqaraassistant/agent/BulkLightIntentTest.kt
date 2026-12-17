package com.aqaraassistant.agent

import com.aqaraassistant.llm.LlmToolDefinition
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BulkLightIntentTest {
    private fun light(id: String, room: String, name: String) = BulkLightDevice(
        id = id,
        roomName = room,
        names = listOf(name, "$room$name"),
        isLight = true,
        primaryName = name,
    )

    private fun home() = listOf(
        light("main", "客厅", "主灯"),
        light("strip", "客厅", "灯带"),
        light("spot", "客厅", "射灯"),
        light("bed", "主卧", "主卧灯"),
        BulkLightDevice("plug", "客厅", listOf("客厅插座"), isLight = false, primaryName = "客厅插座"),
        BulkLightDevice("switch", "客厅", listOf("墙壁开关"), isLight = false, primaryName = "墙壁开关"),
    )

    @Test
    fun turnOffLivingRoomLightsOnceEach() = runBlocking {
        val command = assertNotNull(BulkLightIntent.parse("关闭客厅所有灯"))
        assertEquals(BulkPower.OFF, command.power)
        assertEquals("客厅", command.room)
        assertNull(command.deviceType)
        val plan = BulkLightIntent.plan(command, home())
        assertEquals(listOf("主灯", "灯带", "射灯"), plan.actions.map { it.name })
        assertEquals(listOf("main", "strip", "spot"), plan.actions.map { it.deviceId })
        assertTrue(plan.actions.all { it.power == BulkPower.OFF })
        assertEquals(3, plan.actions.map { it.deviceId }.distinct().size)

        val calls = mutableListOf<Pair<String, BulkPower>>()
        val report = BulkLightBatch.execute(plan) { action ->
            calls += action.deviceId to action.power
            BulkLightWriteResult(verified = true, failed = false, detail = "已关闭")
        }
        assertEquals(listOf("main" to BulkPower.OFF, "strip" to BulkPower.OFF, "spot" to BulkPower.OFF), calls)
        assertTrue(calls.none { it.second == BulkPower.ON })
        assertTrue(report.summary().contains("已关闭客厅的灯"))
        assertTrue(report.summary().contains("主灯"))
        assertTrue(report.summary().contains("灯带"))
        assertTrue(report.summary().contains("射灯"))
        assertTrue(!report.summary().contains("主卧"))
        assertTrue(!report.summary().contains("插座"))
    }

    @Test
    fun turnOnLivingRoomLights() {
        val command = assertNotNull(BulkLightIntent.parse("打开客厅所有灯"))
        val plan = BulkLightIntent.plan(command, home())
        assertEquals(BulkPower.ON, command.power)
        assertEquals(listOf("主灯", "灯带", "射灯"), plan.actions.map { it.name })
        assertTrue(plan.actions.all { it.power == BulkPower.ON })
    }

    @Test
    fun explicitRoomWithLeadingAdverbAgreesWithModelAndWritesOnlyTheNamedRoom() = runBlocking {
        val modelArgs = buildJsonObject {
            put("room", "客厅")
            put("device_type", "灯")
            put("power", "on")
        }
        val proposed = assertNotNull(BulkLightIntent.commandFromArguments(modelArgs))
        for (phrase in listOf("全部打开客厅所有的灯。", "请全部打开客厅的灯", "全都打开客厅灯", "打开客厅所有的灯。")) {
            val command = assertNotNull(BulkLightIntent.parse(phrase), phrase)
            assertEquals(proposed, command, phrase)
            val calls = mutableListOf<String>()
            val plan = BulkLightIntent.plan(command, home() + listOf(
                light("other", "小客厅", "主灯"),
                light("other2", "客厅阳台", "灯带"),
                light("unassigned", "", "客厅落地灯"),
            ))
            BulkLightBatch.execute(plan) {
                calls += it.deviceId
                BulkLightWriteResult(verified = true, failed = false, detail = "已开启")
            }
            assertEquals(listOf("main", "strip", "spot"), calls, phrase)
        }
        assertEquals(
            BulkLightCommand(BulkPower.OFF, "客厅", "灯带"),
            BulkLightIntent.parse("请全部关掉客厅所有的灯带！"),
        )
        assertTrue(proposed != BulkLightIntent.commandFromArguments(buildJsonObject { put("power", "on") }))
        assertTrue(proposed != BulkLightIntent.commandFromArguments(buildJsonObject {
            put("power", "on")
            put("room", "主卧")
        }))
    }

    @Test
    fun incompleteOrNonAuthorizingRequestsNeverBecomeABatchOnTheirOwn() {
        for (phrase in listOf(
            "全部打开。", "重新打开。", "全部关闭", "再试一下", "全部打开客厅的",
            "不要全部打开客厅所有的灯", "别把客厅所有灯打开", "不打开客厅所有灯",
            "全部打开客厅所有的灯？", "关闭客厅所有灯?", "是否把客厅所有灯打开",
            "除了主卧全部打开客厅所有灯", "客厅和主卧所有灯打开", "全部打开客厅或主卧所有灯",
            "打开客厅所有灯再关闭", "明天把客厅所有灯打开", "把客厅所有灯亮度都调到100%，打开。",
        )) assertNull(BulkLightIntent.parse(phrase), phrase)
    }

    @Test
    fun roomAliasesNeverJoinDistinctRoomsOrGuessAmongMultipleBedrooms() {
        val bedroom = BulkLightCommand(BulkPower.ON, "卧室", null)
        val secondary = light("guest", "次卧", "主灯")
        assertTrue(BulkLightIntent.plan(bedroom, home() + secondary).actions.isEmpty())
        val exact = light("exact", "卧室", "灯带")
        assertEquals(listOf("exact"), BulkLightIntent.plan(bedroom, home() + secondary + exact).actions.map { it.deviceId })
        val room = BulkLightCommand(BulkPower.ON, "客厅", null)
        assertTrue(BulkLightIntent.plan(room, listOf(light("other", "小客厅", "灯带"))).actions.isEmpty())
    }

    @Test
    fun invalidModelScopesCannotSilentlyBecomeWholeHomeWrites() {
        assertNull(BulkLightIntent.commandFromArguments(buildJsonObject {
            put("power", "on")
            put("room", 1)
        }))
        assertNull(BulkLightIntent.commandFromArguments(buildJsonObject {
            put("power", "on")
            put("room_name", "客厅")
        }))
        assertNull(BulkLightIntent.commandFromArguments(buildJsonObject {
            put("power", "on")
            put("room", "客厅")
            put("device_type", "插座")
        }))
    }

    @Test
    fun wholeHomeOffCoversEveryLightAndSkipsNonLights() {
        val phrases = listOf("关闭所有灯", "关掉家里所有的灯", "关闭家中全部灯", "全屋关灯")
        for (phrase in phrases) {
            val command = assertNotNull(BulkLightIntent.parse(phrase), phrase)
            assertEquals(BulkPower.OFF, command.power, phrase)
            assertNull(command.room, phrase)
            val names = BulkLightIntent.plan(command, home()).actions.map { it.name }
            assertEquals(listOf("主灯", "灯带", "射灯", "主卧灯"), names, phrase)
            assertTrue(BulkLightIntent.plan(command, home()).actions.all { it.power == BulkPower.OFF }, phrase)
        }
        val on = assertNotNull(BulkLightIntent.parse("打开全屋的灯"))
        assertEquals(BulkPower.ON, on.power)
        assertNull(on.room)
        assertEquals(4, BulkLightIntent.plan(on, home()).actions.size)
    }

    @Test
    fun roomWithNoLightsDoesNotTouchOtherRooms() = runBlocking {
        val command = assertNotNull(BulkLightIntent.parse("关闭书房所有灯"))
        val plan = BulkLightIntent.plan(command, home())
        assertTrue(plan.actions.isEmpty())
        var called = false
        val report = BulkLightBatch.execute(plan) {
            called = true
            error("must not set power")
        }
        assertTrue(!called)
        assertEquals("书房没有可控制的灯。", report.summary())
    }

    @Test
    fun subtypeAndParaphrasesStayOnPowerOnly() {
        val strips = BulkLightIntent.plan(assertNotNull(BulkLightIntent.parse("关闭客厅所有灯带")), home())
        assertEquals(listOf("灯带"), strips.actions.map { it.name })
        assertTrue(strips.actions.all { it.power == BulkPower.OFF })

        val paraphrases = listOf(
            "关掉客厅所有的灯",
            "请关闭客厅全部灯",
            "把客厅所有灯关掉",
            "帮我把客厅灯全部关掉",
            "客厅所有灯关掉",
            "关闭客厅所有灯谢谢",
        )
        for (phrase in paraphrases) {
            val plan = BulkLightIntent.plan(assertNotNull(BulkLightIntent.parse(phrase), phrase), home())
            assertEquals(listOf("main", "strip", "spot"), plan.actions.map { it.deviceId }, phrase)
            assertTrue(plan.actions.all { it.power == BulkPower.OFF }, phrase)
        }
        val bedroom = BulkLightIntent.plan(assertNotNull(BulkLightIntent.parse("把卧室的灯都关了")), home())
        assertEquals(listOf("主卧灯"), bedroom.actions.map { it.name })
        assertTrue(bedroom.actions.all { it.power == BulkPower.OFF })
    }

    @Test
    fun singleDeviceAndAttributeUtterancesStayOutOfTheBulkPath() {
        assertNull(BulkLightIntent.parse("关闭客厅射灯"))
        assertNull(BulkLightIntent.parse("关闭客厅主灯"))
        assertNull(BulkLightIntent.parse("打开客厅射灯，亮度2%，色温3000K"))
        assertNull(BulkLightIntent.parse("把客厅灯调暖一点"))
        assertNull(BulkLightIntent.parse("你好"))
        assertNull(BulkLightIntent.parse("关闭客厅所有灯吗"))
    }

    @Test
    fun failedReadbackIsReportedAndNeverRetriedAsOn() = runBlocking {
        val plan = BulkLightIntent.plan(assertNotNull(BulkLightIntent.parse("关闭客厅所有灯")), home())
        val calls = mutableListOf<BulkPower>()
        val report = BulkLightBatch.execute(plan) { action ->
            calls += action.power
            if (action.deviceId == "spot") {
                BulkLightWriteResult(verified = false, failed = true, detail = "回读仍为开启")
            } else {
                BulkLightWriteResult(verified = true, failed = false, detail = "已关闭")
            }
        }
        assertEquals(listOf(BulkPower.OFF, BulkPower.OFF, BulkPower.OFF), calls)
        assertTrue(report.summary().contains("主灯"))
        assertTrue(report.summary().contains("灯带"))
        assertTrue(report.summary().contains("射灯（回读仍为开启）"))
        assertTrue(report.summary().contains("未能确认"))
    }

    @Test
    fun offIntentRejectsExplicitOnAndAppearanceWrites() {
        val off = "关闭客厅所有灯"
        val turnOn = buildJsonObject {
            put("device_name", "客厅射灯")
            put("action", "on")
        }
        assertNotNull(ExplicitPowerGuard.userIntentRejection(off, "control_light", turnOn))
        val brightnessOnly = buildJsonObject {
            put("device_name", "客厅射灯")
            put("brightness", 2)
            put("color_temperature", 3000)
        }
        assertNotNull(ExplicitPowerGuard.userIntentRejection(off, "control_light", brightnessOnly))
        val mcpOn = buildJsonObject {
            put("attribute", "on_off")
            put("action", "on")
        }
        assertNotNull(ExplicitPowerGuard.userIntentRejection(off, "aqara__device_status_control", mcpOn))
        val mcpBrightness = buildJsonObject {
            put("attribute", "brightness")
            put("action", "set")
            put("value", "2")
        }
        assertNotNull(ExplicitPowerGuard.userIntentRejection(off, "aqara__device_status_control", mcpBrightness))

        val turnOff = buildJsonObject {
            put("device_name", "客厅射灯")
            put("action", "off")
            put("brightness", 100)
            put("color_temperature", 3000)
        }
        assertNull(ExplicitPowerGuard.userIntentRejection(off, "control_light", turnOff))

        val previousOn = "打开客厅射灯，亮度2%，色温3000K"
        assertNull(ExplicitPowerGuard.userIntentRejection(previousOn, "control_light", turnOn))
        assertEquals(BulkPower.OFF, ExplicitPowerGuard.direction(off))
        assertEquals(BulkPower.ON, ExplicitPowerGuard.direction(previousOn))
    }

    @Test
    fun sameDeviceCannotFlipWithinOneTurn() {
        val ledger = TurnPowerLedger()
        val off = buildJsonObject {
            put("device_name", "客厅射灯")
            put("action", "off")
        }
        val on = buildJsonObject {
            put("device_name", "客厅射灯")
            put("action", "on")
        }
        assertNull(ledger.rejection("帮我处理一下", "control_light", off))
        ledger.record("control_light", off)
        val blocked = assertNotNull(ledger.rejection("帮我处理一下", "control_light", on))
        assertTrue(blocked.contains("拒绝"))
    }

    @Test
    fun batchToolPowerMustMatchTheUtterance() {
        val args = buildJsonObject {
            put("room", "客厅")
            put("power", "on")
        }
        assertNotNull(ExplicitPowerGuard.userIntentRejection("关闭客厅所有灯", BulkLightIntent.TOOL_NAME, args))
        assertNull(ExplicitPowerGuard.userIntentRejection("关闭客厅所有灯", BulkLightIntent.TOOL_NAME, buildJsonObject {
            put("room", "客厅")
            put("power", "off")
        }))
        assertNull(BulkLightIntent.commandFromArguments(buildJsonObject {
            put("power", "off")
            put("brightness", 2)
        }))
    }
}

class BulkLightToolSelectionTest {
    @Test
    fun selectorOffersBatchToolForAllLightsPhrase() {
        val tools = listOf(
            LlmToolDefinition("list_home_devices", "查询", JsonObject(emptyMap())),
            LlmToolDefinition("control_light", "控制", JsonObject(emptyMap())),
            LlmToolDefinition(BulkLightIntent.TOOL_NAME, "批量开关", JsonObject(emptyMap())),
            LlmToolDefinition("aqara__device_status_inquiry", "查询状态", JsonObject(emptyMap())),
            LlmToolDefinition("run_scene", "场景", JsonObject(emptyMap())),
        )
        val selected = ToolSelector.selectToolsForPrompt(
            prompt = "关闭客厅所有灯",
            allTools = tools,
            isLocalModel = true,
            maxLocalTools = 4,
        )
        assertTrue(selected.any { it.name == BulkLightIntent.TOOL_NAME })
    }
}
