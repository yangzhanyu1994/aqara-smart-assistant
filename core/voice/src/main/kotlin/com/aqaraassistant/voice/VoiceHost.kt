package com.aqaraassistant.voice

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

/** Bytes are transferred to the receiving stream stage; do not mutate after emission. */
data class AudioFrame(val bytes: ByteArray)

sealed interface Transcript {
    data class Interim(val text: String) : Transcript { override fun toString() = "Transcript.Interim([redacted])" }
    data class Final(val text: String) : Transcript { override fun toString() = "Transcript.Final([redacted])" }
}

fun interface StreamingStt {
    fun recognize(microphone: Flow<AudioFrame>): Flow<Transcript>
}

fun interface StreamingTts {
    fun synthesize(text: String): Flow<AudioFrame>
}

/**
 * Each open returns an isolated sink. open, enqueue and abort must be bounded, nonblocking
 * and thread-safe; must not call back into the host. abort synchronously invalidates the
 * sink and flushes queued audio without throwing, even if drain is running. drain may suspend until the
 * sink has stopped playing; it must not transfer work to another sink.
 */
fun interface PlaybackOutput {
    fun open(): Session

    interface Session {
        fun enqueue(frame: AudioFrame)
        suspend fun drain()
        fun abort()
    }
}

sealed interface VoiceResolution {
    data class Reply(val text: String) : VoiceResolution { override fun toString() = "VoiceResolution.Reply([redacted])" }

    /** Ordinary dialogue only; never use unconfirmed tool or device results here. */
    class StreamingReply(val sentences: Flow<String>) : VoiceResolution {
        override fun toString() = "VoiceResolution.StreamingReply([redacted])"
    }

    /** This is a request description, not proof that a device changed state. */
    data class DeviceRequest(val commandId: String) : VoiceResolution
}

fun interface VoiceResolver {
    suspend fun resolve(finalTranscript: String): VoiceResolution
}

enum class DeviceOutcome {
    /** Tool verified the requested outcome, not just acceptance or submission. */
    CONFIRMED,
    REJECTED,
    UNKNOWN,
}

/** Resolves current authorization and confirmation requirements before dispatch. */
fun interface DeviceExecutor {
    suspend fun execute(request: VoiceResolution.DeviceRequest): DeviceOutcome
}

data class DeviceSpeech(
    val confirmed: String = "已确认设备完成操作。",
    val rejected: String = "设备操作没有获准或未执行。",
    val unknown: String = "无法确认设备是否完成了这次操作。",
)

sealed interface VoiceState {
    data object Idle : VoiceState
    sealed interface Turn : VoiceState { val id: Long }
    data class Listening(override val id: Long, val interim: String? = null) : Turn {
        override fun toString() = "VoiceState.Listening(id=$id, interim=[redacted])"
    }
    data class Resolving(override val id: Long) : Turn
    data class AwaitingDeviceResult(override val id: Long) : Turn
    data class Speaking(override val id: Long, val outcome: DeviceOutcome?) : Turn
    data class Completed(override val id: Long, val outcome: DeviceOutcome?) : Turn
    data class Interrupted(override val id: Long) : Turn
    data class NoSpeech(override val id: Long) : Turn
    data class Failed(
        override val id: Long,
        val phase: Phase,
        val outcome: DeviceOutcome?,
        val synthesisFailure: DoubaoTtsFailure? = null,
        val asrFailure: DoubaoAsrFailure? = null,
        val resolutionFailure: VoiceResolutionFailure? = null,
    ) : Turn

    enum class Phase { RECOGNITION, RESOLUTION, PLAYBACK }
}

