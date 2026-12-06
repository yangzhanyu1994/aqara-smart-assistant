package com.aqaraassistant.voice

/** Retry policy for transient Doubao voice transport failures (no secrets in logs). */
data class VoiceTransportRetryPolicy(
    val maxRetries: Int = 2,
    val initialBackoffMs: Long = 400L,
) {
    init {
        require(maxRetries >= 0)
        require(initialBackoffMs > 0)
    }

    fun backoffMs(attemptIndex: Int): Long =
        initialBackoffMs * (1L shl attemptIndex.coerceAtMost(6))

    fun shouldRetryAsr(reason: DoubaoAsrFailure, attemptsSoFar: Int): Boolean =
        attemptsSoFar < maxRetries && reason in ASR_TRANSIENT

    fun shouldRetryTts(reason: DoubaoTtsFailure, attemptsSoFar: Int): Boolean =
        attemptsSoFar < maxRetries && reason in TTS_TRANSIENT

    companion object {
        val DEFAULT = VoiceTransportRetryPolicy()

        private val ASR_TRANSIENT = setOf(DoubaoAsrFailure.TRANSPORT, DoubaoAsrFailure.TIMEOUT)
        private val TTS_TRANSIENT = setOf(
            DoubaoTtsFailure.TRANSPORT,
            DoubaoTtsFailure.TIMEOUT,
            DoubaoTtsFailure.HTTP,
            DoubaoTtsFailure.SERVICE,
        )
    }
}