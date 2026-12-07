package com.aqaraassistant.voice

import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ModelBestAudioCodecTest {

    @Test
    fun roundTripsInt16AndFloat32Pcm() {
        val original = byteArrayOf(
            0x00, 0x00, // 0
            0x00, 0x40, // 16384 (~0.5)
            0x00, 0xC0.toByte(), // -16384 (~-0.5)
        )
        val f32 = ModelBestAudioCodec.pcm16ToFloat32Bytes(original)
        assertEquals(12, f32.size)
        val back = ModelBestAudioCodec.float32BytesToPcm16(f32)
        assertEquals(6, back.size)
        for (i in 0 until 3) {
            val s0 = ((original[i * 2].toInt() and 0xFF) or (original[i * 2 + 1].toInt() shl 8)).toShort().toInt()
            val s1 = ((back[i * 2].toInt() and 0xFF) or (back[i * 2 + 1].toInt() shl 8)).toShort().toInt()
            assertTrue(abs(s0 - s1) <= 2, "sample $i drifted: $s0 -> $s1")
        }
    }

    @Test
    fun decodes48kWavHeaderAndContinuationChunkTo24kPcm16() {
        val state = ModelBestAudioCodec.WavStreamState()
        // 构造 48 kHz 单声道 Int16 WAV，含 48 个样本，下采样至 24 kHz 应输出 24 个样本（48 字节）
        val pcm48k = ByteArray(48 * 2) { idx -> (idx % 127).toByte() }
        val wavHeader = buildWavHeader(pcm48k, sampleRate = 48_000, channels = 1, bitsPerSample = 16, audioFormat = 1)
        val chunk1 = wavHeader + pcm48k
        val out1 = ModelBestAudioCodec.decodeWavOrPcmChunkTo24kPcm16(chunk1, state)
        assertTrue(state.headerParsed)
        assertEquals(48_000, state.sampleRate)
        assertEquals(48, out1.size)

        // 后续无头裸片复用 state 的 48 kHz 状态继续重采样为 24 kHz
        val out2 = ModelBestAudioCodec.decodeWavOrPcmChunkTo24kPcm16(pcm48k, state)
        assertEquals(48, out2.size)
    }

    @Test
    fun encodes24kPcm16ToValid16kMonoWav() {
        val pcm24k = ByteArray(2400 * 2) // 0.1s at 24kHz -> 1600 samples at 16kHz -> 3200 bytes + 44 header
        val wav = ModelBestAudioCodec.encodePcm16ToWav16k(pcm24k, sourceSampleRate = 24_000)
        assertEquals("RIFF", wav.copyOfRange(0, 4).decodeToString())
        assertEquals("WAVE", wav.copyOfRange(8, 12).decodeToString())
        assertEquals(44 + 3200, wav.size)
        val sr = (wav[24].toInt() and 0xFF) or
            ((wav[25].toInt() and 0xFF) shl 8) or
            ((wav[26].toInt() and 0xFF) shl 16) or
            ((wav[27].toInt() and 0xFF) shl 24)
        assertEquals(16_000, sr)
    }

    private fun buildWavHeader(
        pcm: ByteArray,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int,
        audioFormat: Int,
    ): ByteArray {
        val out = ByteArrayOutputStream(44)
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        fun w16(v: Int) { out.write(v and 0xFF); out.write((v ushr 8) and 0xFF) }
        fun w32(v: Int) { out.write(v and 0xFF); out.write((v ushr 8) and 0xFF); out.write((v ushr 16) and 0xFF); out.write((v ushr 24) and 0xFF) }
        out.write("RIFF".toByteArray())
        w32(36 + pcm.size)
        out.write("WAVEfmt ".toByteArray())
        w32(16)
        w16(audioFormat)
        w16(channels)
        w32(sampleRate)
        w32(byteRate)
        w16(blockAlign)
        w16(bitsPerSample)
        out.write("data".toByteArray())
        w32(pcm.size)
        return out.toByteArray()
    }
}
