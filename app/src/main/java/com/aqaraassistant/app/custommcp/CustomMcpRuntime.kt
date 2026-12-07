package com.aqaraassistant.app.custommcp

import com.aqaraassistant.app.aqaramcp.LlmDeviceControlPolicy
import com.aqaraassistant.app.security.ProviderSecretStore
import host.ToolId
import host.ToolDescriptor
import host.ToolResult
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mcp.McpAuthorization
import mcp.McpCredentialProvider
import mcp.McpRuntime
import mcp.McpServerConfig
import mcp.McpToolPayloadInspector
import java.net.URI

object CustomMcpRuntime {

    suspend fun testConnection(
        profile: CustomMcpServerProfile,
        secrets: ProviderSecretStore,
    ): CustomMcpTestResult {
        val config = serverConfig(profile) ?: return CustomMcpTestResult(false, "URL 无效，须为 HTTPS。")
        val auth = resolveAuth(profile, secrets)
        if (profile.authType != CustomMcpAuthType.NONE && auth is RemoteMcpHttpAuth.None) {
            return CustomMcpTestResult(false, "请先保存认证凭据。")
        }
        val runtime = buildRuntime(profile, auth)
        try {
            runtime.register(config)
            val tools = runtime.discoverServer(profile.mcpServerId())
            val list = tools.map { CustomMcpDiscoveredTool(it.id.name, it.description) }
            return CustomMcpTestResult(
                success = true,
                message = "已连接，发现 ${list.size} 个工具。",
                tools = list,
            )
        } catch (failure: Exception) {
            return CustomMcpTestResult(false, CustomMcpConnectErrors.format(failure))
        } finally {
            runtime.unregister(profile.mcpServerId())
        }
    }

    suspend fun invokeTool(
        profile: CustomMcpServerProfile,
        secrets: ProviderSecretStore,
        remoteToolName: String,
        arguments: JsonObject,
    ): String {
        val config = serverConfig(profile) ?: return "MCP 配置无效。"
        val auth = resolveAuth(profile, secrets)
        val runtime = buildRuntime(profile, auth)
        try {
            runtime.register(config)
            val id = ToolId(profile.mcpServerId(), remoteToolName)
            val payload = Json.encodeToString(JsonObject.serializer(), arguments)
            return when (val result = runtime.invoke(id, payload)) {
                is ToolResult.Success -> {
                    val element = Json.parseToJsonElement(result.contentJson)
                    val isBusinessFailure = McpToolPayloadInspector.indicatesFailure(element)
                    val formatted = formatToolResult(profile.displayName, remoteToolName, element, isError = isBusinessFailure)
                    LlmDeviceControlPolicy.wrapUntrustedToolOutput("${profile.displayName}:$remoteToolName", formatted)
                }
                is ToolResult.Failure -> "${profile.displayName} · $remoteToolName：${result.message}"
            }
        } catch (_: Exception) {
            return "第三方 MCP「${profile.displayName}」调用失败。"
        } finally {
            runtime.unregister(profile.mcpServerId())
        }
    }

    suspend fun listToolSchemas(
        profile: CustomMcpServerProfile,
        secrets: ProviderSecretStore,
    ): List<mcp.McpTool> {
        val config = serverConfig(profile) ?: return emptyList()
        val auth = resolveAuth(profile, secrets)
        val runtime = buildRuntime(profile, auth)
        return try {
            runtime.register(config)
            runtime.discoverServer(profile.mcpServerId()).map { it.toMcpTool() }
        } catch (_: Exception) {
            emptyList()
        } finally {
            runtime.unregister(profile.mcpServerId())
        }
    }

    private fun buildRuntime(profile: CustomMcpServerProfile, auth: RemoteMcpHttpAuth): McpRuntime {
        val factory = RemoteMcpSessionFactory(auth, profile.transport)
        val credentials = McpCredentialProvider { _ -> null }
        val authorization = McpAuthorization { id, _ ->
            id.serverId == profile.mcpServerId() && profile.tools[id.name] == true
        }
        return McpRuntime(factory, credentials, authorization)
    }

    private suspend fun resolveAuth(
        profile: CustomMcpServerProfile,
        secrets: ProviderSecretStore,
    ): RemoteMcpHttpAuth {
        val stored = secrets.load(profile.secretStorageKey())
        val secret = (stored as? ProviderSecretStore.ReadResult.Available)?.value
        return when (profile.authType) {
            CustomMcpAuthType.NONE -> RemoteMcpHttpAuth.None
            CustomMcpAuthType.BEARER ->
                secret?.let { RemoteMcpHttpAuth.Bearer(it) } ?: RemoteMcpHttpAuth.None
            CustomMcpAuthType.CUSTOM_HEADER ->
                secret?.let { RemoteMcpHttpAuth.Header(profile.customHeaderName, it) } ?: RemoteMcpHttpAuth.None
        }
    }

    private fun serverConfig(profile: CustomMcpServerProfile): McpServerConfig? =
        runCatching { McpServerConfig(profile.mcpServerId(), URI.create(profile.endpointUrl)) }.getOrNull()

    fun formatToolResult(
        serviceName: String,
        toolName: String,
        content: JsonElement,
        isError: Boolean,
    ): String {
        val summary = extractTextSummary(content).take(900)
        return if (isError) {
            "$serviceName · $toolName：$summary"
        } else {
            summary.ifBlank { "$serviceName · $toolName 已完成。" }
        }
    }

    private fun extractTextSummary(content: JsonElement): String {
        val root = content.jsonObjectOrNull() ?: return content.toString().take(400)
        val contentArr = root["content"]?.jsonArrayOrNull()
        if (contentArr != null) {
            val texts = contentArr.mapNotNull { el ->
                val obj = el.jsonObjectOrNull() ?: return@mapNotNull null
                when (obj["type"]?.jsonPrimitive?.content) {
                    "text" -> obj["text"]?.jsonPrimitive?.content
                    else -> obj["text"]?.jsonPrimitive?.content
                }
            }
            if (texts.isNotEmpty()) return texts.joinToString("\n").trim()
        }
        return Json.encodeToString(JsonElement.serializer(), content).take(600)
    }
}

private fun ToolDescriptor.toMcpTool(): mcp.McpTool {
    val schema = runCatching {
        Json.parseToJsonElement(inputSchemaJson) as? JsonObject
    }.getOrNull() ?: JsonObject(emptyMap())
    return mcp.McpTool(id.name, description, schema)
}

private fun JsonElement.jsonObjectOrNull(): JsonObject? = this as? JsonObject
private fun JsonElement.jsonArrayOrNull() = this as? kotlinx.serialization.json.JsonArray