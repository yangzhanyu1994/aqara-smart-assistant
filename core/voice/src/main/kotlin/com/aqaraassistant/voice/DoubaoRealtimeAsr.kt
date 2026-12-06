package com.aqaraassistant.voice

import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString

fun interface DoubaoAsrApiKeyProvider {
    suspend fun get(): String?
}

enum class DoubaoAsrFailure { INVALID_AUDIO, MISSING_KEY, TRANSPORT, PROTOCOL, SERVICE, TIMEOUT }

class DoubaoAsrException internal constructor(val reason: DoubaoAsrFailure) :
    RuntimeException("Doubao ASR failed: ${reason.name}")

data class DoubaoAsrEvent(val text: String?, val isFinal: Boolean) {
    override fun toString() = "DoubaoAsrEvent(isFinal=$isFinal, text=[redacted])"
}

/** Opt-in remote recognizer. Never connects until a flow is collected. */
class DoubaoRealtimeAsr internal constructor(
    private val keys: DoubaoAsrApiKeyProvider,
    private val transport: DoubaoAsrTransport,
    private val timeoutMs: Long,
    private val retryPolicy: VoiceTransportRetryPolicy = VoiceTransportRetryPolicy.DEFAULT,
) : StreamingStt {
    init { require(timeoutMs > 0) }

    constructor(keys: DoubaoAsrApiKeyProvider) : this(keys, OfficialAsrTransport(), 65_000)

    override fun recognize(microphone: Flow<AudioFrame>): Flow<Transcript> = channelFlow {
        var lastText: String? = null
        recognizeEvents(microphone).collect { event ->
            val current = event.text?.takeIf { it.isNotBlank() }
            if (current != null) lastText = current
            if (event.isFinal) {
                val finalText = current ?: lastText ?: return@collect
                send(Transcript.Final(finalText))
            } else if (current != null) {
                send(Transcript.Interim(current))
            }
        }
    }

    /**
     * Accepts bounded little-endian 16 kHz mono PCM packets from one user-initiated turn.
     * Completion of the upstream flow ends the turn. Cancellation is not converted to a final
     * result and releases the socket. A collector must explicitly initiate a separate attempt.
     */
    internal fun recognizeEvents(audio: Flow<AudioFrame>): Flow<DoubaoAsrEvent> = channelFlow {
        val key = try {
            keys.get()?.trim()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failAsr(DoubaoAsrFailure.MISSING_KEY)
        }
        if (key.isNullOrEmpty() || key.length > 512 || key.any { it !in '!'..'~' }) {
            failAsr(DoubaoAsrFailure.MISSING_KEY)
        }
        val completed = withTimeoutOrNull(timeoutMs) {
            val session = connectWithRetry(key)
            try {
                session.ready()
                session.write(DoubaoAsrWire.configuration())
                val ack = decodeAsr(session.incoming())
                if (ack.isFinal || ack.text != null) failAsr(DoubaoAsrFailure.PROTOCOL)
                coroutineScope {
                    val terminalSent = AtomicBoolean(false)
                    val upload = launch {
                        var sequence = 2
                        var tail: ByteArray? = null
                        audio.collect { next ->
                            val bytes = next.bytes
                            if (bytes.size !in 2..DoubaoAsrWire.MAX_AUDIO_BYTES || bytes.size % 2 != 0 ||
                                sequence > MAX_PACKETS
                            ) failAsr(DoubaoAsrFailure.INVALID_AUDIO)
                            val current = bytes.copyOf()
                            tail?.let { session.write(DoubaoAsrWire.audio(sequence++, it, false)) }
                            tail = current
                        }
                        val last = tail ?: failAsr(DoubaoAsrFailure.INVALID_AUDIO)
                        terminalSent.set(true)
                        session.write(DoubaoAsrWire.audio(sequence, last, true))
                    }
                    try {
                        var lastSeenText: String? = null
                        while (true) {
                            val packet = try {
                                session.incoming()
                            } catch (_: kotlinx.coroutines.channels.ClosedReceiveChannelException) {
                                if (terminalSent.get() && !lastSeenText.isNullOrBlank()) {
                                    send(DoubaoAsrEvent(lastSeenText, isFinal = true))
                                    break
                                }
                                failAsr(DoubaoAsrFailure.TRANSPORT)
                            }
                            val event = decodeAsr(packet)
                            if (!event.text.isNullOrBlank()) lastSeenText = event.text
                            if (event.isFinal) {
                                if (terminalSent.get()) {
                                    upload.join()
                                } else {
                                    upload.cancel()
                                }
                                send(DoubaoAsrEvent(event.text ?: lastSeenText, isFinal = true))
                                break
                            }
                            if (event.text != null) send(event)
                        }
                    } finally {
                        upload.cancel()
                    }
                }
            } finally {
                session.cancel()
            }
            true
        }
        if (completed != true) failAsr(DoubaoAsrFailure.TIMEOUT)
    }

    private suspend fun connectWithRetry(key: String): DoubaoAsrSession {
        var attempt = 0
        while (true) {
            try {
                return transport.connect(key)
            } catch (e: CancellationException) {
                throw e
            } catch (e: DoubaoAsrException) {
                if (!retryPolicy.shouldRetryAsr(e.reason, attempt)) throw e
                delay(retryPolicy.backoffMs(attempt))
                attempt++
            } catch (_: Exception) {
                if (!retryPolicy.shouldRetryAsr(DoubaoAsrFailure.TRANSPORT, attempt)) {
                    failAsr(DoubaoAsrFailure.TRANSPORT)
                }
                delay(retryPolicy.backoffMs(attempt))
                attempt++
            }
        }
    }

    private fun decodeAsr(packet: ByteArray): DoubaoAsrEvent = when (
        val event = try {
            DoubaoAsrWire.response(packet)
        } catch (_: DoubaoAsrWire.ProtocolFailure) {
            failAsr(DoubaoAsrFailure.PROTOCOL)
        }
    ) {
        is DoubaoAsrWire.Event.Failure -> failAsr(DoubaoAsrFailure.SERVICE)
        is DoubaoAsrWire.Event.Result -> DoubaoAsrEvent(event.transcript, event.isFinal)
    }

    private companion object { const val MAX_PACKETS = 400 }
}

