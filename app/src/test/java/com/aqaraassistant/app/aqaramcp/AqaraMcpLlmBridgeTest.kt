package com.aqaraassistant.app.aqaramcp

import com.aqaraassistant.app.model.TextModelProtocol
import com.aqaraassistant.llm.LlmToolDefinition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mcp.McpTool

class AqaraMcpLlmBridgeTest {

    @Test
    fun namespacingAvoidsLocalToolCollision() {
        val name = AqaraMcpLlmBridge.uniqueLlmName("get_current_location")
        assertTrue(name.startsWith(AqaraMcpToolNaming.PREFIX))
        assertNotNull(AqaraMcpToolNaming.parseRemoteToolName("aqara__device_status_inquiry"))
        assertEquals("device_status_inquiry", AqaraMcpToolNaming.parseRemoteToolName("aqara__device_status_inquiry"))
    }

    @Test
    fun schemaSanitizerKeepsObjectShapeForGemini() {
        val raw = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("deviceId", buildJsonObject {
                    put("type", "string")
                    put("description", "设备 ID")
                })
            })
        }
        val sanitized = LlmToolSchemaSanitizer.sanitize(TextModelProtocol.GEMINI_NATIVE, raw)
        assertEquals("object", sanitized["type"]?.toString()?.trim('"'))
    }

    @Test
    fun aggregateTruncationPrefersAqaraOverCustom() {
        val local = listOf(LlmToolDefinition("local_tool", "", JsonObject(emptyMap())))
        val aqara = List(10) { index ->
            LlmToolDefinition("aqara__$index", "", JsonObject(emptyMap()))
        }
        val custom = List(50) { index ->
            LlmToolDefinition("srv__tool$index", "", JsonObject(emptyMap()))
        }
        val (merged, note) = LlmToolAggregate.truncateForModel(local, aqara, custom)
        assertTrue(merged.size <= LlmToolAggregate.MAX_TOTAL_LLM_TOOLS)
        assertTrue(merged.any { it.name.startsWith("aqara__") })
        assertNotNull(note)
    }

    @Test
    fun bridgeMapsDiscoveredTools() {
        val tools = listOf(
            McpTool("device_log_inquiry", "读取设备日志", buildJsonObject { put("type", "object") }),
        )
        val defs = AqaraMcpLlmBridge.toLlmDefinitions(
            tools,
            TextModelProtocol.OPENAI_COMPATIBLE,
            includeResourceTools = false,
        )
        assertEquals(1, defs.size)
        assertEquals("aqara__device_log_inquiry", defs[0].name)
    }
}