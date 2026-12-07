package com.aqaraassistant.localllm

import com.aqaraassistant.llm.LlmMessage
import com.aqaraassistant.llm.LlmRequest
import com.aqaraassistant.llm.LlmToolDefinition
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 端侧模型原生工具语法变体：
 * - `MINICPM5_XML`: `<function name="..."><param name="...">...</param></function>`
 * - `QWEN_XML_TOOL_CALL`: `<tool_call><function=...><parameter=...>...</parameter></function></tool_call>`（用于 MiniCPM-V-4.7-1B）
 */
enum class LocalToolSyntax {
    MINICPM5_XML,
    QWEN_XML_TOOL_CALL,
}

/**
 * 严格对齐 OpenBMB MiniCPM5 / MiniCPM-V-4.7 官方 `chat_template` 的 Prompt 渲染器：
 * - `<|im_start|>system` / `user` / `assistant` / `<|im_end|>`
 * - `<tools> ... </tools>` 工具签名注入与模型原生 XML 工具规范
 * - `<tool_response> ... </tool_response>` 工具结果回传
 * - 默认注入 `<think>\n\n</think>\n\n` 关闭冗长思维链以显著降低端侧首 Token 与总耗时
 */
object MiniCpmPromptFormatter {

    fun format(
        request: LlmRequest,
        enableThinking: Boolean = false,
        useThinkingTemplate: Boolean = true,
        toolSyntax: LocalToolSyntax = LocalToolSyntax.MINICPM5_XML,
    ): String {
        val sb = StringBuilder()
        val systemMsg = request.messages.firstOrNull() as? LlmMessage.System
        val turns = if (systemMsg != null) request.messages.drop(1) else request.messages

        val toolsBlock = if (request.tools.isNotEmpty()) buildToolsSection(request.tools, toolSyntax) else null
        if (systemMsg != null || toolsBlock != null) {
            sb.append("<|im_start|>system\n")
            if (systemMsg != null) {
                sb.append(systemMsg.text.trim())
                if (toolsBlock != null) sb.append("\n\n").append(toolsBlock)
            } else if (toolsBlock != null) {
                sb.append(toolsBlock)
            }
            sb.append("<|im_end|>\n")
        }

        var idx = 0
        while (idx < turns.size) {
            when (val msg = turns[idx]) {
                is LlmMessage.System -> {
                    sb.append("<|im_start|>system\n").append(msg.text).append("<|im_end|>\n")
                    idx++
                }
                is LlmMessage.User -> {
                    sb.append("<|im_start|>user\n").append(msg.text).append("<|im_end|>\n")
                    idx++
                }
                is LlmMessage.Assistant -> {
                    sb.append("<|im_start|>assistant\n")
                    if (useThinkingTemplate) {
                        sb.append("<think>\n\n</think>\n\n")
                    }
                    val body = msg.text.orEmpty().trim()
                    if (body.isNotEmpty()) sb.append(body)
                    if (msg.proposals.isNotEmpty()) {
                        msg.proposals.forEachIndexed { pIdx, prop ->
                            if (body.isNotEmpty() || pIdx > 0) sb.append('\n')
                            sb.append(renderFunctionCallXml(prop.name, prop.arguments, toolSyntax))
                        }
                    }
                    sb.append("<|im_end|>\n")
                    idx++
                }
                is LlmMessage.ToolResult -> {
                    sb.append("<|im_start|>user")
                    while (idx < turns.size && turns[idx] is LlmMessage.ToolResult) {
                        val tr = turns[idx] as LlmMessage.ToolResult
                        sb.append("\n<tool_response>\n")
                            .append(tr.text)
                            .append("\n</tool_response>")
                        idx++
                    }
                    sb.append("<|im_end|>\n")
                }
            }
        }

        sb.append("<|im_start|>assistant\n")
        if (useThinkingTemplate) {
            if (!enableThinking) {
                sb.append("<think>\n\n</think>\n\n")
            } else {
                sb.append("<think>\n")
            }
        }
        return sb.toString()
    }

    private fun buildToolsSection(tools: List<LlmToolDefinition>, toolSyntax: LocalToolSyntax): String = buildString {
        append("# Tools\n\nYou are provided with function signatures within <tools></tools> XML tags:\n<tools>")
        for (tool in tools) {
            append('\n')
            val signature = buildJsonObject {
                put("type", "function")
                put(
                    "function",
                    buildJsonObject {
                        put("name", tool.name)
                        put("description", tool.description.take(96))
                        put("parameters", compactSchema(tool.inputSchema))
                    },
                )
            }
            append(Json.encodeToString(JsonObject.serializer(), signature))
        }
        when (toolSyntax) {
            LocalToolSyntax.MINICPM5_XML -> append(
                "\n</tools>\n\nTool usage guidelines:\n" +
                    "- You may call zero or more functions. If no function calls are needed, just answer normally and do not include any <function ... </function>.\n" +
                    "- When calling a function, return an XML object within <function ... </function> using:\n" +
                    "<function name=\"function-name\"><param name=\"param-name\">param-value</param></function>\n" +
                    "- param-value may be multi-line. If it contains <, & or newline characters, wrap it in a CDATA block: <param name=\"param-name\"><![CDATA[...multi-line value...]]></param>",
            )
            LocalToolSyntax.QWEN_XML_TOOL_CALL -> append(
                "\n</tools>\n\nIf you choose to call a function ONLY reply in the following format with NO suffix:\n\n" +
                    "<tool_call>\n<function=example_function_name>\n<parameter=example_parameter_1>\nvalue_1\n</parameter>\n</function>\n</tool_call>\n\n" +
                    "<IMPORTANT>\nReminder:\n" +
                    "- Function calls MUST follow the specified format: an inner <function=...></function> block must be nested within <tool_call></tool_call> XML tags\n" +
                    "- Required parameters MUST be specified\n" +
                    "- If no function call is needed, answer normally without <tool_call> tags.",
            )
        }
    }

    /** 剥离工具参数中冗长的说明文本，保留 type / properties / enum / required 等关键约束以压缩端侧 Token。 */
    private fun compactSchema(schema: JsonObject): JsonObject = buildJsonObject {
        for ((k, v) in schema) {
            if (k == "description" || k == "title" || k == "examples") continue
            put(k, compactElement(v))
        }
    }

    private fun compactElement(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> compactSchema(element)
        is JsonArray -> JsonArray(element.map(::compactElement))
        else -> element
    }

    private fun renderFunctionCallXml(name: String, args: JsonObject, toolSyntax: LocalToolSyntax): String = buildString {
        when (toolSyntax) {
            LocalToolSyntax.MINICPM5_XML -> {
                append("<function name=\"").append(name).append("\">")
                for ((k, v) in args) {
                    append("<param name=\"").append(k).append("\">")
                    val raw = (v as? JsonPrimitive)?.takeIf { it.isString }?.content ?: v.toString()
                    if (raw.contains('<') || raw.contains('&') || raw.contains('\n')) {
                        append("<![CDATA[").append(raw).append("]]>")
                    } else {
                        append(raw)
                    }
                    append("</param>")
                }
                append("</function>")
            }
            LocalToolSyntax.QWEN_XML_TOOL_CALL -> {
                append("<tool_call>\n<function=").append(name).append(">\n")
                for ((k, v) in args) {
                    val raw = (v as? JsonPrimitive)?.takeIf { it.isString }?.content ?: v.toString()
                    append("<parameter=").append(k).append(">\n").append(raw).append("\n</parameter>\n")
                }
                append("</function>\n</tool_call>")
            }
        }
    }
}
