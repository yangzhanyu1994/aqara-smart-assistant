package com.aqaraassistant.voice

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okio.Buffer

class DoubaoStreamingTtsTest {
    @Test
    fun sendsOnlyDocumentedFieldsAndDeliversAudioBeforeServerFinishes() = runTest {
        val finish = CompletableDeferred<Unit>()
        val firstFrame = CompletableDeferred<ByteArray>()
        var attempts = 0
        var keyReads = 0
        val frames = mutableListOf<AudioFrame>()
        val submitted = "你好，\"灯\"。"
        val tts = adapter(keys = DoubaoTtsApiKeyProvider { keyReads++; "synthetic-key" }) { request, consume ->
            attempts++
            assertEquals(DoubaoStreamingTts.OFFICIAL_ENDPOINT, request.url.toString())
            assertEquals("POST", request.method)
            assertEquals("synthetic-key", request.header("X-Api-Key"))
            assertEquals("seed-tts-2.0", request.header("X-Api-Resource-Id"))
            assertEquals("text/event-stream", request.header("Accept"))
            UUID.fromString(request.header("X-Api-Request-Id"))
            assertNull(request.header("X-Control-Require-Usage-Tokens-Return"))
            val body = requireNotNull(request.body)
            assertTrue(body.isOneShot())
            val buffer = Buffer().apply { body.writeTo(this) }
            val json = Json.parseToJsonElement(buffer.readUtf8()).jsonObject
            assertEquals(setOf("req_params"), json.keys)
            val params = json.getValue("req_params").jsonObject
            assertEquals(submitted, params.getValue("text").jsonPrimitive.content)
            assertEquals("synthetic-speaker", params.getValue("speaker").jsonPrimitive.content)
            val audio = params.getValue("audio_params").jsonObject
            assertEquals("pcm", audio.getValue("format").jsonPrimitive.content)
            assertEquals("24000", audio.getValue("sample_rate").jsonPrimitive.content)
            val lines = listOf(
                ": keep-alive", "", "event: 352", "data: {\"code\":0,", "data: \"data\":\"AQI=\"}", "",
                "event: 351", "data: {\"code\":0,\"data\":null}", "",
                "event: 352", "data: {\"code\":0,\"data\":\"AwQ=\"}", "",
                "event: 152", "data: {\"code\":20000000,\"data\":null}", "",
            ).iterator()
            var line = 0
            consume(200, "text/event-stream; charset=utf-8") {
                if (line++ == 6) finish.await()
                assertTrue(lines.hasNext(), "Must stop at synthesis terminal")
                lines.next()
            }
        }
        val output = tts.synthesize(submitted)
        assertEquals(0, keyReads)
        assertEquals(0, attempts)
        val collection = launch {
            output.collect {
                frames += it
                firstFrame.complete(it.bytes)
            }
        }
        assertContentEquals(byteArrayOf(1, 2), firstFrame.await())
        assertTrue(collection.isActive)
        finish.complete(Unit)
        collection.join()
        assertEquals(1, keyReads)
        assertEquals(1, attempts)
        assertEquals(2, frames.size)
        assertContentEquals(byteArrayOf(3, 4), frames[1].bytes)
    }

    @Test
    fun cancellationClosesActiveTransport() = runTest {
        val reading = CompletableDeferred<Unit>()
        var closed = false
        var attempts = 0
        val tts = adapter { _, consume ->
            attempts++
            try {
                consume(200, "text/event-stream") {
                    reading.complete(Unit)
                    awaitCancellation()
                }
            } finally {
                closed = true
            }
        }
        val collection = launch { tts.synthesize("测试").toList() }
        reading.await()
        collection.cancelAndJoin()
        assertTrue(collection.isCancelled)
        assertTrue(closed)
        assertEquals(1, attempts)
    }

    @Test
    fun timeoutClosesTransportWithoutRetry() = runTest {
        var closed = false
        var attempts = 0
        val tts = adapter(timeoutMs = 20) { _, consume ->
            attempts++
            try {
                consume(200, "text/event-stream") { awaitCancellation() }
            } finally {
                closed = true
            }
        }
        val failure = assertFailsWith<DoubaoTtsException> { tts.synthesize("测试").toList() }
        assertEquals(DoubaoTtsFailure.TIMEOUT, failure.reason)
        assertTrue(closed)
        assertEquals(1, attempts)
    }

    @Test
    fun rejectsAlternateOriginAndSkipsTransportWithoutInputOrCredentials() = runTest {
        var called = false
        val unwired = DoubaoSseTransport { _, _ -> called = true }
        val missing = DoubaoTtsApiKeyProvider { null }
        assertFailsWith<IllegalArgumentException> {
            DoubaoStreamingTts(DoubaoStreamingTts.OFFICIAL_ENDPOINT + "?other=1", "speaker", missing, unwired, 50)
        }
        val tts = adapter(keys = missing, post = unwired::post)
        assertEquals(DoubaoTtsFailure.MISSING_CREDENTIALS,
            assertFailsWith<DoubaoTtsException> { tts.synthesize("测试").toList() }.reason)
        assertEquals(DoubaoTtsFailure.INVALID_INPUT,
            assertFailsWith<DoubaoTtsException> { tts.synthesize("  ").toList() }.reason)
        assertFalse(called)
    }

    @Test
    fun failuresNeverExposeBodiesOrProviderErrors() = runTest {
        val redirect = adapter { _, consume ->
            consume(307, "text/plain") { error("Must not read redirect body") }
        }
        assertEquals(DoubaoTtsFailure.HTTP,
            assertFailsWith<DoubaoTtsException> { redirect.synthesize("测试").toList() }.reason)

        val transientFailure = adapter { _, _ -> error("sensitive transport detail") }
        val failure = assertFailsWith<DoubaoTtsException> { transientFailure.synthesize("测试").toList() }
        assertEquals(DoubaoTtsFailure.TRANSPORT, failure.reason)
        assertFalse(failure.toString().contains("sensitive"))
        assertNull(failure.cause)

        val rejected = adapter { _, consume ->
            val lines = listOf("event: 153", "data: {\"code\":55000000,\"message\":\"sensitive\"}", "").iterator()
            consume(200, "text/event-stream") { lines.next() }
        }
        val service = assertFailsWith<DoubaoTtsException> { rejected.synthesize("测试").toList() }
        assertEquals(DoubaoTtsFailure.SERVICE, service.reason)
        assertFalse(service.toString().contains("sensitive"))
    }

    @Test
    fun rejectsBadBase64AndTruncatedStream() = runTest {
        for (data in listOf("not base64!", "AQI=")) {
            val tts = adapter { _, consume ->
                val lines = listOf("event: 352", "data: {\"code\":0,\"data\":\"$data\"}", "").iterator()
                consume(200, "text/event-stream") { if (lines.hasNext()) lines.next() else null }
            }
            assertEquals(DoubaoTtsFailure.PROTOCOL,
                assertFailsWith<DoubaoTtsException> { tts.synthesize("测试").toList() }.reason)
        }
    }

    private fun adapter(
        keys: DoubaoTtsApiKeyProvider = DoubaoTtsApiKeyProvider { "synthetic-key" },
        timeoutMs: Long = 1_000,
        post: suspend (Request, suspend (Int, String, suspend () -> String?) -> Unit) -> Unit,
    ) = DoubaoStreamingTts(
        DoubaoStreamingTts.OFFICIAL_ENDPOINT,
        "synthetic-speaker",
        keys,
        DoubaoSseTransport { request, consume -> post(request, consume) },
        timeoutMs,
    )
}
