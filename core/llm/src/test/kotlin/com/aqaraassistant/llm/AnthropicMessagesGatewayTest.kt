package com.aqaraassistant.llm

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import io.ktor.http.content.OutgoingContent
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.*

class AnthropicMessagesGatewayTest {
  private val request = LlmRequest(
      model = "claude-test",
      messages = listOf(LlmMessage.User("Plan a scene")),
      tools = listOf(
          LlmToolDefinition("preview_scene", "Preview only", buildJsonObject { put("type", "object") }),
      ),
    )

    @Test
    fun streamsTextDeltaAndToolProposalFromMessagesApi() = runTest {
        val stream = """
            event: message_start
            data: {"type":"message_start","message":{"id":"msg_1","type":"message","role":"assistant","content":[]}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Scene "}}

            event: content_block_start
            data: {"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"toolu_1","name":"preview_scene","input":{}}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"room\":\""}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"demo\"}"}}

            event: message_delta
            data: {"type":"message_delta","delta":{"stop_reason":"tool_use"}}

            event: message_stop
            data: {"type":"message_stop"}

        """.trimIndent() + "\n"
        val engine = MockEngine { outgoing ->
            assertEquals(
                "https://api.anthropic.com/v1/messages",
                outgoing.url.toString(),
            )
            assertEquals("synthetic-key", outgoing.headers["x-api-key"])
            assertEquals(AnthropicMessagesGateway.ANTHROPIC_VERSION, outgoing.headers["anthropic-version"])
            val body = (outgoing.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
            assertFalse(body.contains("synthetic-key"))
            respond(stream, headers = sseHeaders)
        }
        try {
            AnthropicMessagesGateway("https://api.anthropic.com", { "synthetic-key" }, engine).use { gateway ->
                assertEquals(
                    listOf(
                        LlmEvent.TextDelta("Scene "),
                        LlmEvent.ToolProposed(
                            LlmToolProposal("toolu_1", "preview_scene", buildJsonObject { put("room", "demo") }),
                        ),
                        LlmEvent.Finished(LlmFinishReason.TOOL_CALLS),
                    ),
                    gateway.stream(request).toList(),
                )
            }
        } finally {
            engine.close()
        }
    }

    private val sseHeaders = headersOf(HttpHeaders.ContentType, "text/event-stream; charset=utf-8")
}