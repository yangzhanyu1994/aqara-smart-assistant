package com.aqaraassistant.voice

import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/**
 * 面壁智能（ModelBest）语音接口与 Android 音轨之间的音频格式转换与重采样工具：
 * - 上行麦克风：16 kHz 单声道 Int16 PCM <-> 16 kHz 单声道 Float32 PCM
 * - 下行 TTS / Realtime：支持带 RIFF/WAVE 头（PCM16 / Float32）或裸 PCM 分片解码并重采样至 24 kHz 单声道 Int16 PCM
 * - `minicpm-o5-realtime` FC 双工参考音色：支持编码为标准 16 kHz 单声道 WAV
 */
object ModelBestAudioCodec {
    const val INPUT_SAMPLE_RATE_HZ = 16_000
    const val OUTPUT_SAMPLE_RATE_HZ = 24_000

    class WavStreamState(
        var sampleRate: Int = OUTPUT_SAMPLE_RATE_HZ,
        var channels: Int = 1,
        var bitsPerSample: Int = 16,
        var isFloat: Boolean = false,
        var headerParsed: Boolean = false,
    )

    /** 将 16-bit 小端 PCM 字节流转为 IEEE-754 32-bit float 小端 PCM 字节流（范围 [-1.0, 1.0]）。 */
    fun pcm16ToFloat32Bytes(pcm16Le: ByteArray): ByteArray {
        val sampleCount = pcm16Le.size / 2
        if (sampleCount <= 0) return ByteArray(0)
        val out = ByteArray(sampleCount * 4)
        for (i in 0 until sampleCount) {
            val lo = pcm16Le[i * 2].toInt() and 0xFF
            val hi = pcm16Le[i * 2 + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort()
            val f = (sample.toFloat() / 32768.0f).coerceIn(-1.0f, 1.0f)
            val bits = java.lang.Float.floatToRawIntBits(f)
            out[i * 4] = (bits and 0xFF).toByte()
            out[i * 4 + 1] = ((bits ushr 8) and 0xFF).toByte()
            out[i * 4 + 2] = ((bits ushr 16) and 0xFF).toByte()
            out[i * 4 + 3] = ((bits ushr 24) and 0xFF).toByte()
        }
        return out
    }

    /** 将 IEEE-754 32-bit float 小端 PCM 字节流量化为 16-bit 小端 PCM 字节流。 */
    fun float32BytesToPcm16(float32Le: ByteArray): ByteArray {
        val sampleCount = float32Le.size / 4
        if (sampleCount <= 0) return ByteArray(0)
        val out = ByteArray(sampleCount * 2)
        for (i in 0 until sampleCount) {
            val bits = (float32Le[i * 4].toInt() and 0xFF) or
                ((float32Le[i * 4 + 1].toInt() and 0xFF) shl 8) or
                ((float32Le[i * 4 + 2].toInt() and 0xFF) shl 16) or
                ((float32Le[i * 4 + 3].toInt() and 0xFF) shl 24)
            val f = java.lang.Float.intBitsToFloat(bits)
            val safe = if (f.isFinite()) f.coerceIn(-1.0f, 1.0f) else 0.0f
            val s = (safe * 32767.0f).roundToInt().coerceIn(-32768, 32767)
            out[i * 2] = (s and 0xFF).toByte()
            out[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        return out
    }

    /** 生成 1 秒 16 kHz 单声道 Float32 静音 Unit（16,000 采样点 = 64,000 字节）。 */
    fun silence16kFloat32Unit(): ByteArray = ByteArray(INPUT_SAMPLE_RATE_HZ * 4)

    /**
     * 解码单条音频分片（可能带 RIFF/WAVE 头，也可能是续传裸 PCM 字节）并输出 24 kHz 单声道 Int16 PCM。
     */
    fun decodeWavOrPcmChunkTo24kPcm16(
        chunk: ByteArray,
        state: WavStreamState,
        defaultFloat32: Boolean = false,
    ): ByteArray {
        if (chunk.isEmpty()) return ByteArray(0)
        var dataStart = 0
        var dataEnd = chunk.size
        if (hasRiffWaveHeader(chunk)) {
            val parsed = parseRiffWave(chunk, state)
            dataStart = parsed.first
            dataEnd = parsed.second
        } else if (!state.headerParsed) {
            state.sampleRate = OUTPUT_SAMPLE_RATE_HZ
            state.channels = 1
            state.bitsPerSample = if (defaultFloat32) 32 else 16
            state.isFloat = defaultFloat32
        }

        val payloadLen = (dataEnd - dataStart).coerceAtLeast(0)
        if (payloadLen == 0) return ByteArray(0)

        // 常见快路径：已是 24 kHz 单声道 Int16 PCM，零额外重采样开销
        if (!state.isFloat && state.bitsPerSample == 16 &&
            state.channels == 1 && state.sampleRate == OUTPUT_SAMPLE_RATE_HZ
        ) {
            val evenLen = payloadLen - (payloadLen % 2)
            return if (evenLen == 0) ByteArray(0) else chunk.copyOfRange(dataStart, dataStart + evenLen)
        }

        val monoFloat = decodeToMonoFloat(
            bytes = chunk,
            start = dataStart,
            end = dataEnd,
            channels = state.channels.coerceAtLeast(1),
            bitsPerSample = state.bitsPerSample,
            isFloat = state.isFloat,
        )
        if (monoFloat.isEmpty()) return ByteArray(0)

        val resampled = if (state.sampleRate > 0 && state.sampleRate != OUTPUT_SAMPLE_RATE_HZ) {
            resampleLinear(monoFloat, state.sampleRate, OUTPUT_SAMPLE_RATE_HZ)
        } else {
            monoFloat
        }
        return floatArrayToPcm16Le(resampled)
    }

    /** 将给定采样率的单声道 Int16 PCM 重采样并封装为 16 kHz 单声道标准 WAV（44 字节头 + PCM16）。 */
    fun encodePcm16ToWav16k(
        pcm16Le: ByteArray,
        sourceSampleRate: Int = OUTPUT_SAMPLE_RATE_HZ,
    ): ByteArray {
        val pcm16k = if (sourceSampleRate == INPUT_SAMPLE_RATE_HZ) {
            val even = pcm16Le.size - (pcm16Le.size % 2)
            pcm16Le.copyOf(even)
        } else {
            val mono = decodeToMonoFloat(
                bytes = pcm16Le,
                start = 0,
                end = pcm16Le.size,
                channels = 1,
                bitsPerSample = 16,
                isFloat = false,
            )
            val down = resampleLinear(mono, sourceSampleRate.coerceAtLeast(1), INPUT_SAMPLE_RATE_HZ)
            floatArrayToPcm16Le(down)
        }
        return writeWavHeader(pcm16k, sampleRate = INPUT_SAMPLE_RATE_HZ, channels = 1, bitsPerSample = 16)
    }

    private fun hasRiffWaveHeader(bytes: ByteArray): Boolean =
        bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() && bytes[11] == 'E'.code.toByte()

    private fun parseRiffWave(bytes: ByteArray, state: WavStreamState): Pair<Int, Int> {
        var pos = 12
        var dataStart = bytes.size
        var dataEnd = bytes.size
        while (pos + 8 <= bytes.size) {
            val id0 = bytes[pos]
            val id1 = bytes[pos + 1]
            val id2 = bytes[pos + 2]
            val id3 = bytes[pos + 3]
            val chunkSize = readInt32Le(bytes, pos + 4).toLong() and 0xFFFFFFFFL
            val bodyStart = pos + 8
            if (id0 == 'f'.code.toByte() && id1 == 'm'.code.toByte() &&
                id2 == 't'.code.toByte() && id3 == ' '.code.toByte() && bodyStart + 16 <= bytes.size
            ) {
                val audioFormat = readUInt16Le(bytes, bodyStart)
                val channels = readUInt16Le(bytes, bodyStart + 2).coerceAtLeast(1)
                val sampleRate = readInt32Le(bytes, bodyStart + 4).coerceAtLeast(1)
                val bitsPerSample = readUInt16Le(bytes, bodyStart + 14).coerceAtLeast(8)
                state.channels = channels
                state.sampleRate = sampleRate
                state.bitsPerSample = bitsPerSample
                state.isFloat = (audioFormat == 3)
                state.headerParsed = true
            } else if (id0 == 'd'.code.toByte() && id1 == 'a'.code.toByte() &&
                id2 == 't'.code.toByte() && id3 == 'a'.code.toByte()
            ) {
                dataStart = bodyStart
                // 流式分片首个 WAV 头常以 0xFFFFFFFF 占位 chunkSize，需读至当前分片末尾
                val validSize = if (chunkSize in 1L..Int.MAX_VALUE.toLong() && bodyStart + chunkSize <= bytes.size) {
                    (bodyStart + chunkSize).toInt()
                } else {
                    bytes.size
                }
                dataEnd = validSize
                break
            }
            val padded = chunkSize + (chunkSize and 1L)
            val nextPos = bodyStart.toLong() + padded
            if (nextPos <= pos || nextPos > Int.MAX_VALUE) break
            pos = nextPos.toInt()
        }
        return dataStart to dataEnd
    }

    private fun decodeToMonoFloat(
        bytes: ByteArray,
        start: Int,
        end: Int,
        channels: Int,
        bitsPerSample: Int,
        isFloat: Boolean,
    ): FloatArray {
        val bytesPerSample = when {
            isFloat && bitsPerSample == 32 -> 4
            !isFloat && bitsPerSample == 16 -> 2
            !isFloat && bitsPerSample == 32 -> 4
            else -> 2
        }
        val frameBytes = bytesPerSample * channels
        val frames = (end - start) / frameBytes
        if (frames <= 0) return FloatArray(0)
        val out = FloatArray(frames)
        for (frame in 0 until frames) {
            var sum = 0.0f
            val frameOffset = start + frame * frameBytes
            for (ch in 0 until channels) {
                val p = frameOffset + ch * bytesPerSample
                val sample = when {
                    isFloat && bytesPerSample == 4 -> {
                        val f = java.lang.Float.intBitsToFloat(readInt32Le(bytes, p))
                        if (f.isFinite()) f.coerceIn(-1.0f, 1.0f) else 0.0f
                    }
                    !isFloat && bytesPerSample == 4 -> readInt32Le(bytes, p).toFloat() / 2147483648.0f
                    else -> readInt16Le(bytes, p).toFloat() / 32768.0f
                }
                sum += sample
            }
            out[frame] = (sum / channels.toFloat()).coerceIn(-1.0f, 1.0f)
        }
        return out
    }

    private fun resampleLinear(input: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
        if (input.isEmpty() || srcRate <= 0 || dstRate <= 0 || srcRate == dstRate) return input
        val outLen = ((input.size.toLong() * dstRate.toLong()) / srcRate.toLong()).toInt().coerceAtLeast(1)
        val out = FloatArray(outLen)
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        for (i in 0 until outLen) {
            val pos = i * ratio
            val idx = pos.toInt().coerceIn(0, input.lastIndex)
            val nextIdx = (idx + 1).coerceAtMost(input.lastIndex)
            val frac = (pos - idx).toFloat()
            out[i] = input[idx] * (1.0f - frac) + input[nextIdx] * frac
        }
        return out
    }

    private fun floatArrayToPcm16Le(samples: FloatArray): ByteArray {
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val s = (samples[i].coerceIn(-1.0f, 1.0f) * 32767.0f).roundToInt().coerceIn(-32768, 32767)
            out[i * 2] = (s and 0xFF).toByte()
            out[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun writeWavHeader(
        pcmData: ByteArray,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int,
    ): ByteArray {
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val totalDataLen = pcmData.size
        val riffChunkLen = 36 + totalDataLen
        val out = ByteArrayOutputStream(44 + totalDataLen)
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeInt32Le(out, riffChunkLen)
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        writeInt32Le(out, 16)
        writeInt16Le(out, 1) // PCM
        writeInt16Le(out, channels)
        writeInt32Le(out, sampleRate)
        writeInt32Le(out, byteRate)
        writeInt16Le(out, blockAlign)
        writeInt16Le(out, bitsPerSample)
        out.write("data".toByteArray(Charsets.US_ASCII))
        writeInt32Le(out, totalDataLen)
        out.write(pcmData)
        return out.toByteArray()
    }

    private fun readUInt16Le(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or ((b[offset + 1].toInt() and 0xFF) shl 8)

    private fun readInt16Le(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0xFF) or (b[offset + 1].toInt() shl 8)).toShort().toInt()

    private fun readInt32Le(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16) or
            ((b[offset + 3].toInt() and 0xFF) shl 24)

    private fun writeInt16Le(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }

    private fun writeInt32Le(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }
}
