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
import io.modelcontextprotocol.kotlin.sdk.types.ListPromptsRequest
import io.modelcontextprotocol.kotlin.sdk.types.ListResourcesRequest
import io.modelcontextprotocol.kotlin.sdk.types.ListToolsRequest
import io.modelcontextprotocol.kotlin.sdk.types.PaginatedRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.ReadResourceRequest
import io.modelcontextprotocol.kotlin.sdk.types.ReadResourceRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.ReadResourceResult
import io.modelcontextprotocol.kotlin.sdk.types.TextResourceContents
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * One SDK client and one HTTP engine per registered service.
 * Never attach an HTTP body logger or an SLF4J binding at debug/trace level.
 */
class SdkMcpSessionFactory internal constructor(
    private val makeHttp: () -> HttpClient,
) : McpSessionFactory {
    constructor() : this(true)

    /** Keep the optional inbound stream enabled for general MCP, but allow a POST-only probe. */
    constructor(receiveServerEvents: Boolean) : this({
        HttpClient(OkHttp) {
            followRedirects = false
            install(SSE)
            engine {
                config {
                    followRedirects(false)
                    followSslRedirects(false)
                    retryOnConnectionFailure(false)
                    if (!receiveServerEvents) addInterceptor(DisableStandaloneMcpStream)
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

        override suspend fun listResources(cursor: String?): McpResourcePage {
            val result = client.listResources(ListResourcesRequest(cursor?.let { PaginatedRequestParams(cursor = it) }))
            return McpResourcePage(
                resources = result.resources.map { resource ->
                    McpResource(
                        uri = resource.uri,
                        name = resource.name,
                        description = resource.description.orEmpty(),
                        mimeType = resource.mimeType,
                    )
                },
                nextCursor = result.nextCursor,
            )
        }

        override suspend fun readResource(uri: String): McpResourceReply? {
            if (uri.isBlank() || uri.length > 2_048) return null
            val result = client.readResource(ReadResourceRequest(ReadResourceRequestParams(uri)))
            val texts = result.contents.mapNotNull { block ->
                (block as? TextResourceContents)?.text?.takeIf { it.isNotBlank() }
            }
            val text = texts.joinToString("\n").ifBlank {
                Json.encodeToJsonElement(ReadResourceResult.serializer(), result).toString()
            }
            return McpResourceReply(uri, text.take(12_000))
        }

        override suspend fun listPrompts(cursor: String?): McpPromptPage {
            val result = client.listPrompts(ListPromptsRequest(cursor?.let { PaginatedRequestParams(cursor = it) }))
            return McpPromptPage(
                prompts = result.prompts.map { prompt ->
                    McpPrompt(name = prompt.name, description = prompt.description.orEmpty())
                },
                nextCursor = result.nextCursor,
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

/** GET is optional in Streamable HTTP. POST JSON (and POST SSE responses) still use the SDK. */
internal object DisableStandaloneMcpStream : okhttp3.Interceptor {
    override fun intercept(chain: okhttp3.Interceptor.Chain): Response {
        val request = chain.request()
        if (request.method != "GET") return chain.proceed(request)
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(405)
            .message("Optional standalone MCP stream is disabled for this probe")
            .body(ByteArray(0).toResponseBody())
            .build()
    }
}
