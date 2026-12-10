package com.aqaraassistant.app.voice

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AndroidPcmMicrophoneTest {
    @Test fun finishBeforeCollectAndPermissionDenialNeverOpenHardware() = runTest {
        var opened = 0
        val mic = AndroidPcmMicrophone({ false }, { true }, { opened++; Fake() },
            StandardTestDispatcher(testScheduler), { 0 })
        val silent = mic.newTurn()
        silent.finishInput()
        assertTrue(silent.frames.toList().isEmpty())
        val blocked = mic.newTurn()
        assertEquals(MicrophoneFailure.PERMISSION, assertFailsWith<MicrophoneException> {
            blocked.frames.toList()
        }.failure)
        assertEquals(0, opened)
    }

    @Test fun sendsLittleEndianSamplesAndFlushesShortTailAfterClosing() = runTest {
        val device = Fake()
        val mic = AndroidPcmMicrophone({ true }, { true }, { device },
            StandardTestDispatcher(testScheduler), { 0 })
        val turn = mic.newTurn()
        device.source = { data, offset, _ ->
            shortArrayOf(0x1234.toShort(), (-2).toShort(), 1).copyInto(data, offset)
            turn.finishInput()
            3
        }
        val packets = turn.frames.toList()
        assertTrue(device.closed)
        assertContentEquals(byteArrayOf(0x34,0x12,0xfe.toByte(),0xff.toByte(),1,0), packets.single().bytes)
        assertEquals(MicrophoneFailure.REUSED, assertFailsWith<MicrophoneException> {
            turn.frames.toList()
        }.failure)
    }

    @Test fun cancelReleasesTheRecorderAndPreventsConcurrentCapture() = runTest {
        val device = Fake()
        val mic = AndroidPcmMicrophone({ true }, { true }, { device },
            StandardTestDispatcher(testScheduler), { 0 })
        val active = launch { mic.newTurn().frames.collect() }
        runCurrent()
        assertTrue(device.started)
        assertFalse(device.closed)
        assertEquals(MicrophoneFailure.BUSY, assertFailsWith<MicrophoneException> {
            mic.newTurn().frames.toList()
        }.failure)
        active.cancelAndJoin()
        assertTrue(device.closed)
    }

    @Test fun foregroundLossDiscardsUnsentSamplesAndCloses() = runTest {
        var foreground = true
        val device = Fake()
        device.source = { data, offset, _ ->
            data[offset] = 42
            foreground = false
            1
        }
        val mic = AndroidPcmMicrophone({ true }, { foreground }, { device },
            StandardTestDispatcher(testScheduler), { 0 })
        var emitted = false
        assertEquals(MicrophoneFailure.NOT_FOREGROUND, assertFailsWith<MicrophoneException> {
            mic.newTurn().frames.collect { emitted = true }
        }.failure)
        assertFalse(emitted)
        assertTrue(device.closed)
    }

    @Test fun invalidReadFailsClosedAndReleasesHardware() = runTest {
        val device = Fake()
        device.source = { _, _, _ -> -6 }
        val mic = AndroidPcmMicrophone({ true }, { true }, { device },
            StandardTestDispatcher(testScheduler), { 0 })
        assertEquals(MicrophoneFailure.HARDWARE, assertFailsWith<MicrophoneException> {
            mic.newTurn().frames.toList()
        }.failure)
        assertTrue(device.closed)
    }

    @Test fun continuousCallKeepsCapturingPastSingleTurnLimit() = runTest {
        var now = 0L
        var reads = 0
        val device = Fake()
        val mic = AndroidPcmMicrophone({ true }, { true }, { device },
            StandardTestDispatcher(testScheduler), { now })
        val turn = mic.newTurn(continuous = true)
        device.source = { data, offset, count ->
            data.fill(12, offset, offset + count)
            reads++
            now = 46_000_000_000L
            if (reads == 2) turn.finishInput()
            count
        }
        assertEquals(2, turn.frames.toList().size)
        assertTrue(device.closed)
    }

    @Test fun ordinaryTurnStillStopsAtRecordingLimit() = runTest {
        var now = 0L
        val device = Fake()
        val mic = AndroidPcmMicrophone({ true }, { true }, { device },
            StandardTestDispatcher(testScheduler), { now })
        device.source = { data, offset, count ->
            data.fill(12, offset, offset + count)
            now = 46_000_000_000L
            count
        }
        assertEquals(1, mic.newTurn().frames.toList().size)
        assertTrue(device.closed)
    }

    private class Fake : Pcm16Recorder {
        var started = false
        var closed = false
        var source: (ShortArray, Int, Int) -> Int = { _, _, _ -> 0 }
        override fun start() { started = true }
        override fun read(buffer: ShortArray, offset: Int, count: Int) = source(buffer, offset, count)
        override fun close() { closed = true }
    }
}