internal interface DoubaoAsrSession {
    suspend fun ready()
    fun write(bytes: ByteArray)
    suspend fun incoming(): ByteArray
    fun cancel()
}

internal fun interface DoubaoAsrTransport {
    fun connect(key: String): DoubaoAsrSession
}

private class OfficialAsrTransport : DoubaoAsrTransport {
    private val client = DoubaoVoiceHttpClient.instance

    override fun connect(key: String): DoubaoAsrSession {
        val request = Request.Builder()
            .url(DoubaoAsrWire.ENDPOINT)
            .header("X-Api-Key", key)
            .header("X-Api-Resource-Id", DoubaoAsrWire.RESOURCE)
            .header("X-Api-Request-Id", UUID.randomUUID().toString())
            .build()
        val opened = CompletableDeferred<Unit>()
        val received = Channel<ByteArray>(capacity = 32)
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val code = response.code
                if (code == 401 || code == 403) {
                    opened.completeExceptionally(DoubaoAsrException(DoubaoAsrFailure.MISSING_KEY))
                    webSocket.cancel()
                    return
                }
                if (code == 429 || code in 500..599) {
                    opened.completeExceptionally(DoubaoAsrException(DoubaoAsrFailure.SERVICE))
                    webSocket.cancel()
                    return
                }
                if (code !in 200..299) {
                    opened.completeExceptionally(DoubaoAsrException(DoubaoAsrFailure.TRANSPORT))
                    webSocket.cancel()
                    return
                }
                opened.complete(Unit)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (bytes.size > MAX_INBOUND) {
                    received.close(DoubaoAsrException(DoubaoAsrFailure.PROTOCOL))
                    webSocket.cancel()
                    return
                }
                if (received.trySend(bytes.toByteArray()).isFailure) {
                    received.close(DoubaoAsrException(DoubaoAsrFailure.TRANSPORT))
                    webSocket.cancel()
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                received.close(DoubaoAsrException(DoubaoAsrFailure.PROTOCOL))
                webSocket.cancel()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                try { response?.close() } finally { closeSignals() }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                if (code == 1000) { received.close() } else { closeSignals() }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (code == 1000) { received.close() } else { closeSignals() }
            }

            private fun closeSignals() {
                val safe = DoubaoAsrException(DoubaoAsrFailure.TRANSPORT)
                opened.completeExceptionally(safe)
                received.close(safe)
            }
        })
        return object : DoubaoAsrSession {
            override suspend fun ready() = opened.await()
            override fun write(bytes: ByteArray) {
                if (socket.queueSize() > MAX_OUTBOUND || !socket.send(bytes.toByteString())) {
                    failAsr(DoubaoAsrFailure.TRANSPORT)
                }
            }
            override suspend fun incoming() = received.receive()
            override fun cancel() {
                received.cancel()
                opened.cancel()
                socket.cancel()
            }
        }
    }

    private companion object {
        const val MAX_INBOUND = DoubaoAsrWire.MAX_RESULT_BYTES + 64
        const val MAX_OUTBOUND = 128 * 1024L
    }
}

private fun failAsr(reason: DoubaoAsrFailure): Nothing = throw DoubaoAsrException(reason)
