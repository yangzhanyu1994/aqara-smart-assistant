package com.aqaraassistant.voice

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Volcengine bigmodel_async v3. This is a wire codec, not a live microphone or network client. */
internal object DoubaoAsrWire {
    const val ENDPOINT = "wss://openspeech.bytedance.com/api/v3/sauc/bigmodel_async"
    const val RESOURCE = "volc.seedasr.sauc.duration"
    const val SAMPLE_RATE = 16_000
    const val FRAME_BYTES = 2
    const val MAX_AUDIO_BYTES = SAMPLE_RATE * FRAME_BYTES / 5
    internal const val MAX_RESULT_BYTES = 192 * 1024
    private const val MAX_PACKET_BYTES = MAX_RESULT_BYTES + 64
    private const val MAX_TRANSCRIPT_CHARS = 8_000

    sealed interface Event {
        data class Result(val transcript: String?, val isFinal: Boolean) : Event {
            override fun toString() = "DoubaoAsrResult(isFinal=$isFinal, transcript=[redacted])"
        }
        data class Failure(val providerCode: Int) : Event
    }

    class ProtocolFailure : IOException("Invalid Doubao ASR frame")

    fun configuration(): ByteArray {
        val body = buildJsonObject {
            putJsonObject("audio") {
                put("format", "pcm")
                put("codec", "raw")
                put("rate", SAMPLE_RATE)
                put("bits", 16)
                put("channel", 1)
            }
            putJsonObject("request") {
                put("model_name", "bigmodel")
                put("show_utterances", true)
                put("enable_nonstream", true)
            }
        }
        return request(0x11, 0x11, 1, body.toString().encodeToByteArray())
    }

    /** 16 kHz signed little-endian mono; one packet contains at most 200 ms. */
    fun audio(sequence: Int, pcm: ByteArray, isFinal: Boolean): ByteArray {
        require(sequence >= 2) { "ASR audio sequence must begin at 2" }
        require(pcm.size in FRAME_BYTES..MAX_AUDIO_BYTES && pcm.size % FRAME_BYTES == 0) {
            "ASR audio packet must contain whole PCM samples"
        }
        return request(if (isFinal) 0x23 else 0x21, 0x01, if (isFinal) -sequence else sequence, pcm)
    }

    private fun request(kindAndFlags: Int, encodingAndCompression: Int, sequence: Int, body: ByteArray): ByteArray {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(body) }
        val compressed = bytes.toByteArray()
        return ByteBuffer.allocate(12 + compressed.size)
            .put(0x11.toByte()).put(kindAndFlags.toByte()).put(encodingAndCompression.toByte()).put(0.toByte())
            .putInt(sequence).putInt(compressed.size).put(compressed).array()
    }

    fun response(packet: ByteArray): Event {
        failUnless(packet.size in 8..MAX_PACKET_BYTES)
        val ver = packet[0].u()
        val headerLength = (ver and 15) * 4
        failUnless(ver ushr 4 == 1 && headerLength >= 4 && headerLength <= packet.size - 4)
        val message = packet[1].u()
        val kind = message ushr 4
        val flags = message and 15
        val enc = packet[2].u()
        val b = ByteBuffer.wrap(packet).position(headerLength)
        if (kind == 15) {
            failUnless(b.remaining() >= 8)
            val code = b.int
            val size = b.int
            failUnless(code != 0 && size >= 0 && size == b.remaining())
            // Never decompress or expose the server's free-form error descriptions.
            return Event.Failure(code)
        }
        failUnless(kind == 9 && flags in 0..3 && enc ushr 4 == 1 && (enc and 15) in 0..1)
        if (flags and 1 != 0) {
            failUnless(b.remaining() >= 8)
            val sequence = b.int
            failUnless(if (flags and 2 != 0) sequence < 0 else sequence > 0)
        }
        val size = b.int
        failUnless(size in 1..MAX_RESULT_BYTES && size == b.remaining())
        val payload = ByteArray(size)
        b.get(payload)
        val decoded = try {
            if (enc and 15 == 1) {
                GZIPInputStream(ByteArrayInputStream(payload)).use { it.readNBytes(MAX_RESULT_BYTES + 1) }
            } else payload
        } catch (_: IOException) {
            throw ProtocolFailure()
        }
        failUnless(decoded.size in 1..MAX_RESULT_BYTES)
        val body = try {
            val utf8 = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(decoded))
            Json.parseToJsonElement(utf8.toString()) as? JsonObject ?: throw ProtocolFailure()
        } catch (_: SerializationException) {
            throw ProtocolFailure()
        } catch (_: java.nio.charset.CharacterCodingException) {
            throw ProtocolFailure()
        }
        val status = body["code"]
        if (status != null) {
            val code = (status as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
                ?: throw ProtocolFailure()
            if (code != 0) return Event.Failure(code)
        }
        val result = when (val v = body["result"]) {
            null -> null
            is JsonObject -> v
            is JsonArray -> {
                failUnless(v.size <= 1)
                v.singleOrNull()?.let { it as? JsonObject ?: throw ProtocolFailure() }
            }
            else -> throw ProtocolFailure()
        }
        val value = result?.get("text")
        val transcript = if (value == null) null else {
            val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw ProtocolFailure()
            failUnless(text.length <= MAX_TRANSCRIPT_CHARS)
            text.takeIf { it.isNotBlank() }
        }
        return Event.Result(transcript, flags and 2 != 0)
    }

    private fun Byte.u() = toInt() and 0xff
    private fun failUnless(ok: Boolean) { if (!ok) throw ProtocolFailure() }
}
