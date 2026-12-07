package com.aqaraassistant.localllm

import com.aqaraassistant.llm.LlmToolDefinition
import com.aqaraassistant.llm.LlmToolProposal
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.atomic.AtomicLong

data class ParsedMiniCpmOutput(
    val visibleText: String,
    val proposals: List<LlmToolProposal>,
)

/**
 * 解析 MiniCPM5 输出：
 * 1) 剥离 `<think>...</think>` 与 `<|im_end|>` 等残留标记；
 * 2) 解析原生 XML 工具调用 `<function name="..."><param name="...">...</param></function>`（含 CDATA 与 Schema 类型转换）；
 * 3) 回退兼容 `<tool_call>{...}</tool_call>` JSON 格式。
 */
object MiniCpmOutputParser {
    private val callSeq = AtomicLong(1L)
    private val thinkBlockRegex = Regex("""<think>[\s\S]*?</think>""")
    private val functionRegex = Regex("""<function\s+name\s*=\s*["']([^"']+)["']\s*>([\s\S]*?)</function>""")
    private val paramRegex = Regex("""<param\s+name\s*=\s*["']([^"']+)["']\s*>([\s\S]*?)</param>""")
    private val qwenFunctionRegex = Regex("""<function\s*=\s*([A-Za-z0-9_.-]+)\s*>([\s\S]*?)</function>""")
    private val qwenParamRegex = Regex("""<parameter\s*=\s*([A-Za-z0-9_.-]+)\s*>([\s\S]*?)</parameter>""")
    private val toolCallJsonRegex = Regex("""<tool_call>\s*(\{[\s\S]*?\})\s*</tool_call>""")

    fun parse(
        rawOutput: String,
        tools: List<LlmToolDefinition>,
    ): ParsedMiniCpmOutput {
        val toolMap = tools.associateBy { it.name }
        var text = rawOutput
            .replace("<|im_end|>", "")
            .replace("<|endoftext|>", "")
        text = thinkBlockRegex.replace(text, "").trim()
        // 若存在未闭合的 <think>，截掉思考片段
        val openThink = text.indexOf("<think>")
        if (openThink >= 0) {
            text = text.substring(0, openThink).trim()
        }

        val proposals = mutableListOf<LlmToolProposal>()

        // 1) 主路径：MiniCPM5 XML <function name="..."><param name="...">...</param></function>
        for (match in functionRegex.findAll(text)) {
            val fnName = match.groupValues[1].trim()
            if (fnName.isEmpty()) continue
            val body = match.groupValues[2]
            val propSchemas = (toolMap[fnName]?.inputSchema?.get("properties") as? JsonObject).orEmpty()
            val args = buildJsonObject {
                for (pm in paramRegex.findAll(body)) {
                    val pName = pm.groupValues[1].trim()
                    if (pName.isEmpty()) continue
                    var pRaw = pm.groupValues[2]
                    pRaw = unwrapCdata(pRaw)
                    val pSchema = propSchemas[pName] as? JsonObject
                    put(pName, coerceJsonValue(pRaw, pSchema))
                }
            }
            proposals += LlmToolProposal(
                callId = "local_${callSeq.getAndIncrement()}",
                name = fnName,
                arguments = args,
            )
        }
        text = functionRegex.replace(text, "").trim()

        // 1.5) Qwen3.5 / MiniCPM-V-4.7 原生 XML：<tool_call><function=name><parameter=k>v</parameter></function></tool_call>
        for (match in qwenFunctionRegex.findAll(text)) {
            val fnName = match.groupValues[1].trim()
            if (fnName.isEmpty()) continue
            val body = match.groupValues[2]
            val propSchemas = (toolMap[fnName]?.inputSchema?.get("properties") as? JsonObject).orEmpty()
            val args = buildJsonObject {
                for (pm in qwenParamRegex.findAll(body)) {
                    val pName = pm.groupValues[1].trim()
                    if (pName.isEmpty()) continue
                    val pRaw = unwrapCdata(pm.groupValues[2])
                    val pSchema = propSchemas[pName] as? JsonObject
                    put(pName, coerceJsonValue(pRaw, pSchema))
                }
            }
            proposals += LlmToolProposal(
                callId = "local_${callSeq.getAndIncrement()}",
                name = fnName,
                arguments = args,
            )
        }
        text = qwenFunctionRegex.replace(text, "").trim()

        // 2) 回退兼容：<tool_call>{"name":..., "arguments":...}</tool_call>
        if (proposals.isEmpty()) {
            for (match in toolCallJsonRegex.findAll(text)) {
                val jsonText = match.groupValues[1].trim()
                val obj = runCatching { Json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull() ?: continue
                val fnName = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
                if (fnName.isEmpty()) continue
                val argsObj = when (val rawArgs = obj["arguments"]) {
                    is JsonObject -> rawArgs
                    is JsonPrimitive -> runCatching {
                        Json.parseToJsonElement(rawArgs.content) as? JsonObject
                    }.getOrNull() ?: JsonObject(emptyMap())
                    else -> JsonObject(emptyMap())
                }
                proposals += LlmToolProposal(
                    callId = "local_${callSeq.getAndIncrement()}",
                    name = fnName,
                    arguments = argsObj,
                )
            }
            text = toolCallJsonRegex.replace(text, "").trim()
        }
        text = text.replace("<tool_call>", "").replace("</tool_call>", "").trim()

        return ParsedMiniCpmOutput(visibleText = text, proposals = proposals)
    }

    private fun unwrapCdata(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("<![CDATA[") && trimmed.endsWith("]]>")) {
            trimmed.removePrefix("<![CDATA[").removeSuffix("]]>")
        } else {
            trimmed
        }
    }

