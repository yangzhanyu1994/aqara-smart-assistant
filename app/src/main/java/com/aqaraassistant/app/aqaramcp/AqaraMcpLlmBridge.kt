package com.aqaraassistant.app.aqaramcp

import com.aqaraassistant.app.model.TextModelProtocol
import com.aqaraassistant.llm.LlmToolDefinition
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import mcp.AqaraMcp
import mcp.McpTool

object AqaraMcpToolNaming {
    const val PREFIX: String = "aqara__"
    const val LIST_RESOURCES_TOOL: String = "${PREFIX}list_mcp_resources"
    const val READ_RESOURCE_TOOL: String = "${PREFIX}read_mcp_resource"

    fun llmToolName(remoteToolName: String): String = "$PREFIX$remoteToolName"

    fun parseRemoteToolName(llmToolName: String): String? {
        if (!llmToolName.startsWith(PREFIX)) return null
        val remote = llmToolName.removePrefix(PREFIX)
        if (remote.isBlank() || remote == "list_mcp_resources" || remote == "read_mcp_resource") return null
        return remote
    }

    fun isAqaraNamespaced(llmToolName: String): Boolean = llmToolName.startsWith(PREFIX)
}

object LlmToolAggregate {
    // 对齐 OpenAiCompatibleGateway.MAX_TOOLS = 32，避免工具超限引发 INVALID_REQUEST
    const val MAX_TOTAL_LLM_TOOLS: Int = 32

    fun truncateForModel(
        localTools: List<LlmToolDefinition>,
        aqaraTools: List<LlmToolDefinition>,
        customTools: List<LlmToolDefinition>,
    ): Pair<List<LlmToolDefinition>, String?> {
        val reserved = localTools + aqaraTools
        if (reserved.size + customTools.size <= MAX_TOTAL_LLM_TOOLS) {
            return reserved + customTools to null
        }
        val customBudget = (MAX_TOTAL_LLM_TOOLS - reserved.size).coerceAtLeast(0)
        val trimmedCustom = customTools.take(customBudget)
        val note = buildString {
            if (aqaraTools.isNotEmpty()) {
                append("已注入 Aqara 官方 MCP 工具 ${aqaraTools.size} 个。")
            }
            if (customTools.size > trimmedCustom.size) {
                append("第三方 MCP 工具过多，仅注入前 ${trimmedCustom.size} 个。")
            }
            if (reserved.size + trimmedCustom.size > MAX_TOTAL_LLM_TOOLS) {
                append("工具总数超过上限 ${MAX_TOTAL_LLM_TOOLS}，已裁剪。")
            }
        }.trim()
        return (reserved + trimmedCustom) to note.ifBlank { null }
    }
}

object AqaraMcpLlmBridge {
    private val localToolNames = setOf(
        "get_current_location",
        "get_current_time",
        "read_calendar_events",
        "list_calendars",
        "create_ai_scene",
        "propose_local_automation",
        "create_automation",
        "save_memory_fact",
        "query_memory_graph",
        "control_light",
        com.aqaraassistant.agent.BulkLightIntent.TOOL_NAME,
        com.aqaraassistant.agent.RoomLightLevelIntent.TOOL_NAME,
        "run_scene",
        "list_home_devices",
        "read_local_operation_log",
        AqaraMcpToolNaming.LIST_RESOURCES_TOOL,
        AqaraMcpToolNaming.READ_RESOURCE_TOOL,
    )

    fun toLlmDefinitions(
        discovered: List<McpTool>,
        protocol: TextModelProtocol,
        includeResourceTools: Boolean,
    ): List<LlmToolDefinition> {
        val defs = mutableListOf<LlmToolDefinition>()
        for (tool in discovered) {
            val risk = AqaraMcpLlmAuthorization.classifyToolName(tool.name)
            if (risk == McpToolRiskLevel.UNKNOWN_DENIED) continue
            val llmName = uniqueLlmName(tool.name)
            val safeDesc = LlmToolSchemaSanitizer.sanitizeToolDescription(tool.description.ifBlank { tool.name }, 360)
            val riskHint = if (risk == McpToolRiskLevel.HIGH_RISK) "【高风险需确认】" else ""
            val description = "Aqara 官方 MCP${riskHint}：$safeDesc"
            val schema = LlmToolSchemaSanitizer.sanitize(protocol, tool.inputSchema)
            defs += LlmToolDefinition(name = llmName, description = description, inputSchema = schema)
        }
        if (includeResourceTools) {
            defs += resourceTools()
        }
        return defs
    }

    fun uniqueLlmName(remoteName: String): String {
        val candidate = AqaraMcpToolNaming.llmToolName(remoteName)
        if (candidate !in localToolNames) return candidate
        return "${AqaraMcpToolNaming.PREFIX}remote_$remoteName"
    }

    fun resourceTools(): List<LlmToolDefinition> = listOf(
        LlmToolDefinition(
            name = AqaraMcpToolNaming.LIST_RESOURCES_TOOL,
            description = "列出 Aqara 官方 MCP 服务器暴露的 resources（只读）。",
            inputSchema = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {}
            },
        ),
        LlmToolDefinition(
            name = AqaraMcpToolNaming.READ_RESOURCE_TOOL,
            description = "读取 Aqara MCP resource 内容（只读），参数 uri 来自 list_mcp_resources。",
            inputSchema = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("uri") {
                        put("type", "string")
                        put("description", "resource URI")
                    }
                }
                put("required", buildJsonArray { add(JsonPrimitive("uri")) })
            },
        ),
    )

    fun documentedToolCatalogForReleaseNotes(): List<String> = AqaraMcp.documentedOfficialToolNames
}