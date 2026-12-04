package com.aqaraassistant.voice

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs

class DoubaoAsrWireTest {
    private val wire = DoubaoAsrWire

    @Test fun configurationUsesFixedPcmAndOfficialHostWithoutCredentials() {
        val packet = wire.configuration()
        val b = ByteBuffer.wrap(packet)
        assertEquals(0x11111100, b.int)
        assertEquals(1, b.int)
        assertEquals(b.remaining() - 4, b.int)
        val json = GZIPInputStream(packet.inputStream(12, packet.size - 12)).readBytes().decodeToString()
        assertEquals("wss://openspeech.bytedance.com/api/v3/sauc/bigmodel_async", wire.ENDPOINT)
        assertEquals("volc.seedasr.sauc.duration", wire.RESOURCE)
        assertEquals(true, json.contains("\"rate\":16000") && json.contains("\"channel\":1"))
        assertFalse(json.contains("api_key") || json.contains("uid"))
    }

    @Test fun audioHasBigEndianSequenceAndExactlyOneTerminalMarker() {
        val pcm = byteArrayOf(12, 0, 24, 0)
        val interim = wire.audio(2, pcm, false)
        val final = wire.audio(3, pcm, true)
        assertEquals(0x21, interim[1].toInt())
        assertEquals(0x23, final[1].toInt())
        assertEquals(2, ByteBuffer.wrap(interim, 4, 4).int)
        assertEquals(-3, ByteBuffer.wrap(final, 4, 4).int)
        assertContentEquals(pcm, GZIPInputStream(final.inputStream(12, final.size - 12)).readBytes())
        assertFailsWith<IllegalArgumentException> { wire.audio(1, pcm, false) }
        assertFailsWith<IllegalArgumentException> { wire.audio(2, byteArrayOf(1), false) }
        assertFailsWith<IllegalArgumentException> { wire.audio(2, ByteArray(wire.MAX_AUDIO_BYTES + 2), false) }
    }

    @Test fun distinguishesPartialAndFinalIncludingAnEmptyAcknowledgement() {
        assertEquals(DoubaoAsrWire.Event.Result(null, false), wire.response(frame(1, """{"audio_info":{}}""")))
        assertEquals(DoubaoAsrWire.Event.Result("测试", false),
            wire.response(frame(1, """{"result":{"text":"测试"}}""")))
        val result = assertIs<DoubaoAsrWire.Event.Result>(
            wire.response(frame(3, """{"result":{"text":"合成测试","utterances":[]}}""", compressed = true))
        )
        assertEquals(DoubaoAsrWire.Event.Result("合成测试", true), result)
        assertFalse(result.toString().contains("合成测试"))
        assertEquals(DoubaoAsrWire.Event.Result(null, true), wire.response(frame(2, """{"result":[]}""")))
    }

    @Test fun exposesOnlyNumericVendorFailure() {
        val raw = "provider details".encodeToByteArray()
        val b = ByteBuffer.allocate(12+raw.size).putInt(0x11f01000).putInt(45000001).putInt(raw.size).put(raw).array()
        assertEquals(DoubaoAsrWire.Event.Failure(45000001), wire.response(b))
        assertEquals(DoubaoAsrWire.Event.Failure(12), wire.response(frame(1, """{"code":12,"message":"private"}""")))
    }

    @Test fun rejectsMalformedLengthsUnknownFlagsAndAmbiguousResultLists() {
        assertFailsWith<DoubaoAsrWire.ProtocolFailure> { wire.response(frame(1, "{}").copyOf(11)) }
        assertFailsWith<DoubaoAsrWire.ProtocolFailure> { wire.response(frame(7, "{}")) }
        assertFailsWith<DoubaoAsrWire.ProtocolFailure> { wire.response(frame(1, """{"result":[{"text":"A"},{"text":"B"}]}""")) }
        assertFailsWith<DoubaoAsrWire.ProtocolFailure> { wire.response(frame(1, """{"result":{"text":true}}""")) }
        assertFailsWith<DoubaoAsrWire.ProtocolFailure> { wire.response(frame(1, """{"code":"0"}""")) }
    }

    @Test fun rejectsOversizedInflatedPayloadEvenWhenWireBytesAreSmall() {
        val payload = " ".repeat(wire.MAX_RESULT_BYTES + 1)
        val compressed = frame(1, payload, compressed = true)
        assertEquals(true, compressed.size < 4096)
        assertFailsWith<DoubaoAsrWire.ProtocolFailure> { wire.response(compressed) }
    }

    private fun frame(flags: Int, json: String, compressed: Boolean = false): ByteArray {
        val raw = json.encodeToByteArray()
        val bytes = ByteArrayOutputStream()
        val data = if (compressed) {
            GZIPOutputStream(bytes).use { it.write(raw) }
            bytes.toByteArray()
        } else raw
        val hasSeq = flags and 1 != 0
        val b = ByteBuffer.allocate((if (hasSeq) 12 else 8) + data.size)
            .put(0x11.toByte()).put((0x90 or flags).toByte()).put((if (compressed) 0x11 else 0x10).toByte()).put(0.toByte())
        if (hasSeq) b.putInt(if (flags and 2 != 0) -4 else 4)
        return b.putInt(data.size).put(data).array()
    }
}
