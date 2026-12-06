package com.aqaraassistant.app.custommcp

import com.aqaraassistant.llm.LlmToolDefinition
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

@Serializable
enum class CustomMcpTransport {
    /** Try Streamable HTTP first, then SSE. */
    AUTO,
    STREAMABLE_HTTP,
    SSE,
}

@Serializable
enum class CustomMcpAuthType {
    NONE,
    BEARER,
    CUSTOM_HEADER,
}

@Serializable
data class CustomMcpServerProfile(
    val id: String,
    val displayName: String,
    val endpointUrl: String,
    val transport: CustomMcpTransport = CustomMcpTransport.STREAMABLE_HTTP,
    val authType: CustomMcpAuthType = CustomMcpAuthType.NONE,
    val customHeaderName: String = "x-api-key",
    val enabled: Boolean = true,
    /** Remote MCP tool name → user enabled for chat injection. */
    val tools: Map<String, Boolean> = emptyMap(),
) {
    fun secretStorageKey(): String = secretStorageKey(id)

    fun mcpServerId(): String = "custom-$id"

    companion object {
        private val safeId = Regex("[a-z][a-z0-9_-]{0,48}")
        private val safeName = Regex("[\\u0001-\\uffff]{1,64}")
        private val safeHeader = Regex("[A-Za-z0-9_-]{1,64}")
        private val safeUrl = Regex("https://[A-Za-z0-9._~:/?#\\[\\]@!$&'()*+,;=%-]{1,512}")

        fun secretStorageKey(id: String): String = "custom-mcp-$id"

        fun newId(): String = "mcp-${UUID.randomUUID().toString().replace("-", "").take(12)}"

        fun create(
            id: String,
            displayName: String,
            endpointUrl: String,
            transport: CustomMcpTransport,
            authType: CustomMcpAuthType,
            customHeaderName: String,
            enabled: Boolean,
            tools: Map<String, Boolean>,
        ): CustomMcpServerProfile? {
            if (!safeId.matches(id) || !safeName.matches(displayName) || !safeUrl.matches(endpointUrl)) return null
            if (authType == CustomMcpAuthType.CUSTOM_HEADER && !safeHeader.matches(customHeaderName)) return null
            return CustomMcpServerProfile(
                id = id,
                displayName = displayName.trim(),
                endpointUrl = endpointUrl.trim(),
                transport = transport,
                authType = authType,
                customHeaderName = customHeaderName.trim().ifBlank { "x-api-key" },
                enabled = enabled,
                tools = tools,
            )
        }

        fun encodeProfilesJson(profiles: List<CustomMcpServerProfile>): String =
            Json.encodeToString(ListSerializer(CustomMcpServerProfile.serializer()), profiles)

        fun decodeProfilesJson(raw: String?): List<CustomMcpServerProfile> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                Json.decodeFromString(ListSerializer(CustomMcpServerProfile.serializer()), raw)
            }.getOrDefault(emptyList())
        }

        const val EXA_SEARCH_URL = "https://mcp.exa.ai/mcp"

        /** Public Exa MCP — no API key required. */
        fun exaSearchPreset(): CustomMcpServerProfile = CustomMcpServerProfile(
            id = "exa-search",
            displayName = "Exa 联网搜索",
            endpointUrl = EXA_SEARCH_URL,
            transport = CustomMcpTransport.STREAMABLE_HTTP,
            authType = CustomMcpAuthType.NONE,
            customHeaderName = "x-api-key",
            enabled = true,
            tools = emptyMap(),
        )

        fun dedupeLoaded(profiles: List<CustomMcpServerProfile>): List<CustomMcpServerProfile> {
            val seen = LinkedHashSet<String>()
            return profiles.filter { profile ->
                val key = buildString {
                    append(CustomMcpFormValidation.normalizeUrl(profile.endpointUrl).lowercase())
                    append('|')
                    append(profile.authType.name)
                    append('|')
                    append(profile.customHeaderName.trim().lowercase())
                }
                seen.add(key)
            }
        }

        fun matchesExaPreset(profile: CustomMcpServerProfile): Boolean =
            CustomMcpFormValidation.normalizeUrl(profile.endpointUrl).equals(EXA_SEARCH_URL, ignoreCase = true) &&
                profile.authType == CustomMcpAuthType.NONE
    }
}

data class CustomMcpDiscoveredTool(
    val name: String,
    val description: String,
)

