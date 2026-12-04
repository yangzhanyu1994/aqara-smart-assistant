package com.aqaraassistant.voice

import java.nio.ByteBuffer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DoubaoRealtimeAsrTest {
    @Test fun configPrecedesAudioAndFinalOnlyFollowsOneTerminalPacket() = runTest {
        val fake = Fake()
        val client = DoubaoRealtimeAsr({ "fixture-key" }, { fake }, 500)
        val turn = client.recognizeEvents(flowOf(AudioFrame(byteArrayOf(1, 0)), AudioFrame(byteArrayOf(2, 0))))
        assertTrue(fake.writes.isEmpty())
        val events = turn.toList()
        assertEquals(listOf(0x11, 0x21, 0x23), fake.writes)
        assertEquals(listOf(DoubaoAsrEvent("测", false), DoubaoAsrEvent("测试", true)), events)
        assertTrue(fake.cancelled)
        assertFalse(events.last().toString().contains("测试"))
    }

    @Test fun cancellationReleasesConnectionWhileAwaitingFinal() = runTest {
        val fake = Fake(final = false)
        val client = DoubaoRealtimeAsr({ "fixture-key" }, { fake }, 8000)
        val worker = launch { client.recognizeEvents(flowOf(AudioFrame(byteArrayOf(1, 0)))).collect() }
        runCurrent()
        assertEquals(listOf(0x11, 0x23), fake.writes)
        worker.cancelAndJoin()
        assertTrue(fake.cancelled)
    }

    @Test fun timeoutDoesNotInventAResultAndReleasesConnection() = runTest {
        val fake = Fake(final = false)
        val client = DoubaoRealtimeAsr({ "fixture-key" }, { fake }, 40)
        val error = assertFailsWith<DoubaoAsrException> {
            client.recognizeEvents(flowOf(AudioFrame(byteArrayOf(1, 0)))).toList()
        }
        assertEquals(DoubaoAsrFailure.TIMEOUT, error.reason)
        assertTrue(fake.cancelled)
    }

    @Test fun rejectsMissingKeyWithoutTransportAndEmptyTurnWithoutAudioWrite() = runTest {
        val fake = Fake()
        val missing = DoubaoRealtimeAsr({ null }, { error("should never connect") }, 200)
        assertEquals(DoubaoAsrFailure.MISSING_KEY,
            assertFailsWith<DoubaoAsrException> { missing.recognizeEvents(emptyFlow()).toList() }.reason)
        val noAudio = DoubaoRealtimeAsr({ "fixture-key" }, { fake }, 200)
        assertEquals(DoubaoAsrFailure.INVALID_AUDIO,
            assertFailsWith<DoubaoAsrException> { noAudio.recognizeEvents(emptyFlow()).toList() }.reason)
        assertEquals(listOf(0x11), fake.writes)
        assertTrue(fake.cancelled)
    }

    private class Fake(private val final: Boolean = true) : DoubaoAsrSession {
        val writes = mutableListOf<Int>()
        var cancelled = false
        private val results = Channel<ByteArray>(8)
        override suspend fun ready() = Unit

        override fun write(bytes: ByteArray) {
            val marker = bytes[1].toInt()
            writes += marker
            when (marker) {
                0x11 -> check(results.trySend(serverFrame(0, "{}")).isSuccess)
                0x21 -> check(results.trySend(serverFrame(0, """{"result":{"text":"测"}}""")).isSuccess)
                0x23 -> if (final) check(results.trySend(serverFrame(2, """{"result":{"text":"测试"}}""")).isSuccess)
            }
        }

        override suspend fun incoming() = results.receive()
        override fun cancel() { cancelled = true; results.cancel() }

        private fun serverFrame(flags: Int, message: String): ByteArray {
            val body = message.encodeToByteArray()
            return ByteBuffer.allocate(body.size + 8)
                .put(0x11.toByte()).put((0x90 or flags).toByte()).put(0x10.toByte()).put(0.toByte())
                .putInt(body.size).put(body).array()
        }
    }
}