class VoiceHost(
    private val scope: CoroutineScope,
    private val stt: StreamingStt,
    private val resolver: VoiceResolver,
    private val executor: DeviceExecutor,
    private val tts: StreamingTts,
    private val output: PlaybackOutput,
    private val deviceSpeech: DeviceSpeech = DeviceSpeech(),
    private val onDiagnostic: (String) -> Unit = {},
) {
    private class Turn(val id: Long) {
        lateinit var job: Job
        var playback: PlaybackOutput.Session? = null
        var terminal: VoiceState? = null
        val startedAt = System.nanoTime()
        var recognitionMs: Long? = null
        var resolutionMs: Long? = null
        var deviceMs: Long? = null
        var firstAudioMs: Long? = null
        var drainMs: Long? = null

        fun elapsedMs(since: Long): Long = ((System.nanoTime() - since) / 1_000_000L).coerceAtLeast(0L)

        fun diagnostic(state: VoiceState): String {
            val status = when (state) {
                is VoiceState.Completed -> "completed"
                is VoiceState.Failed -> "failed"
                is VoiceState.NoSpeech -> "no_speech"
                is VoiceState.Interrupted -> "interrupted"
                else -> "unknown"
            }
            val device = when (state) {
                is VoiceState.Completed -> state.outcome
                is VoiceState.Failed -> state.outcome
                else -> null
            }
            return "voice status=$status totalMs=${elapsedMs(startedAt)}" +
                " asrMs=${recognitionMs ?: -1L} resolveMs=${resolutionMs ?: -1L}" +
                " deviceMs=${deviceMs ?: -1L} firstAudioMs=${firstAudioMs ?: -1L}" +
                " drainMs=${drainMs ?: -1L} device=${device?.name ?: "none"}"
        }
    }

    private val lock = Any()
    private val mutableState = MutableStateFlow<VoiceState>(VoiceState.Idle)
    val state: StateFlow<VoiceState> = mutableState.asStateFlow()
    private var sequence = 0L
    private var active: Turn? = null

    /** Starts one turn and invalidates the previous turn, including any queued audio. */
    fun start(microphone: Flow<AudioFrame>): Long {
        val (previous, next) = synchronized(lock) {
            val previous = detach()
            val next = Turn(++sequence)
            next.job = scope.launch(start = CoroutineStart.LAZY) { run(next, microphone) }
            active = next
            mutableState.value = VoiceState.Listening(next.id)
            next.job.invokeOnCompletion { cause ->
                synchronized(lock) {
                    if (next.terminal != null) return@invokeOnCompletion
                }
                val fallback = when (cause) {
                    null, is CancellationException -> VoiceState.Interrupted(next.id)
                    else -> VoiceState.Failed(next.id, VoiceState.Phase.RECOGNITION, null)
                }
                finish(next, fallback)
            }
            previous to next
        }
        previous?.job?.cancel()
        next.job.start()
        return next.id
    }

    /** Stops this turn's feedback; does not undo a device action already sent. */
    fun interrupt() {
        val previous = synchronized(lock) {
            val turn = detach()
            if (turn != null) mutableState.value = VoiceState.Interrupted(turn.id)
            turn
        }
        previous?.job?.cancel()
    }

    // Must hold lock. Invalidation and sink abort are ordered with all enqueue attempts.
    private fun detach(): Turn? {
        val turn = active
        active = null
        val sink = turn?.playback
        if (turn != null) turn.playback = null
        sink?.abort()
        return turn
    }

    private fun transition(turn: Turn, newState: VoiceState): Boolean = synchronized(lock) {
        if (active !== turn || !turn.job.isActive) return@synchronized false
        mutableState.value = newState
        true
    }

    private fun finish(turn: Turn, newState: VoiceState) {
        val line = synchronized(lock) {
            if (turn.terminal != null) return
            turn.terminal = newState
            if (active === turn) {
                detach()
                mutableState.value = newState
            }
            turn.diagnostic(newState)
        }
        // Diagnostics must never alter the execution result or hold the audio lock.
        runCatching { onDiagnostic(line) }
    }

    /** Plays already-enqueued PCM before teardown when synthesis fails mid-stream. */
    private suspend fun drainPlaybackBestEffort(turn: Turn) {
        val sink = synchronized(lock) { turn.playback } ?: return
        try {
            sink.drain()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Synthesis already failed; still release the turn after best-effort playback.
        }
    }

    private suspend fun run(turn: Turn, microphone: Flow<AudioFrame>) {
        var phase = VoiceState.Phase.RECOGNITION
        var outcome: DeviceOutcome? = null
        try {
            val result = stt.recognize(microphone).firstOrNull {
                if (it is Transcript.Interim) {
                    transition(turn, VoiceState.Listening(turn.id, it.text))
                }
                it is Transcript.Final
            } as? Transcript.Final

            turn.recognitionMs = turn.elapsedMs(turn.startedAt)
            val transcript = result?.text?.trim().orEmpty()
            if (transcript.isEmpty()) {
                finish(turn, VoiceState.NoSpeech(turn.id))
                return
            }
            phase = VoiceState.Phase.RESOLUTION
            if (!transition(turn, VoiceState.Resolving(turn.id))) return
            val resolveStarted = System.nanoTime()
            val resolution = try {
                resolver.resolve(transcript)
            } finally {
                turn.resolutionMs = turn.elapsedMs(resolveStarted)
            }
            val replies = when (resolution) {
                is VoiceResolution.Reply -> flowOf(resolution.text)
                is VoiceResolution.StreamingReply -> resolution.sentences.buffer(1)
                is VoiceResolution.DeviceRequest -> {
                    if (!transition(turn, VoiceState.AwaitingDeviceResult(turn.id))) return
                    coroutineContext.ensureActive()
                    val deviceStarted = System.nanoTime()
                    val reported = try {
                        executor.execute(resolution)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        DeviceOutcome.UNKNOWN
                    } finally {
                        turn.deviceMs = turn.elapsedMs(deviceStarted)
                    }
                    outcome = reported
                    flowOf(when (reported) {
                        DeviceOutcome.CONFIRMED -> deviceSpeech.confirmed
                        DeviceOutcome.REJECTED -> deviceSpeech.rejected
                        DeviceOutcome.UNKNOWN -> deviceSpeech.unknown
                    })
                }
            }

            var playback: PlaybackOutput.Session? = null
            replies.collect { reply ->
                check(reply.isNotBlank())
                phase = VoiceState.Phase.PLAYBACK
                val sink = playback ?: synchronized(lock) {
                    if (active !== turn || !turn.job.isActive) {
                        throw CancellationException("Playback turn no longer active")
                    }
                    output.open().also {
                        turn.playback = it
                        playback = it
                    }
                }
                var receivedAudio = false
                val synthesisStarted = System.nanoTime()
                tts.synthesize(reply).collect frames@{ frame ->
                    if (frame.bytes.isEmpty()) return@frames
                    receivedAudio = true
                    synchronized(lock) {
                        if (active !== turn || turn.playback !== sink || !turn.job.isActive) {
                            throw CancellationException("Playback turn no longer active")
                        }
                        sink.enqueue(frame)
                        if (turn.firstAudioMs == null) turn.firstAudioMs = turn.elapsedMs(synthesisStarted)
                        if (mutableState.value !is VoiceState.Speaking) {
                            mutableState.value = VoiceState.Speaking(turn.id, outcome)
                        }
                    }
                }
                if (!receivedAudio) throw DoubaoTtsException(DoubaoTtsFailure.PROTOCOL)
            }
            val sink = checkNotNull(playback) { "No completed speech segment" }
            coroutineContext.ensureActive()
            val drainStarted = System.nanoTime()
            try {
                sink.drain()
            } finally {
                turn.drainMs = turn.elapsedMs(drainStarted)
            }
            coroutineContext.ensureActive()
            finish(turn, VoiceState.Completed(turn.id, outcome))
        } catch (cancelled: CancellationException) {
            finish(turn, VoiceState.Interrupted(turn.id))
            throw cancelled
        } catch (resolution: VoiceResolutionException) {
            finish(
                turn,
                VoiceState.Failed(
                    turn.id,
                    VoiceState.Phase.RESOLUTION,
                    outcome,
                    resolutionFailure = resolution.failure,
                ),
            )
        } catch (tts: DoubaoTtsException) {
            if (phase == VoiceState.Phase.PLAYBACK) {
                drainPlaybackBestEffort(turn)
                finish(turn, VoiceState.Failed(turn.id, phase, outcome, synthesisFailure = tts.reason))
            } else {
                finish(
                    turn,
                    VoiceState.Failed(turn.id, phase, outcome, synthesisFailure = tts.reason),
                )
            }
        } catch (error: Exception) {
            val asr = (error as? DoubaoAsrException)?.reason
            finish(
                turn,
                VoiceState.Failed(
                    turn.id,
                    phase,
                    outcome,
                    synthesisFailure = (error as? DoubaoTtsException)?.reason,
                    asrFailure = asr,
                ),
            )
        }
    }
}
