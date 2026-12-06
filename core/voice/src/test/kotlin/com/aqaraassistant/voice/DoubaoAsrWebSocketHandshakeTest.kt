package com.aqaraassistant.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

class DoubaoAsrWebSocketHandshakeTest {
    @Test
    fun switchingProtocolsHandshakeCompletesOnOpen() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(101)
                .setHeader("Upgrade", "websocket")
                .setHeader("Connection", "Upgrade")
                .withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.close(1000, null)
                    }
                }),
        )
        server.start()
        try {
            val endpoint = server.url("/asr").toString().replace("http://", "ws://")
            val transport = OfficialAsrTransport(endpointUrl = endpoint, client = OkHttpClient())
            runBlocking {
                withTimeout(5_000) {
                    val session = transport.connect("fixture-key")
                    session.ready()
                    session.cancel()
                }
            }
            assertTrue(true)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun handshakeFailureMapsHttpStatus() {
        assertEquals(DoubaoAsrFailure.MISSING_KEY, classifyHandshakeFailure(401))
        assertEquals(DoubaoAsrFailure.SERVICE, classifyHandshakeFailure(503))
        assertEquals(DoubaoAsrFailure.TRANSPORT, classifyHandshakeFailure(null))
    }
}