package mcp

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.request.bearerAuth
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpClientTransport
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ListToolsRequest
import io.modelcontextprotocol.kotlin.sdk.types.PaginatedRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * One SDK client and one HTTP engine per registered service.
 * Never attach an HTTP body logger or an SLF4J binding at debug/trace level.
 */
class SdkMcpSessionFactory internal constructor(
    private val makeHttp: () -> HttpClient,
) : McpSessionFactory {
    constructor() : this({
        HttpClient(OkHttp) {
            followRedirects = false
            install(SSE)
            engine {
                config {
                    followRedirects(false)
                    followSslRedirects(false)
                    retryOnConnectionFailure(false)
                }
            }
        }
    })

    override suspend fun connect(config: McpServerConfig, bearerToken: String?): McpSession {
        require(bearerToken == null || (bearerToken.isNotBlank() && bearerToken.all { it.code in 33..126 })) {
            "Invalid MCP authorization credential"
        }
        val http = makeHttp()
        val client = Client(Implementation(name = "aqara-smart-assistant", version = "0.1.0"))
        try {
            val transport = StreamableHttpClientTransport(
                client = http,
                url = config.endpoint.toASCIIString(),
                requestBuilder = { bearerToken?.let { bearerAuth(it) } },
            )
            client.connect(transport)
            return SdkMcpSession(client, http)
        } catch (failure: Exception) {
            closeSdk(client, http)
            throw failure
        }
    }

    private class SdkMcpSession(
        private val client: Client,
        private val http: HttpClient,
    ) : McpSession {
        override suspend fun listTools(cursor: String?): McpToolPage {
            val result = client.listTools(ListToolsRequest(cursor?.let { PaginatedRequestParams(cursor = it) }))
            return McpToolPage(
                tools = result.tools.map { tool ->
                    val schema = Json.encodeToJsonElement(ToolSchema.serializer(), tool.inputSchema) as JsonObject
                    McpTool(tool.name, tool.description.orEmpty(), schema)
                },
                nextCursor = result.nextCursor,
            )
        }

        override suspend fun callTool(name: String, arguments: JsonObject): McpToolReply {
            val result = client.callTool(CallToolRequest(CallToolRequestParams(name, arguments)))
            return McpToolReply(
                content = Json.encodeToJsonElement(CallToolResult.serializer(), result),
                isError = result.isError == true,
            )
        }

        override suspend fun close() = closeSdk(client, http)
    }
}

private suspend fun closeSdk(client: Client, http: HttpClient): Unit = withContext(NonCancellable) {
    try {
        withTimeoutOrNull(2_000) { client.close() }
    } catch (_: Exception) {
        // Cleanup failures must not replace the original operation outcome or leak server details.
    } finally {
        http.close()
    }
    Unit
}
