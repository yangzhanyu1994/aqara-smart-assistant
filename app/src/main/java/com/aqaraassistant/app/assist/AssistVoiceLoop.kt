package com.aqaraassistant.app.assist

/** Tail-silence endpointing and post-TTS idle exit for the floating assist overlay. */
object AssistVoiceLoopPolicy {
    const val TAIL_SILENCE_MS: Long = 800L
    const val POST_SPEAK_IDLE_EXIT_MS: Long = 3_000L
}

enum class AssistVoicePhase {
    Idle,
    Listening,
    Processing,
    Speaking,
}

/**
 * Tracks whether the 3s idle timer should end the overlay (only on the listen pass right after TTS).
 */
class AssistPostSpeakIdleGate {
    private var armed = false
    private var heardValidSpeech = false

    fun armForNextListen() {
        armed = true
        heardValidSpeech = false
    }

    fun disarm() {
        armed = false
        heardValidSpeech = false
    }

    fun onValidSpeech() {
        heardValidSpeech = true
    }

    fun shouldExitAfterMs(elapsedMs: Long): Boolean =
        armed && !heardValidSpeech && elapsedMs >= AssistVoiceLoopPolicy.POST_SPEAK_IDLE_EXIT_MS
}