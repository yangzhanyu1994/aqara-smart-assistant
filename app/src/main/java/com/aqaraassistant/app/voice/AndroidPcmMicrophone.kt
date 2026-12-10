package com.aqaraassistant.app.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.aqaraassistant.voice.AudioFrame
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withTimeoutOrNull

internal enum class MicrophoneFailure { PERMISSION, NOT_FOREGROUND, BUSY, REUSED, HARDWARE, CONSUMER_STALLED }

internal class MicrophoneException(val failure: MicrophoneFailure) :
    RuntimeException("Microphone capture failed: ${failure.name}")

/**
 * A one-turn AudioRecord input. Creating a turn does not start hardware.
 * The permission result and foreground predicate must be owned by the host UI.
 */
internal class AndroidPcmMicrophone(
    private val hasPermission: () -> Boolean,
    private val isForeground: () -> Boolean,
    private val factory: () -> Pcm16Recorder,
    private val dispatcher: CoroutineDispatcher,
    private val clockNanos: () -> Long,
    private val continuousFactory: () -> Pcm16Recorder = factory,
) {
    constructor(context: Context, isForeground: () -> Boolean) : this(
        hasPermission = permissionProbe(context),
        isForeground = isForeground,
        factory = { openAudioRecord(false) },
        dispatcher = Dispatchers.IO,
        clockNanos = System::nanoTime,
        continuousFactory = { openAudioRecord(true) },
    )

    private val running = AtomicBoolean(false)

    /** Continuous calls are explicitly opted in; normal turns keep the recording limit. */
    fun newTurn(continuous: Boolean = false, echoCancellation: Boolean = false): Turn = Turn(continuous, echoCancellation)

    internal inner class Turn(private val continuous: Boolean, private val echoCancellation: Boolean) {
        private val collected = AtomicBoolean(false)
        private val finished = AtomicBoolean(false)

        /** Flushes pending PCM, then ends the input stream. Does not cancel recognition. */
        fun finishInput() { finished.set(true) }

        /** Cancelling the collector discards any unsent tail and releases the hardware. */
        val frames: Flow<AudioFrame> = channelFlow {
            if (!collected.compareAndSet(false, true)) fail(MicrophoneFailure.REUSED)
            if (finished.get()) return@channelFlow
            requireAccess()
            if (!running.compareAndSet(false, true)) fail(MicrophoneFailure.BUSY)

            val pcm = ShortArray(PACKET_SAMPLES)
            var length = 0
            var recorder: Pcm16Recorder? = null
            try {
                try {
                    requireAccess()
                    val opened = if (echoCancellation) continuousFactory() else factory()
                    recorder = opened
                    requireAccess()
                    opened.start()
                    val started = clockNanos()
                    capture@ while (continuous || clockNanos() - started < MAX_DURATION_NANOS) {
                        currentCoroutineContext().ensureActive()
                        requireAccess()
                        val available = pcm.size - length
                        val count = opened.read(pcm, length, available)
                        if (count !in 0..available) fail(MicrophoneFailure.HARDWARE)
                        if (count == 0) {
                            if (finished.get()) break@capture
                            delay(POLL_MILLIS)
                            continue@capture
                        }
                        length += count
                        if (length == pcm.size) {
                            enqueuePcm(pcm, length)
                            length = 0
                        }
                        // 松手后再读完当前这一包，把 stop 之前已经进硬件缓冲的采样带走。
                        if (finished.get()) break@capture
                    }
                } finally {
                    try { recorder?.close() } catch (_: Exception) { /* Best-effort release is attempted. */ }
                }
                if (length > 0) enqueuePcm(pcm, length)
            } catch (e: CancellationException) {
                throw e
            } catch (e: MicrophoneException) {
                throw e
            } catch (_: SecurityException) {
                fail(MicrophoneFailure.PERMISSION)
            } catch (_: Exception) {
                fail(MicrophoneFailure.HARDWARE)
            } finally {
                pcm.fill(0)
                running.set(false)
            }
        }.flowOn(dispatcher).buffer(0)
    }

    private suspend fun ProducerScope<AudioFrame>.enqueuePcm(pcm: ShortArray, length: Int) {
        requireAccess()
        val bytes = ByteArray(length * 2)
        for (i in 0 until length) {
            val sample = pcm[i].toInt()
            bytes[2 * i] = sample.toByte()
            bytes[2 * i + 1] = (sample shr 8).toByte()
        }
        val handedOff = withTimeoutOrNull(MAX_SEND_MILLIS) {
            send(AudioFrame(bytes))
            true
        }
        if (handedOff != true) {
            fail(MicrophoneFailure.CONSUMER_STALLED)
        }
    }

    private fun requireAccess() {
        if (!isForeground()) fail(MicrophoneFailure.NOT_FOREGROUND)
        if (!hasPermission()) fail(MicrophoneFailure.PERMISSION)
    }

    private companion object {
        const val MAX_DURATION_NANOS = 45_000_000_000L
        const val MAX_SEND_MILLIS = 800L
        const val POLL_MILLIS = 8L
    }
}

private const val SAMPLE_RATE = 16_000
private const val PACKET_SAMPLES = SAMPLE_RATE / 5

internal interface Pcm16Recorder {
    fun start()
    fun read(buffer: ShortArray, offset: Int, count: Int): Int
    fun close()
}

private fun permissionProbe(context: Context): () -> Boolean {
    val app = context.applicationContext
    return { app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED }
}

@SuppressLint("MissingPermission") // AndroidPcmMicrophone rechecks before opening, start, read, and handoff.
private fun openAudioRecord(continuous: Boolean): Pcm16Recorder {
    val bytes = AudioRecord.getMinBufferSize(
        SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
    )
    if (bytes <= 0 || bytes > SAMPLE_RATE * 4) fail(MicrophoneFailure.HARDWARE)
    val record = AudioRecord.Builder()
        .setAudioSource(if (continuous) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.VOICE_RECOGNITION)
        .setAudioFormat(
            AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build(),
        )
        .setBufferSizeInBytes(maxOf((bytes + 1) / 2 * 2, PACKET_SAMPLES * 4))
        .build()
    if (record.state != AudioRecord.STATE_INITIALIZED) {
        record.release()
        fail(MicrophoneFailure.HARDWARE)
    }
    // Device support varies; do not make unsupported acoustic effects a
    // prerequisite for recording. Keep their lifetime tied to this recorder.
    val echoCanceler = if (continuous && android.media.audiofx.AcousticEchoCanceler.isAvailable()) {
        runCatching { android.media.audiofx.AcousticEchoCanceler.create(record.audioSessionId) }.getOrNull()
    } else null
    val noiseSuppressor = if (continuous && android.media.audiofx.NoiseSuppressor.isAvailable()) {
        runCatching { android.media.audiofx.NoiseSuppressor.create(record.audioSessionId) }.getOrNull()
    } else null
    runCatching { echoCanceler?.setEnabled(true) }
    runCatching { noiseSuppressor?.setEnabled(true) }
    return object : Pcm16Recorder {
        override fun start() {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) fail(MicrophoneFailure.HARDWARE)
        }

        override fun read(buffer: ShortArray, offset: Int, count: Int): Int {
            // 阻塞读满当前请求。非阻塞读在部分机型上会一直返回 0，stop() 时硬件缓冲里的语音被丢掉。
            return record.read(buffer, offset, count)
        }

        override fun close() {
            try {
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop()
            } finally {
                runCatching { echoCanceler?.release() }
                runCatching { noiseSuppressor?.release() }
                record.release()
            }
        }
    }
}

private fun fail(failure: MicrophoneFailure): Nothing = throw MicrophoneException(failure)
