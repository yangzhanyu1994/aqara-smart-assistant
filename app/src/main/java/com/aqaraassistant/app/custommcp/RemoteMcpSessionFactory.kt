package com.aqaraassistant.app.custommcp

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import mcp.McpServerConfig
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import mcp.McpSession
import mcp.McpSessionFactory
import mcp.McpTool
import mcp.McpToolPage
import mcp.McpToolReply

/** Streamable HTTP MCP with bearer or custom header auth (mobile — no stdio). */
class RemoteMcpSessionFactory(
    private val auth: RemoteMcpHttpAuth = RemoteMcpHttpAuth.None,
) : McpSessionFactory {

    override suspend fun connect(config: McpServerConfig, bearerToken: String?): McpSession {
        val effective = when (auth) {
            RemoteMcpHttpAuth.None -> bearerToken?.let { RemoteMcpHttpAuth.Bearer(it) } ?: RemoteMcpHttpAuth.None
            else -> auth
        }
        require(effective.valid()) { "Invalid MCP authorization credential" }
        val http = HttpClient(OkHttp) {
            followRedirects = false
            install(SSE)
            engine {
                config {
                    followRedirects(false)
                    followSslRedirects(false)
                    retryOnConnectionFailure(false)
                    addInterceptor(OptionalMcpStreamGuard)
                }
            }
        }
        val client = Client(Implementation(name = "aqara-smart-assistant", version = "1.0.2"))
        try {
            val transport = StreamableHttpClientTransport(
                client = http,
                url = config.endpoint.toASCIIString(),
                requestBuilder = {
                    when (effective) {
                        RemoteMcpHttpAuth.None -> Unit
                        is RemoteMcpHttpAuth.Bearer -> bearerAuth(effective.token)
                        is RemoteMcpHttpAuth.Header -> header(effective.name, effective.value)
                    }
                },
            )
            client.connect(transport)
            return RemoteSdkMcpSession(client, http)
        } catch (failure: Exception) {
            closeSdk(client, http)
            throw failure
        }
    }

    private class RemoteSdkMcpSession(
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

sealed class RemoteMcpHttpAuth {
    data object None : RemoteMcpHttpAuth()
    data class Bearer(val token: String) : RemoteMcpHttpAuth()
    data class Header(val name: String, val value: String) : RemoteMcpHttpAuth()

    fun valid(): Boolean = when (this) {
        None -> true
        is Bearer -> token.isNotBlank() && token.all { it.code in 33..126 }
        is Header -> name.isNotBlank() && value.isNotBlank() && value.all { it.code in 33..126 }
    }
}

private object OptionalMcpStreamGuard : okhttp3.Interceptor {
    override fun intercept(chain: okhttp3.Interceptor.Chain): Response {
        val request = chain.request()
        if (request.method != "GET") return chain.proceed(request)
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(405)
            .message("Optional standalone MCP stream disabled")
            .body(ByteArray(0).toResponseBody())
            .build()
    }
}

private suspend fun closeSdk(client: Client, http: HttpClient): Unit = withContext(NonCancellable) {
    try {
        kotlinx.coroutines.withTimeoutOrNull(2_000) { client.close() }
    } catch (_: Exception) {
    } finally {
        http.close()
    }
}