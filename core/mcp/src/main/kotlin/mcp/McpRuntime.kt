package mcp

import host.ToolDescriptor
import host.ToolId
import host.ToolProvider
import host.ToolResult
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

private val serverName = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")
private val toolName = Regex("[A-Za-z0-9._-]{1,128}")

data class McpServerConfig(val serverId: String, val endpoint: URI) {
    init {
        require(serverName.matches(serverId)) { "Invalid server identifier" }
        require(endpoint.scheme.equals("https", ignoreCase = true) && endpoint.host != null &&
            endpoint.rawUserInfo == null && endpoint.rawFragment == null && endpoint.rawQuery == null &&
            (endpoint.port == -1 || endpoint.port in 1..65535)) { "Invalid MCP HTTPS endpoint" }
    }

    override fun toString(): String = "McpServerConfig(serverId=$serverId)"
}

fun interface McpCredentialProvider {
    suspend fun bearerToken(serverId: String): String?
}

fun interface McpSessionFactory {
    // The factory is responsible for cleaning up if it fails before publishing a session.
    suspend fun connect(config: McpServerConfig, bearerToken: String?): McpSession
}

interface McpSession {
    suspend fun listTools(cursor: String?): McpToolPage
    suspend fun callTool(name: String, arguments: JsonObject): McpToolReply
    suspend fun listResources(cursor: String?): McpResourcePage = McpResourcePage(emptyList(), null)
    suspend fun readResource(uri: String): McpResourceReply? = null
    suspend fun listPrompts(cursor: String?): McpPromptPage = McpPromptPage(emptyList(), null)
    suspend fun close()
}

data class McpTool(val name: String, val description: String, val inputSchema: JsonObject)
data class McpResource(val uri: String, val name: String, val description: String, val mimeType: String?)
data class McpResourcePage(val resources: List<McpResource>, val nextCursor: String? = null)
data class McpResourceReply(val uri: String, val text: String)
data class McpPrompt(val name: String, val description: String)
data class McpPromptPage(val prompts: List<McpPrompt>, val nextCursor: String? = null)
data class McpToolPage(val tools: List<McpTool>, val nextCursor: String? = null)
data class McpToolReply(val content: JsonElement, val isError: Boolean = false)

fun interface McpAuthorization {
    /** Trusted local policy. Never infer permission from server-supplied descriptions or annotations. */
    fun permits(id: ToolId, arguments: JsonObject): Boolean
}

data class McpAuditEvent(val serverId: String, val operation: String, val outcome: String)
class McpDiscoveryException(val failureCode: String) : IllegalStateException("MCP discovery failed: $failureCode")

/**
 * Session state and discovery cache are independent per service. A tool success is a protocol
 * reply, not physical device verification. Calls are never retried after attempted transmission.
 */
