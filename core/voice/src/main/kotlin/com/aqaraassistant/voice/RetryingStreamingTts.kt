package com.aqaraassistant.voice

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect

class RetryingStreamingTts(
    private val inner: StreamingTts,
    private val policy: VoiceTransportRetryPolicy = VoiceTransportRetryPolicy.DEFAULT,
) : StreamingTts {
    override fun synthesize(text: String): Flow<AudioFrame> = channelFlow {
        var attempt = 0
        while (true) {
            try {
                inner.synthesize(text).collect { send(it) }
                return@channelFlow
            } catch (e: DoubaoTtsException) {
                if (!policy.shouldRetryTts(e.reason, attempt)) throw e
                delay(policy.backoffMs(attempt))
                attempt++
            }
        }
    }
}