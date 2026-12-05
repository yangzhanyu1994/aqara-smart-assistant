package com.aqaraassistant.llm

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import io.ktor.http.content.OutgoingContent
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class OpenAiCompatibleGatewayTest {
    private val request = LlmRequest(
        model = "custom-model",
        messages = listOf(LlmMessage.User("Hello")),
    )

    @Test
    fun postsToCustomCompletionsUrlWithoutDeepSeekThinking() = runTest {
        val url = "https://proxy.example/v1/chat/completions"
        val engine = MockEngine { outgoing ->
            assertEquals(url, outgoing.url.toString())
            val body = (outgoing.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
            val json = Json.parseToJsonElement(body).jsonObject
            assertFalse("thinking" in json)
            assertEquals("custom-model", json.getValue("model").jsonPrimitive.content)
            respond(
                "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Hi\"},\"finish_reason\":\"stop\"}]}\n\n" +
                    "data: [DONE]\n\n",
                headers = sseHeaders,
            )
        }
        try {
            OpenAiCompatibleGateway(url, { "synthetic-key" }, engine).use { gateway ->
                assertEquals(
                    listOf(LlmEvent.TextDelta("Hi"), LlmEvent.Finished(LlmFinishReason.STOP)),
                    gateway.stream(request).toList(),
                )
            }
        } finally {
            engine.close()
        }
    }

    private val sseHeaders = headersOf(HttpHeaders.ContentType, "text/event-stream; charset=utf-8")
}