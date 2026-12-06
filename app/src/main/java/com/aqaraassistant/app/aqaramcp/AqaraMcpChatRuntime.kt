package com.aqaraassistant.app.aqaramcp

import com.aqaraassistant.app.custommcp.CustomMcpRuntime
import com.aqaraassistant.app.model.TextModelProtocol
import com.aqaraassistant.app.security.ProviderSecretStore
import com.aqaraassistant.llm.LlmToolDefinition
import host.ToolId
import host.ToolResult
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import mcp.AqaraMcp
import mcp.McpAuthorization
import mcp.McpCredentialProvider
import mcp.McpDiscoveryException
import mcp.McpResource
import mcp.McpRuntime
import mcp.McpServerConfig
import mcp.McpSession
import mcp.McpTool
import mcp.SdkMcpSessionFactory

/**
 * Per–ViewModel Aqara MCP bridge for LLM tool calls. Discovers tools/list on demand and caches until refresh.
 */
class AqaraMcpChatRuntime {
    private var registered = false
    private var runtime: McpRuntime? = null
    private var cachedTools: List<McpTool> = emptyList()
    private var cachedResources: List<McpResource> = emptyList()
    private var sessionConfig: McpServerConfig? = null

    suspend fun loadLlmToolDefinitions(
        secrets: ProviderSecretStore,
        protocol: TextModelProtocol,
        forceRefresh: Boolean = false,
    ): List<LlmToolDefinition> {
        if (!ensureRuntime(secrets, forceRefresh)) return emptyList()
        return AqaraMcpLlmBridge.toLlmDefinitions(
            discovered = cachedTools,
            protocol = protocol,
            includeResourceTools = cachedResources.isNotEmpty(),
        )
    }

    fun lastDiscoveredToolNames(): List<String> = cachedTools.map { it.name }.sorted()

    suspend fun invokeTool(
        secrets: ProviderSecretStore,
        remoteToolName: String,
        arguments: JsonObject,
    ): String {
        if (!ensureRuntime(secrets, forceRefresh = false)) {
            return "未配置或未验证 Aqara MCP Token，无法调用官方工具。"
        }
        val runtime = runtime ?: return "Aqara MCP 会话不可用。"
        val id = ToolId(AqaraMcp.serverId, remoteToolName)
        val payload = Json.encodeToString(JsonObject.serializer(), arguments)
        return when (val result = runtime.invoke(id, payload)) {
            is ToolResult.Success -> formatMcpSuccess(remoteToolName, result.contentJson)
            is ToolResult.Failure -> {
                val base = "Aqara · $remoteToolName：${result.message}"
                if (LlmDeviceControlPolicy.isDeviceWriteTool(AqaraMcpToolNaming.llmToolName(remoteToolName))) {
                    "【设备控制未确认成功】$base"
                } else {
                    base
                }
            }
        }
    }

    suspend fun listResourcesForLlm(secrets: ProviderSecretStore): String {
        if (!ensureRuntime(secrets, forceRefresh = false)) return "Aqara MCP 未连接。"
        if (cachedResources.isEmpty()) return "当前 Aqara MCP 未暴露 resources。"
        return cachedResources.joinToString("\n") { resource ->
            "${resource.uri} · ${resource.name.ifBlank { resource.uri }} · ${resource.description.take(120)}"
        }
    }

    suspend fun readResourceForLlm(secrets: ProviderSecretStore, uri: String): String {
        if (!ensureRuntime(secrets, forceRefresh = false)) return "Aqara MCP 未连接。"
        val session = openSession(secrets) ?: return "无法打开 MCP 会话。"
        return try {
            session.readResource(uri)?.text?.let { truncateWithNote(it) }
                ?: "未能读取 resource。"
        } finally {
            closeSession(session)
        }
    }

    suspend fun refresh(secrets: ProviderSecretStore) {
        ensureRuntime(secrets, forceRefresh = true)
    }

    suspend fun shutdown() {
        val current = runtime
        runtime = null
        cachedTools = emptyList()
        cachedResources = emptyList()
        if (current != null) {
            runCatching { current.unregister(AqaraMcp.serverId) }
        }
        registered = false
    }

