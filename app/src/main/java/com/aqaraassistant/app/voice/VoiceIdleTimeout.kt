package com.aqaraassistant.app.voice

/**
 * Listening idle timer: runs only while [armed] and not [paused].
 * Reset deadline on [onValidSpeech]; pause during assistant think/execute/TTS.
 */
class VoiceIdleTimeout(
    private val timeoutMs: Long,
) {
    var armed: Boolean = false
        private set
    private var paused: Boolean = false
    private var deadlineMs: Long? = null

    fun arm(nowMs: Long) {
        armed = true
        paused = false
        deadlineMs = nowMs + timeoutMs
    }

    fun disarm() {
        armed = false
        paused = false
        deadlineMs = null
    }

    fun pause() {
        if (!armed) return
        paused = true
        deadlineMs = null
    }

    fun resumeListening(nowMs: Long) {
        if (!armed) return
        paused = false
        deadlineMs = nowMs + timeoutMs
    }

    fun onValidSpeech(nowMs: Long) {
        if (!armed || paused) return
        deadlineMs = nowMs + timeoutMs
    }

    fun isExpired(nowMs: Long): Boolean {
        val deadline = deadlineMs ?: return false
        return armed && !paused && nowMs >= deadline
    }

    fun remainingMs(nowMs: Long): Long? {
        val deadline = deadlineMs ?: return null
        if (!armed || paused) return null
        return (deadline - nowMs).coerceAtLeast(0L)
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 5_000L
    }
}