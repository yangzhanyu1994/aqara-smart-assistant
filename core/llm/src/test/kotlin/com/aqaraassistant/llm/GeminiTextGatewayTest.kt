package com.aqaraassistant.llm

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class GeminiTextGatewayTest {
    private val request = LlmRequest("gemini-test-fixture", listOf(LlmMessage.System("Local fixture rule"), LlmMessage.User("hi")))
    private val sse = headersOf(HttpHeaders.ContentType, "text/event-stream")

    @Test fun streamsTextAndOmitsThoughtsAndSendsKeyOnlyInHeader() = runTest {
        val engine = MockEngine { outgoing ->
            assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-test-fixture:streamGenerateContent?alt=sse",
                outgoing.url.toString())
            assertEquals("fake-key", outgoing.headers["x-goog-api-key"])
            val body = (outgoing.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
            assertContains(body, "systemInstruction")
            assertFalse("fake-key" in body)
            respond(
                "data: {\"candidates\":[{\"content\":{\"parts\":[{\"thought\":true,\"text\":\"hidden\"},{\"text\":\"hi \"}]}}]}\n\n" +
                "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"there\"}]},\"finishReason\":\"STOP\"}]}\n\n",
                headers = sse,
            )
        }
        GeminiTextGateway({ "fake-key" }, engine).use { gateway ->
            assertEquals(listOf(LlmEvent.TextDelta("hi "), LlmEvent.TextDelta("there"),
                LlmEvent.Finished(LlmFinishReason.STOP)), gateway.stream(request).toList())
        }
    }

    @Test fun rejectsFunctionOutputAndPrematureEof() = runTest {
        for (raw in listOf(
            """{"candidates":[{"content":{"parts":[{"functionCall":{"name":"fixture"}}]},"finishReason":"STOP"}]}""",
            """{"candidates":[{"content":{"parts":[{"text":"partial"}]}}]}""",
        )) {
            GeminiTextGateway({ "fake-key" }, MockEngine { respond("data: " + raw + "\n\n", headers = sse) }).use {
                assertEquals(LlmFailure.INVALID_STREAM,
                    assertFailsWith<LlmException> { it.stream(request).toList() }.failure)
            }
        }
    }

    @Test fun filteredRepliesDoNotEmitBlockedText() = runTest {
        val raw = """{"candidates":[{"content":{"parts":[{"text":"blocked-text"}]},"finishReason":"SAFETY"}]}"""
        GeminiTextGateway({ "fake-key" }, MockEngine { respond("data: " + raw + "\n\n", headers = sse) }).use {
            assertEquals(listOf(LlmEvent.Finished(LlmFinishReason.FILTERED)), it.stream(request).toList())
        }
    }

    @Test fun validationRejectsModelPathAndNoRedirectOrErrorLeak() = runTest {
        var requests = 0
        val engine = MockEngine {
            requests++
            respond("raw private error", HttpStatusCode.TemporaryRedirect, headersOf(HttpHeaders.Location, "https://invalid.example/"))
        }
        GeminiTextGateway({ "fake-key" }, engine).use { gateway ->
            assertEquals(LlmFailure.INVALID_REQUEST,
                assertFailsWith<LlmException> { gateway.stream(request.copy(model = "gemini-test/other")).toList() }.failure)
            val error = assertFailsWith<LlmException> { gateway.stream(request).toList() }
            assertEquals(307, error.httpStatus)
            assertFalse(error.toString().contains("raw private error"))
            assertEquals(1, requests)
        }
    }
}
