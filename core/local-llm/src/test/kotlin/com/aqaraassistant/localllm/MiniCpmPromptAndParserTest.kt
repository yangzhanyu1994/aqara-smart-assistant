package com.aqaraassistant.localllm

import com.aqaraassistant.llm.LlmMessage
import com.aqaraassistant.llm.LlmRequest
import com.aqaraassistant.llm.LlmToolDefinition
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MiniCpmPromptAndParserTest {

    private val controlLightTool = LlmToolDefinition(
        name = "control_light",
        description = "控制灯光开关与亮度",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("device_name") { put("type", "string") }
                putJsonObject("action") { put("type", "string") }
                putJsonObject("brightness") { put("type", "integer") }
                putJsonObject("repeat_daily") { put("type", "boolean") }
                putJsonObject("device_ids") { put("type", "array") }
            }
            put("required", buildJsonArray { add(JsonPrimitive("device_name")) })
        },
    )

    @Test
    fun formatterRendersToolsAndMessagesWithDisabledThinking() {
        val req = LlmRequest(
            model = "minicpm5-2b",
            messages = listOf(
                LlmMessage.System("你是智能家居助手。"),
                LlmMessage.User("把客厅主灯调到 60%"),
            ),
            tools = listOf(controlLightTool),
        )
        val prompt = MiniCpmPromptFormatter.format(req, enableThinking = false)
        assertTrue(prompt.contains("<|im_start|>system"))
        assertTrue(prompt.contains("<tools>"))
        assertTrue(prompt.contains("\"control_light\""))
        assertTrue(prompt.contains("<|im_start|>user\n把客厅主灯调到 60%<|im_end|>"))
        assertTrue(prompt.endsWith("<|im_start|>assistant\n<think>\n\n</think>\n\n"))
    }

    @Test
    fun parserExtractsXmlFunctionCallsWithSchemaCoercionAndCdata() {
        val raw = """
            <think>我需要先调用控制灯光工具。</think>
            <function name="control_light"><param name="device_name"><![CDATA[客厅<主灯>]]></param><param name="action">on</param><param name="brightness">60</param><param name="repeat_daily">true</param><param name="device_ids">["ep1","ep2"]</param></function><|im_end|>
        """.trimIndent()

        val parsed = MiniCpmOutputParser.parse(raw, listOf(controlLightTool))
        assertEquals("", parsed.visibleText)
        assertEquals(1, parsed.proposals.size)
        val p = parsed.proposals.single()
        assertEquals("control_light", p.name)
        assertEquals("客厅<主灯>", (p.arguments["device_name"] as JsonPrimitive).content)
        assertEquals("on", (p.arguments["action"] as JsonPrimitive).content)
        assertEquals(60, (p.arguments["brightness"] as JsonPrimitive).intOrNull)
        assertEquals(true, (p.arguments["repeat_daily"] as JsonPrimitive).booleanOrNull)
        assertEquals(2, (p.arguments["device_ids"] as JsonArray).size)
    }

    @Test
    fun parserSupportsJsonToolCallFallbackAndStreamFilterHidesXmlTags() {
        val fallbackRaw = """好的，马上查。<tool_call>{"name":"list_home_devices","arguments":{}}</tool_call>"""
        val parsed = MiniCpmOutputParser.parse(fallbackRaw, emptyList())
        assertEquals("好的，马上查。", parsed.visibleText)
        assertEquals("list_home_devices", parsed.proposals.single().name)

        val filter = MiniCpmStreamFilter()
        val pieces = listOf("已为您", "查询客厅", "灯<func", "tion name=\"control_light\">", "<param name=\"action\">off</param></function>")
        val emitted = buildString {
            for (piece in pieces) {
                filter.feed(piece)?.let { append(it) }
            }
        }
        assertEquals("已为您查询客厅灯", emitted)
        assertFalse(emitted.contains("<function"))
    }

    @Test
    fun streamFilterSkipsThinkBlockAndFlushesTrailingLessThanText() {
        val filter = MiniCpmStreamFilter()
        val pieces = listOf("<think>推理", "思考中</think>\n\n", "客厅灯已关闭，", "当前温度 < 25℃")
        val emitted = buildString {
            for (piece in pieces) {
                filter.feed(piece)?.let { append(it) }
            }
            filter.flushTail()?.let { append(it) }
        }
        assertEquals("客厅灯已关闭，当前温度 < 25℃", emitted)
    }

    @Test
    fun formatterOmitsThinkTagsWhenUseThinkingTemplateDisabled() {
        val req = LlmRequest(
            model = "minicpm-v-4.7-1b",
            messages = listOf(
                LlmMessage.System("你是助手。"),
                LlmMessage.Assistant("你好"),
                LlmMessage.User("在吗"),
            ),
        )
        val prompt = MiniCpmPromptFormatter.format(req, enableThinking = false, useThinkingTemplate = false)
        assertFalse(prompt.contains("<think>"))
        assertTrue(prompt.endsWith("<|im_start|>assistant\n"))
    }

    @Test
    fun formatsAndParsesQwenXmlToolCallSyntaxForMiniCpmV47() {
        val req = LlmRequest(
            model = "minicpm-v-4.7-1b",
            messages = listOf(
                LlmMessage.System("你是家居助手"),
                LlmMessage.User("打开客厅主灯调到50%"),
            ),
            tools = listOf(controlLightTool),
        )
        val prompt = MiniCpmPromptFormatter.format(
            req,
            enableThinking = false,
            useThinkingTemplate = false,
            toolSyntax = LocalToolSyntax.QWEN_XML_TOOL_CALL,
        )
        assertTrue(prompt.contains("<tool_call>"))
        assertTrue(prompt.contains("<function=example_function_name>"))
        assertTrue(prompt.contains("<parameter=example_parameter_1>"))

        val qwenOutput = """
            <tool_call>
            <function=control_light>
            <parameter=device_name>
            客厅主灯
            </parameter>
            <parameter=action>
            on
            </parameter>
            <parameter=brightness>
            50
            </parameter>
            </function>
            </tool_call>
        """.trimIndent()
        val parsed = MiniCpmOutputParser.parse(qwenOutput, listOf(controlLightTool))
        assertEquals("", parsed.visibleText)
        assertEquals(1, parsed.proposals.size)
        val prop = parsed.proposals.single()
        assertEquals("control_light", prop.name)
        assertEquals("客厅主灯", (prop.arguments["device_name"] as JsonPrimitive).content)
        assertEquals("on", (prop.arguments["action"] as JsonPrimitive).content)
        assertEquals(50, (prop.arguments["brightness"] as JsonPrimitive).intOrNull)
    }
}
