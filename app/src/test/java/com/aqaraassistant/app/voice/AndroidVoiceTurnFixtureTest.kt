package com.aqaraassistant.app.voice

import com.aqaraassistant.voice.AudioFrame
import com.aqaraassistant.voice.DeviceExecutor
import com.aqaraassistant.voice.DeviceOutcome
import com.aqaraassistant.voice.StreamingStt
import com.aqaraassistant.voice.StreamingTts
import com.aqaraassistant.voice.Transcript
import com.aqaraassistant.voice.VoiceHost
import com.aqaraassistant.voice.VoiceResolution
import com.aqaraassistant.voice.VoiceResolver
import com.aqaraassistant.voice.VoiceState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Device-free: actual Android-side adapters with fake physical handles and provider flows. */
@OptIn(ExperimentalCoroutinesApi::class)
class AndroidVoiceTurnFixtureTest {
    @Test fun explicitlyFinishingCaptureProducesOneReplyAndDrainsPlayback() = runTest {
        val fixture = Fixture(this, advancePlayback = true)
        val id = fixture.host.start(fixture.turn.frames)
        runCurrent()
        assertIs<VoiceState.Listening>(fixture.host.state.value)
        fixture.turn.finishInput()
        advanceTimeBy(12)
        runCurrent()

        assertEquals(listOf("测试问题"), fixture.resolverInputs)
        assertEquals(listOf("测试回答"), fixture.synthInputs)
        assertContentEquals(byteArrayOf(0x34, 0x12, 0xfe.toByte(), 0xff.toByte()), fixture.received.single())
        assertEquals(listOf(1.toShort(), (-1).toShort()), fixture.track.samples)
        assertTrue(fixture.mic.released)
        assertTrue(fixture.track.released)
        assertEquals(VoiceState.Completed(id, null), fixture.host.state.value)
        assertEquals(0, fixture.deviceCalls)
        fixture.playback.close()
    }

    @Test fun interruptDuringPlaybackFlushesAndNeverReportsCompletion() = runTest {
        val fixture = Fixture(this, advancePlayback = false)
        val id = fixture.host.start(fixture.turn.frames)
        runCurrent()
        fixture.turn.finishInput()
        advanceTimeBy(12)
        runCurrent()
        assertIs<VoiceState.Speaking>(fixture.host.state.value)
        assertTrue(fixture.track.started)
        assertFalse(fixture.track.released)

        fixture.host.interrupt()
        advanceTimeBy(20)
        runCurrent()
        assertEquals(VoiceState.Interrupted(id), fixture.host.state.value)
        assertTrue(fixture.track.paused && fixture.track.flushed && fixture.track.released)
        assertTrue(fixture.mic.released)
        assertEquals(listOf("测试回答"), fixture.synthInputs)
        assertEquals(0, fixture.deviceCalls)
        fixture.playback.close()
    }

    private class Fixture(scope: TestScope, advancePlayback: Boolean) {
        val mic = Microphone()
        val track = Track(advancePlayback)
        private val dispatcher = StandardTestDispatcher(scope.testScheduler)
        val playback = AndroidPcmPlayback({ track }, dispatcher)
        val turn = AndroidPcmMicrophone({ true }, { true }, { mic }, dispatcher,
            { scope.testScheduler.currentTime * 1_000_000 }).newTurn()

        val received = mutableListOf<ByteArray>()
        val resolverInputs = mutableListOf<String>()
        val synthInputs = mutableListOf<String>()
        var deviceCalls = 0
        val host = VoiceHost(
            scope = scope,
            stt = StreamingStt { input ->
                flow {
                    input.collect { received += it.bytes.copyOf() }
                    emit(Transcript.Final("测试问题"))
                }
            },
            resolver = VoiceResolver { transcript ->
                resolverInputs += transcript
                VoiceResolution.Reply("测试回答")
            },
            executor = DeviceExecutor {
                deviceCalls++
                DeviceOutcome.REJECTED
            },
            tts = StreamingTts { text ->
                synthInputs += text
                flowOf(AudioFrame(byteArrayOf(1, 0, 0xff.toByte(), 0xff.toByte())))
            },
            output = playback,
        )
    }

    private class Microphone : Pcm16Recorder {
        private var delivered = false
        var released = false
        override fun start() = Unit
        override fun read(buffer: ShortArray, offset: Int, count: Int): Int {
            if (delivered) return 0
            delivered = true
            buffer[offset] = 0x1234.toShort()
            buffer[offset+1] = (-2).toShort()
            return 2
        }
        override fun close() { released = true }
    }

    private class Track(private val advance: Boolean) : PcmTrack {
        val samples = mutableListOf<Short>()
        var started = false
        var paused = false
        var flushed = false
        var released = false
        override fun write(samples: ShortArray, count: Int): Int {
            check(!released)
            for (i in 0 until count) this.samples += samples[i]
            return count
        }
        override fun play() { started = true }
        override fun playedFrames() = if (advance && started) samples.size else 0
        override fun pause() { paused = true }
        override fun flush() { flushed = true }
        override fun release() { released = true }
    }
}
