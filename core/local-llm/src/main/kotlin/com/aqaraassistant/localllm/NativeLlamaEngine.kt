package com.aqaraassistant.localllm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

internal fun interface NativeTokenCallback {
    fun onTokenBytes(bytes: ByteArray): Boolean
}

/**
 * 基于 llama.cpp JNI (`libminicpm_llama.so`) 的真实端侧推理引擎实现。
 * 通过 Mutex 串行保护原生上下文，并在字节层拼接跨 token 的多字节 UTF-8 中文字符。
 */
class NativeLlamaEngine(context: android.content.Context? = null) : LocalInferenceEngine {
    private val settings = context?.getSharedPreferences("local_cpu_tuning", android.content.Context.MODE_PRIVATE)
    private var profile = ""
    private var defaultInfo = ""
    private var selected = 0
    private var calibrated = false
    internal var partialGpu = false

    private fun restoreThreads(h: Long, path: String, context: Int) {
        val limit = nativeThreads(h, 0)
        defaultInfo = nativeGetBackendInfo(h)
        backendSummary = defaultInfo
        val file = java.io.File(path)
        profile = "decode_v1:${android.os.Build.FINGERPRINT}:${file.name}:${file.length()}:${file.lastModified()}:$context:$defaultInfo"
        val saved = settings?.getInt(profile, 0) ?: 0
        calibrated = saved in DecodeTuning.candidates(limit)
        selected = if (calibrated) saved else limit
        if (calibrated) applyThreads(h, selected)
    }

    private fun applyThreads(h: Long, threads: Int) {
        val limit = nativeThreads(h, threads)
        selected = threads
        backendSummary = "$defaultInfo · 预填充 $limit / 生成 $threads 线程"
    }

    /** The foreground cancels this job. No chat content or model output is stored. */
    internal suspend fun calibrate(force: Boolean, idle: () -> Boolean): String? =
        withContext(Dispatchers.Default) {
            val h = handle
            if (h == 0L || !mutex.tryLock()) return@withContext null
            try {
                if (h != handle || (!force && calibrated)) return@withContext null
                val limit = nativeThreads(h, 0)
                val choices = DecodeTuning.candidates(limit)
                if (choices.size < 2) return@withContext null
                val samples = choices.associateWith { mutableListOf<Long>() }
                try {
                    for (threads in choices + choices.reversed()) {
                        ensureActive()
                        if (!idle()) return@withContext null
                        nativeThreads(h, threads)
                        repeat(2) {
                            ensureActive()
                            if (!idle()) return@withContext null
                            val elapsed = nativeSample(h)
                            if (elapsed <= 0L) return@withContext null
                            samples.getValue(threads).add(elapsed)
                        }
                    }
                    ensureActive()
                    val winner = DecodeTuning.choose(limit, samples)
                    settings?.edit()?.putInt(profile, winner)?.apply()
                    applyThreads(h, winner)
                    calibrated = true
                    "已完成 CPU 调优 · $backendSummary"
                } finally {
                    nativeThreads(h, selected)
                }
            } finally {
                mutex.unlock()
            }
        }



    private val mutex = Mutex()
    private val handleLifetime = Any()
    @Volatile private var handle: Long = 0L
    @Volatile private var currentPath: String? = null
    @Volatile private var nativeLoadError: String? = null
    @Volatile private var backendSummary: String = ""

    override val isLoaded: Boolean get() = handle != 0L
    override val loadedModelPath: String? get() = currentPath
    override val activeBackendSummary: String get() = backendSummary

    private fun ensureNativeLibraryLoaded(): Boolean {
        if (libraryLoaded) return true
        synchronized(NativeLlamaEngine::class.java) {
            if (libraryLoaded) return true
            return try {
                System.loadLibrary("minicpm_llama")
                libraryLoaded = true
                true
            } catch (e: UnsatisfiedLinkError) {
                nativeLoadError = e.message ?: "无法加载本地推理库 minicpm_llama"
                false
            }
        }
    }

