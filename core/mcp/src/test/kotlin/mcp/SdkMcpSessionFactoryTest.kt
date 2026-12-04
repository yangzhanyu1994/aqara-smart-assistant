package mcp

import host.ToolId
import host.ToolResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.sse.SSE
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import java.net.URI
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SdkMcpSessionFactoryTest {
    @Test
    fun authenticatedStreamableHttpDiscoversAndCallsATool() = runBlocking {
        val methods = ConcurrentLinkedQueue<String>()
        val engine = MockEngine { request ->
            assertEquals("https://mcp.example.test/open/mcp", request.url.toString())
            assertEquals("Bearer fixture-token", request.headers[HttpHeaders.Authorization])
            if (request.method == HttpMethod.Get) {
                return@MockEngine respond("", HttpStatusCode.MethodNotAllowed)
            }
            assertEquals(HttpMethod.Post, request.method)
            val message = Json.parseToJsonElement(
                (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
            ).jsonObject
            val method = message.getValue("method").jsonPrimitive.content
            methods.add(method)
            if (method == "notifications/initialized") {
                return@MockEngine respond("", HttpStatusCode.Accepted)
            }
            val id = message.getValue("id")
            val result = when (method) {
                "initialize" -> {
                    val version = message.getValue("params").jsonObject.getValue("protocolVersion")
                    """{"protocolVersion":$version,"capabilities":{"tools":{}},"serverInfo":{"name":"fixture","version":"1.0"}}"""
                }
                "tools/list" -> """{"tools":[{"name":"get_state","inputSchema":{"type":"object"}}]}"""
                "tools/call" -> {
                    val params = message.getValue("params").jsonObject
                    assertEquals("get_state", params.getValue("name").jsonPrimitive.content)
                    assertEquals("fixture-device", params.getValue("arguments").jsonObject.getValue("device").jsonPrimitive.content)
                    """{"content":[{"type":"text","text":"fixture-state"}],"isError":false}"""
                }
                else -> error("Unexpected fixture method: $method")
            }
            respond(
                """{"jsonrpc":"2.0","id":$id,"result":$result}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }
        val factory = SdkMcpSessionFactory { HttpClient(engine) { install(SSE) } }
        val runtime = McpRuntime(
            factory = factory,
            credentials = McpCredentialProvider { "fixture-token" },
            authorization = McpAuthorization { id, _ -> id == ToolId("fixture", "get_state") },
        )
        val config = McpServerConfig("fixture", URI.create("https://mcp.example.test/open/mcp"))
        try {
            runtime.register(config)
            val tool = runtime.discoverServer("fixture").single()
            assertEquals(ToolId("fixture", "get_state"), tool.id)
            assertEquals("object", Json.parseToJsonElement(tool.inputSchemaJson).jsonObject.getValue("type").jsonPrimitive.content)
            val result = assertIs<ToolResult.Success>(runtime.invoke(tool.id, """{"device":"fixture-device"}"""))
            assertTrue("fixture-state" in result.contentJson)
            assertEquals(listOf("initialize", "notifications/initialized", "tools/list", "tools/call"), methods.toList())
        } finally {
            runtime.unregister("fixture")
        }
    }
}
