package com.aqaraassistant.voice

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

class ModelBestStreamingTtsTest {

    @Test
    fun synthesizesSseWavChunksInto24kPcmFrames() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val rawPcm1 = byteArrayOf(1, 0, 2, 0, 3, 0, 4, 0)
            val wavChunk1 = wavHeader24kMono16(rawPcm1.size) + rawPcm1
            val rawPcm2 = byteArrayOf(5, 0, 6, 0)
            val b1 = Base64.getEncoder().encodeToString(wavChunk1)
            val b2 = Base64.getEncoder().encodeToString(rawPcm2)
            val sseBody = """
                event: speech.audio.delta
                data: {"type":"speech.audio.delta","audio":"$b1"}

                event: speech.audio.delta
                data: {"type":"speech.audio.delta","audio":"$b2"}

                event: speech.audio.done
                data: {"type":"speech.audio.done","usage":{"output_tokens":10}}

            """.trimIndent() + "\n"

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "text/event-stream; charset=utf-8")
                    .setBody(sseBody),
            )

            val tts = ModelBestStreamingTts(
                keys = { "mb-test-key" },
                model = "VoxCPM2",
                voice = "default",
                stylePrefix = "(温柔、语速平缓)",
                endpoint = server.url("/v1/audio/speech").toString(),
            )
            val frames = tts.synthesize("客厅主灯已打开").toList()
            assertEquals(2, frames.size)
            assertEquals(rawPcm1.toList(), frames[0].bytes.toList())
            assertEquals(rawPcm2.toList(), frames[1].bytes.toList())

            val recorded = server.takeRequest()
            assertEquals("Bearer mb-test-key", recorded.getHeader("Authorization"))
            val reqBody = recorded.body.readUtf8()
            assertTrue(reqBody.contains("\"model\":\"VoxCPM2\""))
            assertTrue(reqBody.contains("(温柔、语速平缓)客厅主灯已打开"))
            assertTrue(reqBody.contains("\"response_format\":\"wav\""))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun mapsHttp401ToMissingCredentials() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(401).setBody("unauthorized"))
            val tts = ModelBestStreamingTts(
                keys = { "bad-key" },
                endpoint = server.url("/v1/audio/speech").toString(),
            )
            val ex = assertFailsWith<DoubaoTtsException> {
                tts.synthesize("你好").toList()
            }
            assertEquals(DoubaoTtsFailure.MISSING_CREDENTIALS, ex.reason)
        } finally {
            server.shutdown()
        }
    }

    private fun wavHeader24kMono16(dataLen: Int): ByteArray {
        val header = ByteArray(44)
        "RIFF".toByteArray().copyInto(header, 0)
        writeLe32(header, 4, 36 + dataLen)
        "WAVEfmt ".toByteArray().copyInto(header, 8)
        writeLe32(header, 16, 16)
        header[20] = 1; header[21] = 0 // PCM
        header[22] = 1; header[23] = 0 // mono
        writeLe32(header, 24, 24_000)
        writeLe32(header, 28, 48_000)
        header[32] = 2; header[33] = 0
        header[34] = 16; header[35] = 0
        "data".toByteArray().copyInto(header, 36)
        writeLe32(header, 40, dataLen)
        return header
    }

    private fun writeLe32(dst: ByteArray, offset: Int, value: Int) {
        dst[offset] = (value and 0xFF).toByte()
        dst[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        dst[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        dst[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }
}