    override suspend fun loadModel(
        modelPath: String,
        contextTokens: Int,
        threads: Int,
    ): Result<Unit> = loadModel(modelPath, contextTokens, threads, useGpu = false)

    override suspend fun loadModel(
        modelPath: String,
        contextTokens: Int,
        threads: Int,
        useGpu: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!ensureNativeLibraryLoaded()) {
            return@withContext Result.failure(IllegalStateException(nativeLoadError ?: "原生库不可用"))
        }
        // 进入 mutex 前先中止在途推理，确保切模型立刻响应不卡死
        cancelGeneration()
        mutex.withLock {
            clearHandle()
            val optimalThreads = threads.coerceIn(1, Runtime.getRuntime().availableProcessors().coerceIn(2, 6))
            val newHandle = nativeLoadModel(modelPath, contextTokens, optimalThreads, useGpu, if (partialGpu) 12 else 0)
            if (newHandle == 0L) {
                val err = nativeGetLastError().ifBlank { "模型加载失败" }
                return@withLock Result.failure(IllegalStateException(err))
            }
            synchronized(handleLifetime) {
                currentPath = modelPath
                restoreThreads(newHandle, modelPath, contextTokens)
                handle = newHandle
            }
            Result.success(Unit)
        }
    }

    override suspend fun unloadModel() {
        withContext(Dispatchers.IO) {
            cancelGeneration()
            mutex.withLock {
                clearHandle()
            }
        }
    }

    override suspend fun warmupPrefix(prompt: String): Result<Unit> = withContext(Dispatchers.Default) {
        if (prompt.isBlank()) return@withContext Result.success(Unit)
        val hSnapshot = handle
        if (hSnapshot == 0L) {
            return@withContext Result.failure(IllegalStateException("本地模型尚未加载"))
        }
        val parentContext = currentCoroutineContext()
        mutex.withLock {
            val activeHandle = handle
            if (activeHandle == 0L) {
                return@withLock Result.failure(IllegalStateException("本地模型已卸载"))
            }
            parentContext.ensureActive()
            val rc = nativeGenerate(
                handle = activeHandle,
                prompt = prompt,
                maxTokens = 0,
                temperature = 0f,
                topP = 1f,
                callback = NativeTokenCallback { parentContext.isActiveSafely() },
            )
            when {
                rc >= 0 -> Result.success(Unit)
                rc == -2 -> Result.failure(LocalContextExceededException())
                rc == -3 -> throw CancellationException("Local warmup cancelled")
                else -> Result.failure(IllegalStateException(nativeGetLastError().ifBlank { "预热失败 ($rc)" }))
            }
        }
    }

    private fun clearHandle() = synchronized(handleLifetime) {
        val h = handle
        handle = 0L
        currentPath = null
        backendSummary = ""
        if (h != 0L) nativeUnloadModel(h)
    }

    override fun cancelGeneration() {
        synchronized(handleLifetime) {
            val h = handle
            if (h != 0L) nativeCancel(h)
        }
    }

    override suspend fun generate(
        prompt: String,
        config: LocalGenerationConfig,
        onTokenPiece: suspend (String) -> Unit,
    ): Result<Int> = withContext(Dispatchers.Default) {
        val hSnapshot = handle
        if (hSnapshot == 0L) {
            return@withContext Result.failure(IllegalStateException("本地模型尚未加载"))
        }
        val parentContext = currentCoroutineContext()
        mutex.withLock {
            val activeHandle = handle
            if (activeHandle == 0L) {
                return@withLock Result.failure(IllegalStateException("本地模型已卸载"))
            }
            parentContext.ensureActive()
            val pendingUtf8 = ByteArrayOutputStream()
            val count = coroutineScope {
                val pieceChannel = Channel<String>(Channel.UNLIMITED)
                val consumerJob = launch {
                    for (piece in pieceChannel) {
                        onTokenPiece(piece)
                    }
                }
                val rc = try {
                    nativeGenerate(
                        handle = activeHandle,
                        prompt = prompt,
                        maxTokens = config.maxTokens,
                        temperature = config.temperature,
                        topP = config.topP,
                        callback = NativeTokenCallback { bytes ->
                            if (!parentContext.isActiveSafely() || consumerJob.isCancelled) {
                                return@NativeTokenCallback false
                            }
                            if (bytes.isEmpty()) return@NativeTokenCallback true
                            pendingUtf8.write(bytes)
                            val all = pendingUtf8.toByteArray()
                            val completeLen = completeUtf8PrefixLength(all)
                            if (completeLen > 0) {
                                val piece = String(all, 0, completeLen, Charsets.UTF_8)
                                pendingUtf8.reset()
                                if (completeLen < all.size) {
                                    pendingUtf8.write(all, completeLen, all.size - completeLen)
                                }
                                if (pieceChannel.trySend(piece).isFailure) {
                                    return@NativeTokenCallback false
                                }
                            }
                            parentContext.isActiveSafely() && !consumerJob.isCancelled
                        },
                    ).also { generatedRc ->
                        if (generatedRc >= 0 && pendingUtf8.size() > 0 && parentContext.isActiveSafely()) {
                            val tail = pendingUtf8.toString(Charsets.UTF_8.name())
                            if (tail.isNotEmpty()) {
                                pieceChannel.trySend(tail)
                            }
                        }
                    }
                } finally {
                    pieceChannel.close()
                }
                consumerJob.join()
                rc
            }
            when {
                count >= 0 -> Result.success(count)
                count == -2 -> Result.failure(LocalContextExceededException())
                count == -3 -> throw CancellationException("Local generation cancelled")
                else -> Result.failure(IllegalStateException(nativeGetLastError().ifBlank { "推理错误 ($count)" }))
            }
        }
    }

    private fun kotlin.coroutines.CoroutineContext.isActiveSafely(): Boolean = try {
        ensureActive()
        true
    } catch (_: CancellationException) {
        false
    }

    private external fun nativeLoadModel(
        modelPath: String,
        nCtx: Int,
        nThreads: Int,
        useGpu: Boolean,
        gpuLayers: Int,
    ): Long
    private external fun nativeThreads(handle: Long, requested: Int): Int
    private external fun nativeSample(handle: Long): Long
    private external fun nativeGetBackendInfo(handle: Long): String
    private external fun nativeUnloadModel(handle: Long)
    private external fun nativeCancel(handle: Long)
    private external fun nativeGenerate(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        callback: NativeTokenCallback,
    ): Int

    private external fun nativeGetLastError(): String

    companion object {
        @Volatile private var libraryLoaded = false

        /** 计算字节数组中结尾之前所有完整 UTF-8 字符的字节长度，避免切碎 3-4 字节中文/Emoji。 */
        internal fun completeUtf8PrefixLength(bytes: ByteArray): Int {
            if (bytes.isEmpty()) return 0
            var i = bytes.size - 1
            var trailingContinuations = 0
            while (i >= 0 && (bytes[i].toInt() and 0xC0) == 0x80) {
                trailingContinuations++
                i--
                if (trailingContinuations >= 4) return bytes.size
            }
            if (i < 0) return bytes.size
            val lead = bytes[i].toInt() and 0xFF
            val expectedLen = when {
                lead < 0x80 -> 1
                (lead and 0xE0) == 0xC0 -> 2
                (lead and 0xF0) == 0xE0 -> 3
                (lead and 0xF8) == 0xF0 -> 4
                else -> 1
            }
            val actualAvailable = bytes.size - i
            return if (actualAvailable < expectedLen) i else bytes.size
        }
    }
}

class LocalContextExceededException : IllegalStateException("Prompt exceeds local model context window")
