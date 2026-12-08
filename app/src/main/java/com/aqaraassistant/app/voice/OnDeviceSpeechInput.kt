package com.aqaraassistant.app.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * One foreground utterance at a time. The owner must call all methods on the main
 * thread, cancel when leaving the foreground, and close when permanently disposed.
 * Request RECORD_AUDIO in the UI before start; this adapter never prompts.
 * Transcript state is memory-only. Copy a final result if needed, then clear it.
 */
class OnDeviceSpeechInput(context: Context) : AutoCloseable {
    sealed interface State {
        data object Idle : State
        data class Listening(val sessionId: Long, val partial: String? = null) : State
        data class Processing(val sessionId: Long) : State
        data class Result(val sessionId: Long, val transcript: String) : State
        data class Failed(val sessionId: Long, val reason: Failure) : State
    }

    enum class Failure {
        MicrophonePermission, Unavailable, LanguageUnsupported, LanguageNotInstalled,
        NoSpeech, NoMatch, Busy, AudioUnavailable, TimedOut, RecognitionFailed,
    }

    private class Session(val id: Long, val recognizer: SpeechRecognizer) {
        var timeout: Runnable? = null
    }

    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val mutableState = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = mutableState.asStateFlow()
    private var active: Session? = null
    private var nextId = 0L
    private var closed = false
    @Volatile private var peakRms = Float.NEGATIVE_INFINITY

    /** 本次 start 以来 onRmsChanged 的最大值。还没有回调时为 NaN。 */
    val peakRmsDb: Float
        get() = if (peakRms == Float.NEGATIVE_INFINITY) Float.NaN else peakRms

