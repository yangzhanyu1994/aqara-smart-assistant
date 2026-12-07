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
        highRiskApproved: Boolean = false,
    ): String {
        if (!ensureRuntime(secrets, forceRefresh = false)) {
            return "未配置或未验证 Aqara MCP Token，无法调用官方工具。"
        }
        val risk = AqaraMcpLlmAuthorization.classifyToolName(remoteToolName)
        if (risk == McpToolRiskLevel.UNKNOWN_DENIED) {
            return "【已拒绝】未识别的工具「$remoteToolName」，默认安全策略禁止执行。"
        }
        val hasHighRiskArgs = LlmDeviceControlPolicy.containsHighRiskIndicator(arguments)
        if ((risk == McpToolRiskLevel.HIGH_RISK || hasHighRiskArgs) && !highRiskApproved) {
            return "【需要用户确认】高风险操作「$remoteToolName」未经显式授权，已拦截。"
        }
        val toolSchema = cachedTools.firstOrNull { it.name == remoteToolName }?.inputSchema
        if (toolSchema != null) {
            LlmToolSchemaSanitizer.validateArgumentsAgainstSchema(arguments, toolSchema)?.let { err ->
                return "【参数校验失败】Aqara · $remoteToolName：$err"
            }
        }
        val storedToken = (secrets.load("aqara") as? ProviderSecretStore.ReadResult.Available)?.value
            ?: return "未配置 Aqara MCP Token。"
        val execRuntime = if (highRiskApproved) {
            buildAuthorizedRuntime(storedToken, allowHighRiskOnce = remoteToolName)
        } else {
            runtime ?: return "Aqara MCP 会话不可用。"
        }
        val id = ToolId(AqaraMcp.serverId, remoteToolName)
        val payload = Json.encodeToString(JsonObject.serializer(), arguments)
        return try {
            when (val result = execRuntime.invoke(id, payload)) {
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
        } finally {
            if (highRiskApproved) {
                runCatching { execRuntime.unregister(AqaraMcp.serverId) }
            }
        }
    }

    suspend fun listResourcesForLlm(secrets: ProviderSecretStore): String {
        if (!ensureRuntime(secrets, forceRefresh = false)) return "Aqara MCP 未连接。"
        if (cachedResources.isEmpty()) return "当前 Aqara MCP 未暴露 resources。"
        val listing = cachedResources.joinToString("\n") { resource ->
            "${resource.uri} · ${LlmToolSchemaSanitizer.sanitizeToolDescription(resource.name.ifBlank { resource.uri }, 80)} · ${LlmToolSchemaSanitizer.sanitizeToolDescription(resource.description, 120)}"
        }
        return LlmDeviceControlPolicy.wrapUntrustedToolOutput("Aqara Resources", listing)
    }

    suspend fun readResourceForLlm(secrets: ProviderSecretStore, uri: String): String {
        if (!ensureRuntime(secrets, forceRefresh = false)) return "Aqara MCP 未连接。"
        if (cachedResources.none { it.uri == uri }) {
            return "【已拒绝】未在已发现的 Aqara resources 列表中找到 URI：$uri"
        }
        val session = openSession(secrets) ?: return "无法打开 MCP 会话。"
        return try {
            val text = session.readResource(uri)?.text?.let { truncateWithNote(it) }
                ?: return "未能读取 resource。"
            LlmDeviceControlPolicy.wrapUntrustedToolOutput("Aqara Resource:$uri", text)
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

    private suspend fun buildAuthorizedRuntime(token: String, allowHighRiskOnce: String): McpRuntime {
        val config = sessionConfig ?: AqaraMcp.config()
        val tempRuntime = McpRuntime(
            factory = SdkMcpSessionFactory(receiveServerEvents = false),
            credentials = McpCredentialProvider { id ->
                if (id == AqaraMcp.serverId) token else null
            },
            authorization = McpAuthorization { id, arguments ->
                id.serverId == AqaraMcp.serverId &&
                    (id.name == allowHighRiskOnce || AqaraMcpLlmAuthorization.permits(id, arguments))
            },
        )
        tempRuntime.register(config)
        return tempRuntime
    }

    private fun formatMcpSuccess(toolName: String, rawJson: String): String {
        val (failed, message) = LlmDeviceControlPolicy.classifyMcpJson(rawJson, "Aqara", toolName)
        val wrapped = LlmDeviceControlPolicy.wrapUntrustedToolOutput("Aqara:$toolName", truncateWithNote(message))
        return if (failed) "【设备控制未确认成功】$wrapped" else wrapped
    }

    private fun truncateWithNote(text: String): String {
        return if (text.length <= 9_000) {
            text
        } else {
            text.take(9_000) + "\n…（结果已截断，共 ${text.length} 字）"
        }
    }
}

/**
 * 严格默认拒绝的 Aqara MCP 工具授权策略：
 * - 仅精确放行已审定的 11 个只读工具与普通设备控制工具；
 * - 高风险工具（固件升级、切换家庭、门锁/安防）默认拒绝，必须经过显式确认通道；
 * - 任何未知或新增工具一律返回 false（默认拒绝）。
 */
object AqaraMcpLlmAuthorization : McpAuthorization {
    val READ_ONLY_TOOLS: Set<String> = setOf(
        "all_homes_inquiry",
        "position_base_inquiry",
        "device_base_inquiry",
        "device_status_inquiry",
        "device_log_inquiry",
        "device_firmware_inquiry",
        "scene_base_inquiry",
        "scene_execution_history_inquiry",
        "automation_base_inquiry",
        "automation_execution_history_inquiry",
        "shortcut_base_inquiry",
    )

    val STANDARD_WRITE_TOOLS: Set<String> = setOf(
        "device_status_control",
        "fuzzy_device_batch_control",
        "scene_run",
        "automation_enable_disable",
    )

    val HIGH_RISK_TOOLS: Set<String> = setOf(
        "switch_home",
        "device_firmware_upgrade",
    )

    fun classifyToolName(remoteToolName: String): McpToolRiskLevel = when (remoteToolName) {
        in READ_ONLY_TOOLS -> McpToolRiskLevel.READ_ONLY
        in STANDARD_WRITE_TOOLS -> McpToolRiskLevel.STANDARD_WRITE
        in HIGH_RISK_TOOLS -> McpToolRiskLevel.HIGH_RISK
        else -> McpToolRiskLevel.UNKNOWN_DENIED
    }

    override fun permits(id: ToolId, arguments: JsonObject): Boolean {
        if (id.serverId != AqaraMcp.serverId) return false
        return when (classifyToolName(id.name)) {
            McpToolRiskLevel.READ_ONLY -> true
            McpToolRiskLevel.STANDARD_WRITE -> !LlmDeviceControlPolicy.containsHighRiskIndicator(arguments)
            McpToolRiskLevel.HIGH_RISK, McpToolRiskLevel.UNKNOWN_DENIED -> false
        }
    }
}