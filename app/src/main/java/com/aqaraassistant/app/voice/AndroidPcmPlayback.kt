package com.aqaraassistant.app.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.aqaraassistant.voice.AudioFrame
import com.aqaraassistant.voice.PlaybackOutput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Raw PCM only: 24 kHz, mono, signed 16-bit samples in little-endian byte order. */
class AndroidPcmPlayback internal constructor(
    private val newTrack: () -> PcmTrack,
    private val dispatcher: CoroutineDispatcher,
) : PlaybackOutput, AutoCloseable {
    constructor() : this(::openAudioTrack, Dispatchers.IO)

    private val lock = Any()
    private val sessions = mutableSetOf<Sink>()
    private var closed = false

    override fun open(): PlaybackOutput.Session = synchronized(lock) {
        check(!closed) { "PCM output has been closed" }
        check(sessions.size < MAX_SESSIONS) { "Too many PCM playback sessions" }
        Sink().also { sessions.add(it) }
    }

    override fun close() {
        val active = synchronized(lock) {
            closed = true
            sessions.toList()
        }
        active.forEach { it.abort() }
    }

    private inner class Sink : PlaybackOutput.Session {
        private val gate = Any()
        private val wake = Channel<Unit>(Channel.CONFLATED)
        private val done = CompletableDeferred<Unit>()
        private var queue: ByteArray? = null
        private var offset = 0
        private var queued = 0
        private var track: PcmTrack? = null
        private var started = false
        private var ended = false
        private var terminal = false
        private var failure: Exception? = null

        override fun enqueue(frame: AudioFrame) {
            var launchPump = false
            var result: Result<Unit>? = null
            synchronized(gate) {
                failure?.let { throw it }
                check(!terminal && !ended) { "PCM session is not accepting audio" }
                if (frame.bytes.isEmpty()) return
                if (frame.bytes.size > MAX_CHUNK_BYTES || frame.bytes.size > MAX_QUEUE_BYTES - queued) {
                    result = finishLocked(IllegalStateException("PCM playback buffer limit exceeded"))
                } else {
                    val data = queue ?: ByteArray(MAX_QUEUE_BYTES).also { queue = it }
                    val start = (offset + queued) % data.size
                    val first = minOf(data.size - start, frame.bytes.size)
                    frame.bytes.copyInto(data, start, 0, first)
                    frame.bytes.copyInto(data, 0, first)
                    queued += frame.bytes.size
                    launchPump = !started
                    started = true
                }
            }
            result?.let {
                completeDrain(it)
                it.getOrThrow()
            }
            if (launchPump) CoroutineScope(dispatcher).launch { pump() }
            wake.trySend(Unit)
        }

        override suspend fun drain() {
            val result = synchronized(gate) {
                if (terminal) null else {
                    ended = true
                    if (started) null else finishLocked(null)
                }
            }
            result?.let { completeDrain(it) }
            wake.trySend(Unit)
            try {
                done.await()
            } catch (error: CancellationException) {
                abort()
                throw error
            }
        }

        override fun abort() {
            val result = synchronized(gate) {
                if (terminal) null else finishLocked(CancellationException("PCM playback aborted"))
            }
            result?.let { completeDrain(it) }
        }

        private fun completeDrain(result: Result<Unit>) {
            result.fold(
                onSuccess = { done.complete(Unit) },
                onFailure = { done.completeExceptionally(it) },
            )
        }

        // Called only under gate; serializes teardown with play(), writes and head queries.
        // Complete done only after leaving gate: a resumed host can acquire its own lock.
        private fun finishLocked(error: Exception?): Result<Unit> {
            terminal = true
            failure = error
            queue = null
            queued = 0
            val old = track
            track = null
            old?.let { disposeTrack(it) }
            synchronized(lock) { sessions.remove(this) }
            wake.close()
            return if (error == null) Result.success(Unit) else Result.failure(error)
        }

        private suspend fun pump() {
            try {
                if (synchronized(gate) { terminal }) return
                // Build outside gate: if abort wins during creation, this track never starts.
                val fresh = newTrack()
                synchronized(gate) {
                    if (terminal) {
                        disposeTrack(fresh)
                        return
                    }
                    track = fresh
                }

                val samples = ShortArray(WRITE_FRAMES)
                var playing = false
                var submitted = 0L
                var previousHead = 0L
                var consumed = 0L
                var lastProgress = System.nanoTime()
                while (true) {
                    var result: Result<Unit>? = null
                    val idle = synchronized(gate) {
                        if (terminal) return
                        val count = minOf(samples.size, queued / FRAME_BYTES)
                        if (count != 0) {
                            val data = checkNotNull(queue)
                            for (i in 0 until count) {
                                val low = (offset + i * FRAME_BYTES) % data.size
                                val high = (low + 1) % data.size
                                samples[i] = ((data[low].toInt() and 0xff) or
                                    (data[high].toInt() shl 8)).toShort()
                            }
                            val written = fresh.write(samples, count)
                            check(written in 0..count) { "AudioTrack write failed: $written" }
                            if (written != 0) {
                                val bytes = written * FRAME_BYTES
                                offset = (offset + bytes) % data.size
                                queued -= bytes
                                submitted += written
                                lastProgress = System.nanoTime()
                                if (!playing) {
                                    fresh.play()
                                    playing = true
                                }
                            }
                        }
                        if (playing) {
                            val head = fresh.playedFrames().toLong() and HEAD_MASK
                            val advanced = (head - previousHead) and HEAD_MASK
                            check(advanced <= submitted - consumed) { "AudioTrack frame counter moved unexpectedly" }
                            consumed += advanced
                            previousHead = head
                            if (advanced != 0L) lastProgress = System.nanoTime()
                        }
                        if (ended && queued == 1) error("PCM stream ended with an incomplete sample")
                        if (ended && queued == 0 && consumed == submitted) {
                            result = finishLocked(null)
                            return@synchronized true
                        }
                        val caughtUp = queued < FRAME_BYTES && consumed == submitted
                        check(caughtUp || System.nanoTime() - lastProgress < STALL_NANOS) {
                            "AudioTrack stopped making progress"
                        }
                        caughtUp
                    }
                    result?.let {
                        completeDrain(it)
                        return
                    }
                    if (idle) {
                        wake.receiveCatching()
                        lastProgress = System.nanoTime()
                    } else {
                        delay(POLL_MILLIS)
                    }
                }
            } catch (error: Exception) {
                val result = synchronized(gate) { if (terminal) null else finishLocked(error) }
                result?.let { completeDrain(it) }
            } finally {
                abort()
            }
        }
    }
}

