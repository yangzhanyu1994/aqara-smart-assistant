package com.aqaraassistant.voice

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

class ModelBestRealtimeSttTest {

    @Test
    fun transcribeBuffersPreReadyAudioAndDisablesTtsOutput(): Unit = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val received = Channel<JsonObject>(Channel.UNLIMITED)
            var sentDone = false
            server.enqueue(
                MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send("""{"type":"session.queue_done"}""")
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val obj = Json.parseToJsonElement(text).jsonObject
                        received.trySend(obj)
                        when (obj["type"]?.jsonPrimitive?.content) {
                            "session.init" -> webSocket.send("""{"type":"session.created"}""")
                            "input.append" -> if (!sentDone) {
                                sentDone = true
                                webSocket.send("""{"type":"response.output_text.delta","text":"打开"}""")
                                webSocket.send("""{"type":"response.output_text.delta","text":"客厅灯"}""")
                                webSocket.send("""{"type":"response.done","full_text":"打开客厅灯"}""")
                            }
                            "session.close" -> {
                                webSocket.send("""{"type":"session.closed","reason":"client_closed"}""")
                                webSocket.close(1000, "done")
                            }
                        }
                    }
                }),
            )

            val wsUrl = server.url("/v1/realtime").toString().replaceFirst("http://", "ws://")
            val stt = ModelBestRealtimeStt(
                client = clientForMock(wsUrl),
                modelResolver = { "MiniCPM-o-4.5-Realtime" },
                postInputSilenceMs = 500L,
                finalWaitTimeoutMs = 3_000L,
                chunkPaceMs = 0L,
                silenceChunkPaceMs = 0L,
                quietAfterTextMs = 150L,
            )
            val audioFlow = flow {
                emit(AudioFrame(ByteArray(12_000) { 1 }))
                delay(40L)
            }
            val transcripts = withTimeout(5_000L) {
                stt.recognize(audioFlow).toList()
            }

            val initFrame = withTimeout(2_000L) { received.receive() }
            assertEquals("session.init", initFrame["type"]?.jsonPrimitive?.content)
            val ttsEnabled = initFrame["payload"]?.jsonObject?.get("config")?.jsonObject
                ?.get("tts_enabled")?.jsonPrimitive?.booleanOrNull
            assertEquals(false, ttsEnabled)

            assertTrue(transcripts.any { it is Transcript.Interim })
            val finalTranscript = transcripts.filterIsInstance<Transcript.Final>().lastOrNull()
            assertEquals("打开客厅灯", finalTranscript?.text)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun subSecondPcmTailIsSubmittedNotDropped(): Unit = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val speechPcmBytes = 8_000
            val payloads = mutableListOf<Int>()
            var replied = false
            server.enqueue(
                MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send("""{"type":"session.queue_done"}""")
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val obj = Json.parseToJsonElement(text).jsonObject
                        when (obj["type"]?.jsonPrimitive?.content) {
                            "session.init" -> webSocket.send("""{"type":"session.created"}""")
                            "input.append" -> {
                                val audio = obj["input"]?.jsonObject?.get("audio")?.jsonPrimitive?.content
                                if (!audio.isNullOrEmpty()) {
                                    payloads += Base64.getDecoder().decode(audio).size
                                }
                                if (!replied) {
                                    replied = true
                                    webSocket.send("""{"type":"response.output_text.delta","text":"开灯"}""")
                                    webSocket.send("""{"type":"response.done","full_text":"开灯"}""")
                                }
                            }
                            "session.close" -> {
                                webSocket.send("""{"type":"session.closed","reason":"client_closed"}""")
                                webSocket.close(1000, "done")
                            }
                        }
                    }
                }),
            )
            val wsUrl = server.url("/v1/realtime").toString().replaceFirst("http://", "ws://")
            val stt = ModelBestRealtimeStt(
                client = clientForMock(wsUrl),
                modelResolver = { "MiniCPM-o-4.5-Realtime" },
                postInputSilenceMs = 500L,
                finalWaitTimeoutMs = 2_000L,
                chunkPaceMs = 0L,
                silenceChunkPaceMs = 0L,
                quietAfterTextMs = 100L,
            )
            val transcripts = withTimeout(4_000L) {
                stt.recognize(flow {
                    emit(AudioFrame(ByteArray(speechPcmBytes) { 9 }))
                    delay(30L)
                }).toList()
            }
            val speechFloatBytes = speechPcmBytes / 2 * 4
            assertTrue(payloads.any { it == speechFloatBytes }, "payloads=$payloads")
            assertEquals("开灯", transcripts.filterIsInstance<Transcript.Final>().lastOrNull()?.text)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun completesFastViaQuietAfterTextWithoutResponseDone(): Unit = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            var emitted = false
            server.enqueue(
                MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send("""{"type":"session.queue_done"}""")
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val obj = Json.parseToJsonElement(text).jsonObject
                        when (obj["type"]?.jsonPrimitive?.content) {
                            "session.init" -> webSocket.send("""{"type":"session.created"}""")
                            "input.append" -> if (!emitted) {
                                emitted = true
                                webSocket.send("""{"type":"response.output_text.delta","text":"把灯都关了"}""")
                            }
                            "session.close" -> {
                                webSocket.send("""{"type":"session.closed","reason":"client_closed"}""")
                                webSocket.close(1000, "done")
                            }
                        }
                    }
                }),
            )

            val wsUrl = server.url("/v1/realtime").toString().replaceFirst("http://", "ws://")
            val stt = ModelBestRealtimeStt(
                client = clientForMock(wsUrl),
                modelResolver = { "MiniCPM-o-4.5-Realtime" },
                postInputSilenceMs = 500L,
                finalWaitTimeoutMs = 15_000L,
                chunkPaceMs = 0L,
                silenceChunkPaceMs = 0L,
                quietAfterTextMs = 150L,
            )
            val transcripts = withTimeout(2_000L) {
                stt.recognize(flow { emit(AudioFrame(ByteArray(3_200))) }).toList()
            }
            val finalTranscript = transcripts.filterIsInstance<Transcript.Final>().lastOrNull()
            assertEquals("把灯都关了", finalTranscript?.text)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun http404PropagatesDetailedMessage(): Unit = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(404)
                    .setBody("""{"error":{"code":"model_not_found","message":"模型不存在: bad-model"}}"""),
            )
            val wsUrl = server.url("/v1/realtime").toString().replaceFirst("http://", "ws://")
            val stt = ModelBestRealtimeStt(
                client = clientForMock(wsUrl),
                modelResolver = { "bad-model" },
            )
            val err = assertFailsWith<IllegalStateException> {
                withTimeout(5_000L) {
                    stt.recognize(flow { emit(AudioFrame(byteArrayOf(1, 2))) }).toList()
                }
            }
            assertTrue(err.message.orEmpty().contains("404"))
            assertTrue(err.message.orEmpty().contains("模型不存在"))
        } finally {
            server.shutdown()
        }
    }

    private fun clientForMock(wsUrl: String): ModelBestRealtimeClient {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val orig = chain.request()
            val mockHttpUrl = wsUrl.replaceFirst("ws://", "http://")
            val query = orig.url.encodedQuery
            val rewritten = if (query.isNullOrEmpty()) mockHttpUrl else "$mockHttpUrl?$query"
            chain.proceed(orig.newBuilder().url(rewritten).build())
        }.build()
        return ModelBestRealtimeClient(http) { "mb-stt-key" }
    }
}
