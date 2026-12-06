package com.aqaraassistant.voice

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

/** Shared connection pool for Doubao ASR WebSockets and TTS SSE (one client per process). */
internal object DoubaoVoiceHttpClient {
    val instance: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build()
    }

    /** Long-lived SSE reads; timeout applies between chunks, not across LLM latency before synthesis. */
    fun sseClient(): OkHttpClient = instance.newBuilder()
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()
}