package com.aqaraassistant.app.voice

import android.util.Log
import com.aqaraassistant.app.proactive.OperationLogStore
import com.aqaraassistant.app.proactive.ProactiveOperationKind
import com.aqaraassistant.app.proactive.ProactiveOperationLogEntry
import com.aqaraassistant.voice.VoiceState
import java.util.Calendar

object VoiceDiagnosticLogger {
    private const val TAG = "AqaraVoiceCall"

    fun logHoldToTalk(store: OperationLogStore, line: String) {
        val trimmed = line.trim().take(240)
        if (trimmed.isEmpty()) return
        Log.i(TAG, trimmed)
        store.append(diagnosticEntry(trimmed))
    }

    fun logState(store: OperationLogStore, state: VoiceState) {
        val line = diagnosticLine(state) ?: return
        Log.i(TAG, line)
        store.append(diagnosticEntry(line))
    }

    private fun diagnosticEntry(line: String): ProactiveOperationLogEntry {
        val cal = Calendar.getInstance()
        val weekday = when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 1
            Calendar.TUESDAY -> 2
            Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4
            Calendar.FRIDAY -> 5
            Calendar.SATURDAY -> 6
            else -> 7
        }
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return ProactiveOperationLogEntry(
            weekday = weekday,
            minuteOfDay = minuteOfDay,
            kind = ProactiveOperationKind.VOICE_DIAGNOSTIC,
            actionKey = line.take(240),
        )
    }

    internal fun diagnosticLine(state: VoiceState): String? = when (state) {
        is VoiceState.Failed -> buildString {
            append("voice_failed phase=${state.phase}")
            state.asrFailure?.let { append(" asr=").append(it.name) }
            state.resolutionFailure?.let { append(" resolution=").append(it.name) }
            state.synthesisFailure?.let { append(" tts=").append(it.name) }
            state.outcome?.let { append(" device=").append(it.name) }
        }
        is VoiceState.NoSpeech -> "voice_no_speech"
        is VoiceState.Interrupted -> "voice_interrupted"
        else -> null
    }
}