    private fun coerceJsonValue(raw: String, propSchema: JsonObject?): JsonElement {
        val declaredType = (propSchema?.get("type") as? JsonPrimitive)?.content?.lowercase()
        return when (declaredType) {
            "integer" -> raw.toLongOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(raw)
            "number" -> raw.toDoubleOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(raw)
            "boolean" -> when (raw.lowercase()) {
                "true" -> JsonPrimitive(true)
                "false" -> JsonPrimitive(false)
                else -> JsonPrimitive(raw)
            }
            "array" -> runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull()
                ?: JsonArray(
                    raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { JsonPrimitive(it) },
                )
            "object" -> runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
                ?: JsonPrimitive(raw)
            "string" -> JsonPrimitive(raw)
            else -> {
                if (raw == "null") JsonNull
                else if (raw == "true") JsonPrimitive(true)
                else if (raw == "false") JsonPrimitive(false)
                else if (raw.startsWith("[") || raw.startsWith("{")) {
                    runCatching { Json.parseToJsonElement(raw) }.getOrNull() ?: JsonPrimitive(raw)
                } else {
                    raw.toLongOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(raw)
                }
            }
        }
    }
}

/**
 * 流式输出过滤状态机：
 * 将正常自然语言增量实时透传给 UI，跳过 `<think>...</think>` 思考块后继续输出后续正文，
 * 遇到 `<function`、`<tool_call>`、`<|im_end|>` 或 `<|endoftext|>` 则停止向用户推送控制标记。
 */
class MiniCpmStreamFilter {
    private val rawBuffer = StringBuilder()
    private var inThinkBlock = false
    private var suppressedForTool = false
    private var emittedUpTo = 0

    fun feed(piece: String): String? {
        rawBuffer.append(piece)
        if (suppressedForTool) return null

        val full = rawBuffer.toString()
        val visible = StringBuilder()

        while (emittedUpTo < full.length) {
            if (suppressedForTool) break

            if (inThinkBlock) {
                val closeIdx = full.indexOf("</think>", startIndex = emittedUpTo)
                if (closeIdx < 0) {
                    break
                }
                emittedUpTo = closeIdx + "</think>".length
                while (emittedUpTo < full.length && (full[emittedUpTo] == '\n' || full[emittedUpTo] == '\r')) {
                    emittedUpTo++
                }
                inThinkBlock = false
                continue
            }

            val markers = listOf("<think>", "</think>", "<function", "<tool_call>", "<|im_end|>", "<|endoftext|>")
            var earliestIdx = -1
            var earliestMarker = ""
            for (marker in markers) {
                val idx = full.indexOf(marker, startIndex = emittedUpTo)
                if (idx >= 0 && (earliestIdx < 0 || idx < earliestIdx)) {
                    earliestIdx = idx
                    earliestMarker = marker
                }
            }

            if (earliestIdx >= 0) {
                if (earliestIdx > emittedUpTo) {
                    visible.append(full, emittedUpTo, earliestIdx)
                }
                when (earliestMarker) {
                    "<think>" -> {
                        inThinkBlock = true
                        emittedUpTo = earliestIdx + "<think>".length
                    }
                    "</think>" -> {
                        emittedUpTo = earliestIdx + "</think>".length
                        while (emittedUpTo < full.length && (full[emittedUpTo] == '\n' || full[emittedUpTo] == '\r')) {
                            emittedUpTo++
                        }
                    }
                    else -> {
                        suppressedForTool = true
                        emittedUpTo = earliestIdx
                    }
                }
                continue
            }

            val lastLt = full.lastIndexOf('<')
            val safeEnd = if (lastLt >= emittedUpTo && full.length - lastLt <= 14) {
                lastLt
            } else {
                full.length
            }
            if (safeEnd > emittedUpTo) {
                visible.append(full, emittedUpTo, safeEnd)
                emittedUpTo = safeEnd
            }
            break
        }

        return visible.toString().takeIf { it.isNotEmpty() }
    }

    /** 生成结束时吐出因末尾 '<' 暂留的普通可见文本（绝不输出未闭合思考块与控制标记）。 */
    fun flushTail(): String? {
        if (inThinkBlock || suppressedForTool) return null
        val full = rawBuffer.toString()
        if (emittedUpTo >= full.length) return null
        val rest = full.substring(emittedUpTo)
            .replace("<|im_end|>", "")
            .replace("<|endoftext|>", "")
        emittedUpTo = full.length
        return rest.takeIf { it.isNotEmpty() }
    }

    fun rawText(): String = rawBuffer.toString()
}