data class CustomMcpTestResult(
    val success: Boolean,
    val message: String,
    val tools: List<CustomMcpDiscoveredTool> = emptyList(),
)

/** Maps prefixed LLM tool names back to remote MCP invocation targets. */
data class CustomMcpToolBinding(
    val profile: CustomMcpServerProfile,
    val remoteToolName: String,
    val llmToolName: String,
)

object CustomMcpLimits {
    const val MAX_ENABLED_TOOLS = 24
    const val MAX_TOTAL_LLM_TOOLS = 36
}

object CustomMcpToolNaming {
    fun serverSlug(profile: CustomMcpServerProfile): String {
        val raw = profile.id.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
        return raw.take(24).ifBlank { "mcp" }
    }

    fun prefixedLlmToolName(profile: CustomMcpServerProfile, remoteToolName: String): String {
        val slug = serverSlug(profile)
        val tool = remoteToolName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(64)
        return "${slug}__${tool}"
    }

    fun parsePrefixedName(llmName: String): Pair<String, String>? {
        val index = llmName.indexOf("__")
        if (index <= 0 || index >= llmName.length - 2) return null
        return llmName.substring(0, index) to llmName.substring(index + 2)
    }
}

object CustomMcpLlmBridge {

    fun bindings(profiles: List<CustomMcpServerProfile>): List<CustomMcpToolBinding> =
        profiles.filter { it.enabled }.flatMap { profile ->
            profile.tools.filter { it.value }.keys.map { remote ->
                CustomMcpToolBinding(
                    profile = profile,
                    remoteToolName = remote,
                    llmToolName = CustomMcpToolNaming.prefixedLlmToolName(profile, remote),
                )
            }
        }

    fun toLlmDefinitions(
        profiles: List<CustomMcpServerProfile>,
        discoveredSchemas: Map<String, JsonObject>,
    ): List<LlmToolDefinition> {
        val defs = mutableListOf<LlmToolDefinition>()
        for (profile in profiles.filter { it.enabled }) {
            for ((remote, enabled) in profile.tools) {
                if (!enabled) continue
                val schema = discoveredSchemas[schemaKey(profile.id, remote)]
                    ?: defaultObjectSchema()
                val llmName = CustomMcpToolNaming.prefixedLlmToolName(profile, remote)
                val description = buildString {
                    append("第三方 MCP「${profile.displayName}」工具 $remote。")
                    append("仅返回检索/分析数据，不会操控家中设备。")
                }
                defs += LlmToolDefinition(name = llmName, description = description, inputSchema = schema)
            }
        }
        return defs
    }

    fun schemaKey(profileId: String, remoteTool: String): String = "$profileId::$remoteTool"

    private fun defaultObjectSchema(): JsonObject = kotlinx.serialization.json.buildJsonObject {
        put("type", "object")
        put("properties", kotlinx.serialization.json.buildJsonObject {})
    }

    fun mergeToolSchemasFromDiscovery(
        existing: Map<String, JsonObject>,
        profile: CustomMcpServerProfile,
        tools: List<mcp.McpTool>,
    ): Map<String, JsonObject> {
        val out = existing.toMutableMap()
        for (tool in tools) {
            val key = schemaKey(profile.id, tool.name)
            out[key] = tool.inputSchema.takeIf { it.isNotEmpty() } ?: defaultObjectSchema()
        }
        return out
    }

    fun truncateForModel(
        homeTools: List<LlmToolDefinition>,
        customTools: List<LlmToolDefinition>,
    ): Pair<List<LlmToolDefinition>, String?> {
        val merged = homeTools + customTools
        if (merged.size <= CustomMcpLimits.MAX_TOTAL_LLM_TOOLS) return merged to null
        val allowedCustom = (CustomMcpLimits.MAX_TOTAL_LLM_TOOLS - homeTools.size).coerceAtLeast(0)
        val trimmedCustom = customTools.take(allowedCustom)
        val note = if (customTools.size > allowedCustom) {
            "已启用第三方 MCP 工具 ${customTools.size} 个，超过上限，仅注入前 $allowedCustom 个。"
        } else {
            "工具总数超过 ${CustomMcpLimits.MAX_TOTAL_LLM_TOOLS}，已按上限裁剪。"
        }
        return (homeTools + trimmedCustom) to note
    }
}

fun mcpToolToDiscovered(tool: mcp.McpTool): CustomMcpDiscoveredTool =
    CustomMcpDiscoveredTool(name = tool.name, description = tool.description)