    private suspend fun ensureRuntime(secrets: ProviderSecretStore, forceRefresh: Boolean): Boolean {
        val stored = secrets.load("aqara")
        val token = (stored as? ProviderSecretStore.ReadResult.Available)?.value?.takeIf { it.isNotBlank() }
            ?: return false
        if (!forceRefresh && cachedTools.isNotEmpty() && runtime != null) return true

        val config = AqaraMcp.config()
        sessionConfig = config
        val newRuntime = McpRuntime(
            factory = SdkMcpSessionFactory(receiveServerEvents = false),
            credentials = McpCredentialProvider { id ->
                if (id == AqaraMcp.serverId) token else null
            },
            authorization = AqaraMcpLlmAuthorization,
        )
        return try {
            newRuntime.register(config)
            val descriptors = newRuntime.discoverServer(AqaraMcp.serverId)
            cachedTools = descriptors.map { descriptor ->
                val schema = runCatching {
                    Json.parseToJsonElement(descriptor.inputSchemaJson) as? JsonObject
                }.getOrNull() ?: JsonObject(emptyMap())
                McpTool(descriptor.id.name, descriptor.description, schema)
            }
            val session = openSession(secrets)
            cachedResources = if (session != null) {
                try {
                    listAllResources(session)
                } finally {
                    closeSession(session)
                }
            } else {
                emptyList()
            }
            runtime?.let { runCatching { it.unregister(AqaraMcp.serverId) } }
            runtime = newRuntime
            registered = true
            true
        } catch (_: McpDiscoveryException) {
            runCatching { newRuntime.unregister(AqaraMcp.serverId) }
            false
        } catch (_: Exception) {
            runCatching { newRuntime.unregister(AqaraMcp.serverId) }
            false
        }
    }

    private suspend fun openSession(secrets: ProviderSecretStore): McpSession? {
        val config = sessionConfig ?: AqaraMcp.config()
        val stored = secrets.load("aqara")
        val token = (stored as? ProviderSecretStore.ReadResult.Available)?.value ?: return null
        return runCatching {
            SdkMcpSessionFactory(receiveServerEvents = false).connect(config, token)
        }.getOrNull()
    }

    private suspend fun closeSession(session: McpSession) {
        runCatching { session.close() }
    }

    private suspend fun listAllResources(session: McpSession): List<McpResource> {
        val items = mutableListOf<McpResource>()
        var cursor: String? = null
        repeat(12) {
            val page = session.listResources(cursor)
            items += page.resources
            cursor = page.nextCursor ?: return items
        }
        return items
    }

    private fun formatMcpSuccess(toolName: String, rawJson: String): String {
        val (_, message) = LlmDeviceControlPolicy.classifyMcpJson(rawJson, "Aqara", toolName)
        return truncateWithNote(message)
    }

    private fun truncateWithNote(text: String): String {
        return if (text.length <= 9_000) {
            text
        } else {
            text.take(9_000) + "\n…（结果已截断，共 ${text.length} 字）"
        }
    }
}

/** Chat-time policy: allow read/inquiry/log/history without extra confirmation; writes when user configured Aqara. */
object AqaraMcpLlmAuthorization : McpAuthorization {
    private val readSuffixes = listOf(
        "_inquiry", "_history_inquiry", "log_inquiry", "base_inquiry",
    )
    private val writeTools = setOf(
        "device_status_control",
        "fuzzy_device_batch_control",
        "scene_run",
        "automation_enable_disable",
        "switch_home",
        "device_firmware_upgrade",
    )

    override fun permits(id: ToolId, arguments: JsonObject): Boolean {
        if (id.serverId != AqaraMcp.serverId) return false
        val name = id.name
        if (name.endsWith("_inquiry") || name.contains("history") || name.contains("log")) return true
        if (readSuffixes.any { name.endsWith(it) }) return true
        if (name in writeTools) return true
        return name !in setOf("device_firmware_upgrade") || arguments.isNotEmpty()
    }
}