internal interface PcmTrack {
    fun write(samples: ShortArray, count: Int): Int
    fun play()
    fun playedFrames(): Int
    fun pause()
    fun flush()
    fun release()
}

private const val SAMPLE_RATE = 24_000
private const val FRAME_BYTES = 2
private const val WRITE_FRAMES = 480
private const val MAX_CHUNK_BYTES = 128 * 1024
private const val MAX_QUEUE_BYTES = SAMPLE_RATE * FRAME_BYTES * 20
private const val MAX_SESSIONS = 2
private const val POLL_MILLIS = 5L
private const val STALL_NANOS = 5_000_000_000L
private const val HEAD_MASK = 0xffff_ffffL

private fun disposeTrack(track: PcmTrack) {
    try {
        track.pause()
    } catch (_: Exception) {
        // A dead or uninitialized track may reject pause; still attempt flush and release.
    }
    try {
        track.flush()
    } catch (_: Exception) {
    }
    try {
        track.release()
    } catch (_: Exception) {
    }
}

private fun openAudioTrack(): PcmTrack {
    val minBytes = AudioTrack.getMinBufferSize(
        SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
    )
    check(minBytes > 0) { "AudioTrack does not support 24 kHz mono PCM: $minBytes" }
    val audio = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
        )
        .setTransferMode(AudioTrack.MODE_STREAM)
        .setBufferSizeInBytes(maxOf((minBytes + 1) / FRAME_BYTES * FRAME_BYTES, WRITE_FRAMES * FRAME_BYTES))
        .build()
    val handle = object : PcmTrack {
        override fun write(samples: ShortArray, count: Int): Int =
            audio.write(samples, 0, count, AudioTrack.WRITE_NON_BLOCKING)
        override fun play() = audio.play()
        override fun playedFrames(): Int = audio.playbackHeadPosition
        override fun pause() = audio.pause()
        override fun flush() = audio.flush()
        override fun release() = audio.release()
    }
    try {
        check(audio.state == AudioTrack.STATE_INITIALIZED) { "AudioTrack failed to initialize" }
        // Android 13+: even a very short response must start without filling the buffer.
        audio.setStartThresholdInFrames(1)
        return handle
    } catch (error: Exception) {
        disposeTrack(handle)
        throw error
    }
}