class McpRuntime(
    private val factory: McpSessionFactory,
    private val credentials: McpCredentialProvider = McpCredentialProvider { null },
    private val authorization: McpAuthorization = McpAuthorization { _, _ -> false },
    private val audit: (McpAuditEvent) -> Unit = {},
    private val timeoutMillis: Long = 15_000,
    private val maxPages: Int = 20,
    private val maxTools: Int = 1_000,
) : ToolProvider {
    init {
        require(timeoutMillis > 0 && maxPages > 0 && maxTools > 0)
    }

    private class Entry(val config: McpServerConfig) {
        val mutex = Mutex()
        @Volatile var enabled = true
        var session: McpSession? = null
        var tools: Map<String, ToolDescriptor>? = null
    }

    private val registry = mutableMapOf<String, Entry>()

    @Synchronized
    fun register(config: McpServerConfig) {
        require(config.serverId !in registry) { "Server is already registered" }
        registry[config.serverId] = Entry(config)
    }

    suspend fun unregister(serverId: String): Boolean = withContext(NonCancellable) {
        val entry = synchronized(this@McpRuntime) {
            registry.remove(serverId)?.also { it.enabled = false }
        } ?: return@withContext false
        entry.mutex.withLock { invalidate(entry) }
        true
    }

    override suspend fun discover(): List<ToolDescriptor> =
        synchronized(this) { registry.keys.toList() }.sorted().flatMap { discoverServer(it) }

    suspend fun discoverServer(serverId: String): List<ToolDescriptor> {
        val entry = synchronized(this) { registry[serverId] } ?: throw McpDiscoveryException("unknown_server")
        return entry.mutex.withLock {
            if (!entry.enabled) throw McpDiscoveryException("unknown_server")
            val result = try {
                withTimeoutOrNull(timeoutMillis) {
                    listAll(entry, session(entry)).also { entry.tools = it }
                }
            } catch (_: CancellationException) {
                invalidate(entry)
                record(entry, "discover", "cancelled")
                throw CancellationException("MCP discovery cancelled")
            } catch (_: InvalidDiscovery) {
                invalidate(entry)
                record(entry, "discover", "invalid_discovery")
                throw McpDiscoveryException("invalid_discovery")
            } catch (_: Exception) {
                invalidate(entry)
                record(entry, "discover", "transport_failure")
                throw McpDiscoveryException("transport_failure")
            }
            if (result == null) {
                invalidate(entry)
                record(entry, "discover", "timeout")
                throw McpDiscoveryException("timeout")
            }
            record(entry, "discover", "success")
            result.values.toList()
        }
    }

    override suspend fun invoke(id: ToolId, argumentsJson: String): ToolResult {
        val entry = synchronized(this) { registry[id.serverId] } ?: return fail("unknown_server")
        if (!toolName.matches(id.name)) return fail("unknown_tool")
        if (argumentsJson.length > 1_000_000) return fail("invalid_arguments")
        val arguments = try {
            Json.parseToJsonElement(argumentsJson) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        } ?: return fail("invalid_arguments")

        return entry.mutex.withLock {
            if (!entry.enabled) return@withLock fail("unknown_server")
            currentCoroutineContext().ensureActive()
            val permitted = try {
                authorization.permits(id, arguments)
            } catch (_: CancellationException) {
                throw CancellationException("MCP authorization cancelled")
            } catch (_: Exception) {
                false
            }
            if (!permitted) {
                record(entry, "call", "not_authorized")
                return@withLock fail("not_authorized")
            }

            var attempted = false
            try {
                val result = withTimeoutOrNull(timeoutMillis) {
                    val session = session(entry)
                    val tools = entry.tools ?: listAll(entry, session).also { entry.tools = it }
                    if (id.name !in tools) {
                        fail("unknown_tool")
                    } else if (!entry.enabled) {
                        fail("unknown_server")
                    } else {
                        attempted = true
                        val reply = session.callTool(id.name, arguments)
                        if (reply.isError) fail("tool_error") else ToolResult.Success(reply.content.toString())
                    }
                }
                if (result == null) {
                    invalidate(entry)
                    val code = if (attempted) "outcome_unknown" else "timeout"
                    record(entry, "call", code)
                    fail(code)
                } else {
                    record(entry, "call", if (result is ToolResult.Failure) result.code else "success")
                    result
                }
            } catch (_: CancellationException) {
                invalidate(entry)
                record(entry, "call", if (attempted) "cancelled_outcome_unknown" else "cancelled")
                throw CancellationException("MCP tool call cancelled")
            } catch (_: InvalidDiscovery) {
                invalidate(entry)
                record(entry, "call", "invalid_discovery")
                fail("invalid_discovery")
            } catch (_: Exception) {
                invalidate(entry)
                val code = if (attempted) "outcome_unknown" else "transport_failure"
                record(entry, "call", code)
                fail(code)
            }
        }
    }

    private suspend fun session(entry: Entry): McpSession = entry.session ?: run {
        val token = credentials.bearerToken(entry.config.serverId)
        require(token == null || token.length in 1..8_192 && token.all { it in '!'..'~' }) { "Invalid MCP credential" }
        factory.connect(entry.config, token).also { entry.session = it }
    }

    private class InvalidDiscovery : Exception()

    private suspend fun listAll(entry: Entry, session: McpSession): Map<String, ToolDescriptor> {
        val tools = linkedMapOf<String, ToolDescriptor>()
        val usedCursors = mutableSetOf<String>()
        var cursor: String? = null
        repeat(maxPages) {
            val page = session.listTools(cursor)
            for (tool in page.tools) {
                if (!toolName.matches(tool.name) || tool.name in tools || tools.size >= maxTools) {
                    throw InvalidDiscovery()
                }
                tools[tool.name] = ToolDescriptor(
                    ToolId(entry.config.serverId, tool.name), tool.description, tool.inputSchema.toString()
                )
            }
            cursor = page.nextCursor ?: return tools
            if (!usedCursors.add(checkNotNull(cursor))) throw InvalidDiscovery()
        }
        throw InvalidDiscovery()
    }

    private suspend fun invalidate(entry: Entry) {
        val old = entry.session
        entry.session = null
        entry.tools = null
        if (old != null) withContext(NonCancellable) {
            try {
                withTimeoutOrNull(1_000) { old.close() }
            } catch (_: Exception) {
                // Do not expose upstream exceptions or let cleanup hide the original outcome.
            }
        }
    }

    private fun record(entry: Entry, operation: String, outcome: String) {
        try {
            audit(McpAuditEvent(entry.config.serverId, operation, outcome))
        } catch (_: Exception) {
            // Telemetry failures must not change tool results.
        }
    }

    private fun fail(code: String): ToolResult.Failure = ToolResult.Failure(
        code,
        when (code) {
            "unknown_server" -> "MCP server is not registered"
            "unknown_tool" -> "MCP tool was not discovered"
            "invalid_arguments" -> "MCP arguments must be a JSON object within the size limit"
            "not_authorized" -> "Local policy did not authorize the MCP call"
            "outcome_unknown" -> "The tool operation may have run; read its state before trying again"
            "timeout" -> "MCP operation timed out before the tool call"
            "tool_error" -> "The MCP server reported a tool error; check state before retrying a write"
            "invalid_discovery" -> "The MCP server returned an invalid tool list"
            else -> "MCP transport failed before the tool call"
        },
    )
}
