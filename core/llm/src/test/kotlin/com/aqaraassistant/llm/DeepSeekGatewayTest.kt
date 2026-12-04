package com.aqaraassistant.llm

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.content.OutgoingContent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class DeepSeekGatewayTest {
    private val request = LlmRequest(
        model = "deepseek-flash",
        messages = listOf(LlmMessage.User("Synthetic request")),
        tools = listOf(LlmToolDefinition("preview_scene", "Preview only", buildJsonObject {
            put("type", "object")
        })),
    )

    @Test
    fun streamsTextAndOnlyThenEmitsCompleteToolProposal() = runTest {
        val stream = """
            : keepalive

            data: {"choices":[{"index":0,"delta":{"content":"Preview ","reasoning_content":"omitted"}}]}

            data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"preview_scene","arguments":"{\"room\":"}}]}}]}

            data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\"demo\"}"}}]},"finish_reason":"tool_calls"}]}

            data: {"choices":[],"usage":{"total_tokens":10}}

            data: [DONE]

        """.trimIndent() + "\n\n"
        val engine = MockEngine { outgoing ->
            assertEquals("https://api.deepseek.com/chat/completions", outgoing.url.toString())
            assertEquals("Bearer synthetic-key", outgoing.headers[HttpHeaders.Authorization])
            val body = (outgoing.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
            val json = Json.parseToJsonElement(body).jsonObject
            assertEquals("deepseek-flash", json.getValue("model").jsonPrimitive.content)
            assertTrue(json.getValue("stream").jsonPrimitive.boolean)
            assertEquals("disabled", json.getValue("thinking").jsonObject.getValue("type").jsonPrimitive.content)
            assertEquals("preview_scene", json.getValue("tools").jsonArray[0].jsonObject
                .getValue("function").jsonObject.getValue("name").jsonPrimitive.content)
            assertFalse(body.contains("synthetic-key"))
            respond(stream, headers = sseHeaders)
        }
        withGateway(engine) { gateway ->
            assertEquals(
                listOf(
                    LlmEvent.TextDelta("Preview "),
                    LlmEvent.ToolProposed(LlmToolProposal("call_1", "preview_scene",
                        buildJsonObject { put("room", "demo") })),
                    LlmEvent.Finished(LlmFinishReason.TOOL_CALLS),
                ),
                gateway.stream(request).toList(),
            )
        }
    }

    @Test
    fun sendsAuthorizedToolResultAsNextTurnAndHandlesMultilineSse() = runTest {
        val earlier = LlmToolProposal("call_1", "preview_scene", buildJsonObject { put("room", "demo") })
        val continuation = request.copy(messages = request.messages + listOf(
            LlmMessage.Assistant(null, listOf(earlier)),
            LlmMessage.ToolResult("call_1", "Synthetic authorized result"),
        ))
        val engine = MockEngine { outgoing ->
            val body = (outgoing.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
            val messages = Json.parseToJsonElement(body).jsonObject.getValue("messages").jsonArray
            val assistant = messages[1].jsonObject
            assertEquals(JsonNull, assistant["content"])
            val call = assistant.getValue("tool_calls").jsonArray[0].jsonObject
            assertEquals("call_1", call.getValue("id").jsonPrimitive.content)
            val result = messages[2].jsonObject
            assertEquals("tool", result.getValue("role").jsonPrimitive.content)
            assertEquals("call_1", result.getValue("tool_call_id").jsonPrimitive.content)
            respond(
                "data: {\"choices\":[\n" +
                    "data: {\"index\":0,\"delta\":{\"content\":\"Ready\"},\"finish_reason\":\"stop\"}]}\n\n" +
                    "data: [DONE]\n\n",
                headers = sseHeaders,
            )
        }
        withGateway(engine) { gateway ->
            assertEquals(
                listOf(LlmEvent.TextDelta("Ready"), LlmEvent.Finished(LlmFinishReason.STOP)),
                gateway.stream(continuation).toList(),
            )
        }
    }

    @Test
    fun redirectsAreRejectedAndErrorBodyDoesNotLeak() = runTest {
        var calls = 0
        val engine = MockEngine {
            calls++
            respond("synthetic-private-body", HttpStatusCode.TemporaryRedirect, headersOf(
                HttpHeaders.Location, "https://other.example/collect"
            ))
        }
        withGateway(engine) { gateway ->
            val exception = assertFailsWith<LlmException> { gateway.stream(request).toList() }
            assertEquals(307, exception.httpStatus)
            assertEquals(LlmFailure.HTTP_ERROR, exception.failure)
            assertFalse(exception.message.orEmpty().contains("synthetic-private-body"))
            assertNull(exception.cause)
            assertEquals(1, calls)
        }
    }

    @Test
    fun incompleteOrUnregisteredToolIsNeverProposed() = runTest {
        val undisclosed = """
            data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"not_declared","arguments":"{}"}}]},"finish_reason":"tool_calls"}]}

        """.trimIndent() + "\n\n"
        for (stream in listOf(undisclosed, undisclosed + "data: [DONE]\n\n")) {
            val engine = MockEngine { respond(stream, headers = sseHeaders) }
            withGateway(engine) { gateway ->
                val observed = mutableListOf<LlmEvent>()
                val exception = assertFailsWith<LlmException> { gateway.stream(request).toList(observed) }
                assertEquals(LlmFailure.INVALID_STREAM, exception.failure)
                assertTrue(observed.isEmpty())
            }
        }
    }

    @Test
    fun overlargeAndDeepLinesRejected() = runTest {
        val cases = listOf(
            "data: " + "x".repeat(70_000) + "\n\n",
            "data: {\"a\":" + "[".repeat(60) + "0" + "]".repeat(60) + "}\n\n"
        )
        for (stream in cases) {
            val engine = MockEngine { respond(stream, headers = sseHeaders) }
            withGateway(engine) { gateway ->
                val exception = assertFailsWith<LlmException> { gateway.stream(request).toList() }
                assertEquals(LlmFailure.INVALID_STREAM, exception.failure)
            }
        }
    }

    @Test
    fun collectorCancellationAbortsInFlightRequest() = runTest {
        val entered = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val engine = MockEngine {
            entered.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }
        withGateway(engine) { gateway ->
            val job = launch { gateway.stream(request).toList() }
            entered.await()
            job.cancelAndJoin()
            cancelled.await()
            assertTrue(job.isCancelled)
        }
    }

    @Test
    fun missingKeyDoesNotReachTheNetwork() = runTest {
        val engine = MockEngine { error("No request expected") }
        try {
            DeepSeekGateway({ null }, engine).use { gateway ->
                val exception = assertFailsWith<LlmException> { gateway.stream(request).toList() }
                assertEquals(LlmFailure.CREDENTIAL_UNAVAILABLE, exception.failure)
                assertTrue(engine.requestHistory.isEmpty())
            }
        } finally {
            engine.close()
        }
    }

    private suspend fun withGateway(engine: MockEngine, block: suspend (DeepSeekGateway) -> Unit) {
        try {
            DeepSeekGateway({ "synthetic-key" }, engine).use { block(it) }
        } finally {
            engine.close()
        }
    }

    private val sseHeaders = headersOf(HttpHeaders.ContentType, "text/event-stream; charset=utf-8")
}
