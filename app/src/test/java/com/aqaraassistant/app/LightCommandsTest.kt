package com.aqaraassistant.app

import com.aqaraassistant.agent.ToolSelector
import com.aqaraassistant.llm.LlmToolDefinition
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LightCommandsTest {
    private val rooms = listOf("客厅", "主卧", "次卧", "书房", "阳台", "玄关", "厨房", "餐厅", "走廊", "儿童房")
    private val lamps = listOf("主灯", "筒灯", "灯带", "壁灯", "落地灯", "台灯")
    private val devices = rooms.flatMap { room -> lamps.map { lamp ->
        LightCommands.Candidate(room + lamp, room, listOf(lamp))
    } }

    @Test fun threeHundredSyntheticCommands() {
        for (device in devices) {
            val id = device.id
            val cases = mapOf(
                "请打开$id" to LightCommands.Command(id, "on"),
                "帮我把${id}关掉" to LightCommands.Command(id, "off"),
                "把${id}亮度调到50%" to LightCommands.Command(id, percent = 50),
                "${id}色温调至3500K" to LightCommands.Command(id, kelvin = 3500),
                "${id}调到80％。" to LightCommands.Command(id, percent = 80),
            )
            for ((input, expected) in cases) {
                assertEquals(expected, LightCommands.parse(input), input)
                assertEquals(id, LightCommands.resolve(expected.target, devices, true), input)
            }
        }
    }

    @Test fun singleTargetWithExplicitSettings() {
        val expected = LightCommands.Command("客厅射灯", "on", 10, 5000)
        assertEquals(expected, LightCommands.parse("打开客厅射灯，亮度10%，色温5000K"))
        assertEquals(expected, LightCommands.parse("请帮我开启客厅射灯, 色温调到5000k, 亮度设为10％。"))
        for (text in listOf("关闭客厅射灯，亮度10%", "打开客厅射灯，亮度10%，亮度20%",
            "打开客厅射灯，亮度110%", "打开客厅射灯，色温10%", "打开客厅射灯，色温6600K",
            "打开客厅射灯，关闭卧室灯", "不要打开客厅射灯，亮度10%", "打开所有灯，亮度10%",
            "打开客厅射灯，亮度10%，然后关灯", "打开客厅射灯，亮度10%，")) {
            assertNull(LightCommands.parse(text), text)
        }
    }

    @Test fun noSpeculativeDevice() {
        val sample = devices.filterNot { it.id == "客厅壁灯" }
        for (q in listOf("客厅壁灯", "主灯", "客厅", "客厅灯", "车库筒灯", "")) {
            assertNull(LightCommands.resolve(q, sample), q)
        }
        assertEquals("客厅主灯", LightCommands.resolve("大厅的大灯", sample))
        assertNull(LightCommands.resolve("主卧主灯", sample + LightCommands.Candidate("duplicate", "主卧", listOf("主灯"))))
        for (q in listOf("不要关灯", "打开客厅主灯吗", "每天晚上关闭客厅主灯", "打开所有灯",
            "关闭主卧主灯和筒灯", "主灯调到0%", "主灯调到101%", "主灯色温调至7000K", "主灯亮度调至3000K",
            "记住我喜欢打开主灯", "关闭客厅灯，除了灯带", "十分钟后关闭主灯")) {
            assertNull(LightCommands.parse(q), q)
        }
    }

    @Test fun localTimeRequestSkipsDeviceDiscovery() {
        val tools = listOf("control_light", "get_current_time", "run_scene")
            .map { LlmToolDefinition(it, it, JsonObject(emptyMap())) }
        for (local in listOf(true, false)) {
            assertEquals(listOf("get_current_time"),
                ToolSelector.selectToolsForPrompt("现在几点了？", tools, local).map { it.name })
        }
        assertTrue(!ToolSelector.isHostOnlyRequest("现在几点了，关灯"))
    }

    @Test fun relativeRequiresFreshFocus() {
        val last = LightCommands.Focus("1", "客厅主灯", 10L, 40, 60)
        assertEquals(30, LightCommands.follow("再暗一点", last, 90_010L)?.percent)
        assertEquals(50, LightCommands.follow("亮一点", last, 20L)?.percent)
        assertEquals(60, LightCommands.follow("还是刚才那个亮度", last, 20L)?.percent)
        assertEquals(3000, LightCommands.follow("换成暖光", last, 20L)?.kelvin)
        assertNull(LightCommands.follow("再暗一点", last, 90_011L))
        assertNull(LightCommands.follow("再暗一点", null, 100L))
        assertNull(LightCommands.follow("再低一点", last.copy(brightness = null), 30L))
    }

    @Test fun deferredAndMemoryRequestsKeepTheirTools() {
        val tools = listOf("list_home_devices", "control_light", "run_scene", "aqara__device_status_inquiry",
            "create_automation", "propose_local_automation", "save_memory_fact", "query_memory_graph")
            .map { LlmToolDefinition(it, it, JsonObject(emptyMap())) }
        for ((prompt, tool) in mapOf("每天晚上十点关闭客厅主灯" to "create_automation",
            "记住我喜欢客厅灯暖一点" to "save_memory_fact")) {
            val result = ToolSelector.selectToolsForPrompt(prompt, tools, true)
            assertEquals(tool, result.first().name)
            assertTrue(result.size <= 4 && result.none { it.name == "control_light" })
            assertEquals(tool, ToolSelector.selectToolsForPrompt(prompt, tools, false, maxCloudTools = 1).first().name)
        }
    }
}