    /** Returns null when already active or closed; otherwise the attempt's session ID. */
    fun start(locale: Locale): Long? {
        requireMainThread()
        if (closed || active != null) return null
        val id = ++nextId
        peakRms = Float.NEGATIVE_INFINITY
        var session: Session? = null
        try {
            if (!hasPermission()) {
                mutableState.value = State.Failed(id, Failure.MicrophonePermission)
                return id
            }
            val useOnDevice = SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
            if (!useOnDevice && !SpeechRecognizer.isRecognitionAvailable(appContext)) {
                mutableState.value = State.Failed(id, Failure.Unavailable)
                return id
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale.toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            }
            val recognizer = if (useOnDevice) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
            } else {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            }
            val created = Session(id, recognizer)
            session = created
            active = created
            created.recognizer.setRecognitionListener(listenerFor(created))
            armTimeout(created, SESSION_TIMEOUT_MS)
            created.recognizer.startListening(intent)
            if (active === created) mutableState.value = State.Listening(id)
        } catch (_: SecurityException) {
            failStart(id, session, Failure.MicrophonePermission)
        } catch (_: UnsupportedOperationException) {
            failStart(id, session, Failure.Unavailable)
        } catch (_: RuntimeException) {
            failStart(id, session, Failure.RecognitionFailed)
        }
        return id
    }

    /** Finish the current utterance and wait for its final result. */
    fun stop() {
        requireMainThread()
        val session = active ?: return
        if (!verifyPermission(session) || mutableState.value !is State.Listening) return
        markProcessing(session)
        if (active !== session) return
        try {
            session.recognizer.stopListening()
        } catch (_: SecurityException) {
            fail(session, Failure.MicrophonePermission, cancel = true)
        } catch (_: RuntimeException) {
            fail(session, Failure.RecognitionFailed, cancel = true)
        }
    }

    /** Discard this utterance and invalidate all queued callbacks from its recognizer. */
    fun cancel() {
        requireMainThread()
        active?.let { finish(it, State.Idle, cancel = true) }
    }

    /** Call on permission/lifecycle changes; Android may also revoke permission via process death. */
    fun onMicrophonePermissionChanged() {
        requireMainThread()
        active?.let { verifyPermission(it) }
    }

    /** Clear only the terminal state the owner has handled, not a newer attempt. */
    fun clearResult(sessionId: Long) {
        requireMainThread()
        val terminalId = when (val current = mutableState.value) {
            is State.Result -> current.sessionId
            is State.Failed -> current.sessionId
            else -> null
        }
        if (terminalId == sessionId) mutableState.value = State.Idle
    }

    override fun close() {
        requireMainThread()
        closed = true
        cancel()
        mutableState.value = State.Idle
    }

    private fun listenerFor(session: Session) = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { verifyPermission(session) }
        override fun onBeginningOfSpeech() { verifyPermission(session) }
        override fun onRmsChanged(rmsdB: Float) {
            if (rmsdB.isFinite() && rmsdB > peakRms) peakRms = rmsdB
        }
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onEndOfSpeech() {
            if (verifyPermission(session) && mutableState.value is State.Listening) {
                markProcessing(session)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!verifyPermission(session) || mutableState.value !is State.Listening) return
            firstTranscript(partialResults)?.let {
                mutableState.value = State.Listening(session.id, it)
            }
        }

        override fun onResults(results: Bundle?) {
            if (!verifyPermission(session)) return
            val transcript = firstTranscript(results)
            if (transcript == null) fail(session, Failure.NoMatch)
            else finish(session, State.Result(session.id, transcript))
        }

        override fun onError(error: Int) {
            if (!verifyPermission(session)) return
            fail(session, when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> Failure.MicrophonePermission
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> Failure.LanguageUnsupported
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> Failure.LanguageNotInstalled
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Failure.NoSpeech
                SpeechRecognizer.ERROR_NO_MATCH -> Failure.NoMatch
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> Failure.Busy
                SpeechRecognizer.ERROR_AUDIO -> Failure.AudioUnavailable
                else -> Failure.RecognitionFailed
            })
        }
    }

    private fun firstTranscript(results: Bundle?): String? =
        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull { it.isNotBlank() }?.trim()

    private fun hasPermission(): Boolean =
        appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun verifyPermission(session: Session): Boolean {
        if (active !== session) return false
        if (hasPermission()) return true
        fail(session, Failure.MicrophonePermission, cancel = true)
        return false
    }

    private fun markProcessing(session: Session) {
        armTimeout(session, PROCESSING_TIMEOUT_MS)
        mutableState.value = State.Processing(session.id)
    }

    private fun armTimeout(session: Session, delayMs: Long) {
        session.timeout?.let { handler.removeCallbacks(it) }
        val timeout = Runnable {
            if (verifyPermission(session)) fail(session, Failure.TimedOut, cancel = true)
        }
        session.timeout = timeout
        handler.postDelayed(timeout, delayMs)
    }

    private fun failStart(id: Long, session: Session?, reason: Failure) {
        if (session == null) mutableState.value = State.Failed(id, reason)
        else fail(session, reason, cancel = true)
    }

    private fun fail(session: Session, reason: Failure, cancel: Boolean = false) =
        finish(session, State.Failed(session.id, reason), cancel)

    private fun finish(session: Session, terminalState: State, cancel: Boolean = false) {
        if (active !== session) return
        active = null // Invalidate callbacks before cancellation or teardown.
        session.timeout?.let { handler.removeCallbacks(it) }
        session.timeout = null
        if (cancel) {
            try { session.recognizer.cancel() } catch (_: RuntimeException) { /* best effort */ }
        }
        try { session.recognizer.destroy() } catch (_: RuntimeException) { /* best effort */ }
        mutableState.value = terminalState
    }

    private fun requireMainThread() {
        check(Looper.myLooper() === Looper.getMainLooper()) {
            "OnDeviceSpeechInput must be called on the main thread"
        }
    }

    private companion object {
        const val SESSION_TIMEOUT_MS = 20_000L
        const val PROCESSING_TIMEOUT_MS = 5_000L
    }
}
