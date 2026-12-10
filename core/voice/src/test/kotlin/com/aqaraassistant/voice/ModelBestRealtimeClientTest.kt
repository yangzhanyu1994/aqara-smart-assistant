package com.aqaraassistant.voice

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

class ModelBestRealtimeClientTest {

    @Test
    fun o5FcDuplexExecutesToolCallAndStreamsSpokenAudio(): Unit = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val receivedByServer = Channel<JsonObject>(Channel.UNLIMITED)
            server.enqueue(
                MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send("""{"type":"session.queue_done"}""")
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val obj = Json.parseToJsonElement(text).jsonObject
                        receivedByServer.trySend(obj)
                        when (obj["type"]?.jsonPrimitive?.content) {
                            "session.init" -> {
                                webSocket.send("""{"type":"session.created","session_id":"s1"}""")
                            }
                            "input.append" -> {
                                webSocket.send(
                                    """{"type":"response.tool_call.done","tool_call_id":"tc_01","call":{"name":"control_light","arguments":{"device_name":"客厅灯","action":"on"}}}"""
                                )
                            }
                            "input.tool_result" -> {
                                val f32 = ByteArray(16) // 4 个 float32 0.0 样本
                                val b64 = Base64.getEncoder().encodeToString(f32)
                                webSocket.send(
                                    """{"type":"response.spoken.delta","steps":[{"kind":"text","text":"客厅灯已打开。"}],"audio":"$b64"}"""
                                )
                                webSocket.send(
                                    """{"type":"response.spoken.end","reason":"turn_eos","full_text":"客厅灯已打开。"}"""
                                )
                            }
                            "session.close" -> {
                                webSocket.send("""{"type":"session.closed","reason":"client_closed"}""")
                                webSocket.close(1000, "bye")
                            }
                        }
                    }
                }),
            )

            val client = ModelBestRealtimeClient(OkHttpClient(), { "mb-rt-key" })
            val toolDef = buildJsonObject {
                put("type", "function")
                put("function", buildJsonObject { put("name", "control_light") })
            }
            val session = client.connect(
                ModelBestRealtimeConfig(
                    model = "minicpm-o5-realtime",
                    fcDuplex = true,
                    systemPrompt = "智能家居助手",
                    tools = listOf(toolDef),
                    endpointBaseUrl = server.url("/v1/realtime").toString().replaceFirst("http://", "ws://"),
                    unitIntervalMs = 5_000L,
                ),
            )

            val collected = mutableListOf<ModelBestRealtimeEvent>()
            val collector = async {
                withTimeout(5_000L) {
                    session.events
                        .takeWhile { it !is ModelBestRealtimeEvent.Closed }
                        .toList()
                        .also { collected.addAll(it) }
                }
            }

            // 等待 session.init 被服务器收到
            val initMsg = withTimeout(3_000L) { receivedByServer.receive() }
            assertEquals("session.init", initMsg["type"]?.jsonPrimitive?.content)
            assertEquals("true", initMsg["payload"]?.jsonObject?.get("fc_duplex")?.jsonPrimitive?.content)
            assertEquals("5", initMsg["payload"]?.jsonObject?.get("protocol_version")?.jsonPrimitive?.content)

            // 等待 Ready 后发送恰好 1 秒（16,000 samples = 32,000 字节）Int16 PCM 触发一个 unit
            val pcm1s = ByteArray(16_000 * 2)
            // 稍微轮询确认已进入 created（或等待片刻）
            kotlinx.coroutines.delay(80L)
            session.sendAudioPcm16k(pcm1s)

            val appendMsg = withTimeout(3_000L) { receivedByServer.receive() }
            assertEquals("input.append", appendMsg["type"]?.jsonPrimitive?.content)
            assertEquals("unit_000000", appendMsg["input"]?.jsonObject?.get("input_id")?.jsonPrimitive?.content)

            // 回传工具结果
            session.sendToolResult("tc_01", "已确认客厅灯开启")
            val resultMsg = withTimeout(3_000L) { receivedByServer.receive() }
            assertEquals("input.tool_result", resultMsg["type"]?.jsonPrimitive?.content)
            assertEquals("tc_01", resultMsg["tool_call_id"]?.jsonPrimitive?.content)

            kotlinx.coroutines.delay(100L)
            session.close()
            collector.await()

            assertTrue(collected.any { it is ModelBestRealtimeEvent.Ready })
            assertTrue(collected.any { it is ModelBestRealtimeEvent.ToolCallRequested && it.name == "control_light" })
            val spoken = collected.filterIsInstance<ModelBestRealtimeEvent.SpokenDelta>().first()
            assertEquals("客厅灯已打开。", spoken.text)
            assertEquals(8, spoken.pcm24k?.size) // 4 float32 -> 4 int16 (8 bytes)
            assertTrue(collected.any { it is ModelBestRealtimeEvent.SpokenEnd && it.fullText == "客厅灯已打开。" })

            val upgradeReq = server.takeRequest()
            assertEquals("Bearer mb-rt-key", upgradeReq.getHeader("Authorization"))
            assertTrue(upgradeReq.path.orEmpty().contains("model=minicpm-o5-realtime"))
            assertTrue(upgradeReq.path.orEmpty().contains("mode=audio"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun o45SimpleDuplexSupportsInterruptForceListen(): Unit = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val receivedByServer = Channel<JsonObject>(Channel.UNLIMITED)
            server.enqueue(
                MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send("""{"type":"session.queue_done"}""")
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val obj = Json.parseToJsonElement(text).jsonObject
                        receivedByServer.trySend(obj)
                        when (obj["type"]?.jsonPrimitive?.content) {
                            "session.init" -> webSocket.send("""{"type":"session.created"}""")
                            "input.append" -> {
                                webSocket.send("""{"type":"response.output_text.delta","text":"收到"}""")
                                webSocket.send("""{"type":"response.done"}""")
                            }
                            "session.close" -> {
                                webSocket.send("""{"type":"session.closed","reason":"client_closed"}""")
                                webSocket.close(1000, "bye")
                            }
                        }
                    }
                }),
            )

            val client = ModelBestRealtimeClient(OkHttpClient(), { "mb-45-key" })
            val session = client.connect(
                ModelBestRealtimeConfig(
                    model = "MiniCPM-o-4.5-Realtime",
                    fcDuplex = false,
                    endpointBaseUrl = server.url("/v1/realtime").toString().replaceFirst("http://", "ws://"),
                ),
            )
            withTimeout(3_000L) { receivedByServer.receive() } // session.init
            kotlinx.coroutines.delay(80L)
            session.interrupt()
            session.sendAudioPcm16k(byteArrayOf(10, 0, 20, 0))
            val append = withTimeout(3_000L) { receivedByServer.receive() }
            assertEquals("true", append["input"]?.jsonObject?.get("force_listen")?.jsonPrimitive?.content)
            session.close()
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun http404OnUpgradeEmitsReadableServerError(): Unit = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(404)
                    .setBody("""{"error":{"code":"not_found","message":"model minicpm-o5-realtime not found"}}"""),
            )
            val client = ModelBestRealtimeClient(OkHttpClient(), { "mb-err-key" })
            val session = client.connect(
                ModelBestRealtimeConfig(
                    model = "minicpm-o5-realtime",
                    fcDuplex = true,
                    endpointBaseUrl = server.url("/v1/realtime").toString().replaceFirst("http://", "ws://"),
                ),
            )
            val ev = withTimeout(3_000L) {
                session.events.takeWhile { true }.toList().filterIsInstance<ModelBestRealtimeEvent.Error>().first()
            }
            assertTrue(ev.message.contains("HTTP 404"))
            assertTrue(ev.message.contains("not found"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun o5CloseFlushesShortUnitInsteadOfDroppingIt(): Unit = runBlocking {
        val server = MockWebServer()
        server.start()
        var session: ModelBestRealtimeSession? = null
        var pump: kotlinx.coroutines.Job? = null
        val types = java.util.Collections.synchronizedList(mutableListOf<String>())
        try {
            val received = Channel<JsonObject>(Channel.UNLIMITED)
            server.enqueue(
                MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send("""{"type":"session.queue_done"}""")
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val obj = Json.parseToJsonElement(text).jsonObject
                        val type = obj["type"]?.jsonPrimitive?.content ?: "?"
                        types.add(type)
                        received.trySend(obj)
                        if (type == "session.init") {
                            webSocket.send("""{"type":"session.created"}""")
                        }
                        if (type == "session.close") {
                            webSocket.send("""{"type":"session.closed","reason":"client_closed"}""")
                            webSocket.close(1000, "bye")
                        }
                    }
                }),
            )
            val client = ModelBestRealtimeClient(OkHttpClient(), { "mb-tail-key" })
            val opened = client.connect(
                ModelBestRealtimeConfig(
                    model = "minicpm-o5-realtime",
                    fcDuplex = true,
                    endpointBaseUrl = server.url("/v1/realtime").toString().replaceFirst("http://", "ws://"),
                    unitIntervalMs = 60_000L,
                ),
            )
            session = opened
            val ready = kotlinx.coroutines.CompletableDeferred<Unit>()
            pump = launch {
                opened.events.collect { ev ->
                    if (ev is ModelBestRealtimeEvent.Ready) ready.complete(Unit)
                }
            }
            withTimeout(3_000L) { received.receive() }
            withTimeout(3_000L) { ready.await() }
            val quarterSecond = ByteArray(8_000) { 1 }
            opened.sendAudioPcm16k(quarterSecond)
            opened.close()
            val append = withTimeout(3_000L) {
                var frame: JsonObject
                do {
                    frame = received.receive()
                } while (frame["type"]?.jsonPrimitive?.content != "input.append")
                frame
            }
            val audio = append["input"]?.jsonObject?.get("audio_base64")?.jsonPrimitive?.content
            val decoded = Base64.getDecoder().decode(audio)
            assertEquals(16_000 * 4, decoded.size)
        } catch (t: Throwable) {
            throw IllegalStateException("serverFrames=$types", t)
        } finally {
            runCatching { session?.close() }
            pump?.cancel()
            runCatching { server.shutdown() }
        }
    }

    @Test
    fun o5AndO45KeepOneSessionAcrossThirtyMockTurns(): Unit = runBlocking {
        for (fc in listOf(true, false)) {
            val server = MockWebServer()
            server.start()
            var session: ModelBestRealtimeSession? = null
            var pump: kotlinx.coroutines.Job? = null
            try {
                val receivedUnits = java.util.concurrent.atomic.AtomicInteger()
                server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send("""{"type":"session.queue_done"}""")
                    }
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val obj = Json.parseToJsonElement(text).jsonObject
                        when (obj["type"]?.jsonPrimitive?.content) {
                            "session.init" -> webSocket.send("""{"type":"session.created"}""")
                            "input.append" -> {
                                val turn = receivedUnits.incrementAndGet()
                                webSocket.send("""{"type":"response.listen","transcript":"问题$turn"}""")
                                if (fc) {
                                    webSocket.send("""{"type":"response.spoken.end","full_text":"回答$turn","reason":"turn_eos"}""")
                                } else {
                                    webSocket.send("""{"type":"response.done","full_text":"回答$turn"}""")
                                }
                            }
                            "session.close" -> webSocket.close(1000, "bye")
                        }
                    }
                }))
                val opened = ModelBestRealtimeClient(OkHttpClient(), { "mock-key" }).connect(
                    ModelBestRealtimeConfig(
                        model = if (fc) "minicpm-o5-realtime" else "MiniCPM-o-4.5-Realtime",
                        fcDuplex = fc,
                        endpointBaseUrl = server.url("/v1/realtime").toString().replaceFirst("http://", "ws://"),
                        unitIntervalMs = 60_000L,
                    ),
                )
                session = opened
                val events = Channel<ModelBestRealtimeEvent>(Channel.UNLIMITED)
                pump = launch { opened.events.collect { events.send(it) } }
                withTimeout(15_000L) {
                    assertEquals(ModelBestRealtimeEvent.Ready, events.receive())
                    repeat(30) { i ->
                        opened.sendAudioPcm16k(ByteArray(32_000) { 1 })
                        val listening = events.receive() as ModelBestRealtimeEvent.Listening
                        assertEquals("问题${i + 1}", listening.transcript)
                        val end = events.receive() as ModelBestRealtimeEvent.SpokenEnd
                        assertEquals("回答${i + 1}", end.fullText)
                    }
                }
                assertEquals(30, receivedUnits.get())
                opened.close()
            } finally {
                session?.close()
                pump?.cancel()
                server.shutdown()
            }
        }
    }


    @Test
    fun o45DocumentedDuplexKeepsAllSentencesAndAudioUntilListenAcrossThirtyTurns(): Unit = runBlocking {
        val server = MockWebServer()
        server.start()
        var session: ModelBestRealtimeSession? = null
        var pump: kotlinx.coroutines.Job? = null
        try {
            val referencePcm = ByteArray(48_000) { if (it % 2 == 0) 0 else 16 }
            val wav = requireNotNull(ModelBestVoiceReference.fromPcm24k(referencePcm))
            val expectedReference = ModelBestAudioCodec.pcm16ToFloat32Bytes(wav.copyOfRange(44, wav.size))
            val receivedInit = kotlinx.coroutines.CompletableDeferred<JsonObject>()
            val audio1 = ModelBestAudioCodec.pcm16ToFloat32Bytes(ByteArray(480) { 1 })
            val audio2 = ModelBestAudioCodec.pcm16ToFloat32Bytes(ByteArray(960) { 2 })
            val b64First = Base64.getEncoder().encodeToString(audio1)
            val b64Second = Base64.getEncoder().encodeToString(audio2)
            val turns = java.util.concurrent.atomic.AtomicInteger()
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send("""{"type":"session.queue_done"}""")
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val frame = Json.parseToJsonElement(text).jsonObject
                    when (frame["type"]?.jsonPrimitive?.content) {
                        "session.init" -> {
                            receivedInit.complete(frame)
                            webSocket.send("""{"type":"session.created"}""")
                            webSocket.send("""{"type":"response.output.delta","kind":"listen"}""")
                        }
                        "input.append" -> {
                            val i = turns.incrementAndGet()
                            webSocket.send("""{"type":"response.output.delta","kind":"text","response_id":"r-${i}-1","text":"第一句话。"}""")
                            webSocket.send("""{"type":"response.output.delta","kind":"audio","response_id":"r-${i}-1","audio":"$b64First"}""")
                            // A non-protocol completion event must not truncate this reply.
                            webSocket.send("""{"type":"response.done","full_text":"第一句话。"}""")
                            webSocket.send("""{"type":"response.output.delta","kind":"text","response_id":"r-${i}-2","text":"第二句话。"}""")
                            webSocket.send("""{"type":"response.output.delta","kind":"audio","response_id":"r-${i}-2","audio":"$b64Second"}""")
                            webSocket.send("""{"type":"response.output.delta","kind":"listen"}""")
                        }
                        "session.close" -> webSocket.close(1000, "bye")
                    }
                }
            }))
            val opened = ModelBestRealtimeClient(OkHttpClient(), { "mock-key" }).connect(
                ModelBestRealtimeConfig(
                    model = ModelBestRealtimeConfig.DEFAULT_O45_MODEL,
                    fcDuplex = false,
                    ttsPromptAudioWav16kBase64 = Base64.getEncoder().encodeToString(wav),
                    endpointBaseUrl = server.url("/v1/realtime").toString().replaceFirst("http://", "ws://"),
                ),
            )
            session = opened
            val events = Channel<ModelBestRealtimeEvent>(Channel.UNLIMITED)
            pump = launch { opened.events.collect { events.send(it) } }
            withTimeout(15_000L) {
                val payload = receivedInit.await()["payload"]!!.jsonObject
                val voice = payload["voice"]!!.jsonObject
                for (key in listOf("ref_audio_base64", "tts_ref_audio_base64")) {
                    assertTrue(expectedReference.contentEquals(Base64.getDecoder().decode(voice[key]!!.jsonPrimitive.content)))
                }
                assertEquals(ModelBestRealtimeEvent.Ready, events.receive())
                assertEquals(ModelBestRealtimeEvent.Listening(null), events.receive())
                repeat(30) {
                    opened.sendAudioPcm16k(ByteArray(32_000) { 1 })
                    val firstText = events.receive() as ModelBestRealtimeEvent.SpokenDelta
                    val firstAudio = events.receive() as ModelBestRealtimeEvent.SpokenDelta
                    val secondText = events.receive() as ModelBestRealtimeEvent.SpokenDelta
                    val secondAudio = events.receive() as ModelBestRealtimeEvent.SpokenDelta
                    assertEquals("第一句话。", firstText.text)
                    assertEquals("第二句话。", secondText.text)
                    assertTrue(ModelBestAudioCodec.float32BytesToPcm16(audio1).contentEquals(firstAudio.pcm24k!!))
                    assertTrue(ModelBestAudioCodec.float32BytesToPcm16(audio2).contentEquals(secondAudio.pcm24k!!))
                    assertEquals(ModelBestRealtimeEvent.SpokenEnd(null, "listen"), events.receive())
                    assertEquals(ModelBestRealtimeEvent.Listening(null), events.receive())
                }
            }
            assertEquals(30, turns.get())
            opened.close()
        } finally {
            session?.close()
            pump?.cancel()
            server.shutdown()
        }
    }

}
