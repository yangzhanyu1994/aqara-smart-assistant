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
class NativeLlamaEngine : LocalInferenceEngine {

    private val mutex = Mutex()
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
        val active = handle
        if (active != 0L) nativeCancel(active)
        mutex.withLock {
            if (handle != 0L) {
                nativeUnloadModel(handle)
                handle = 0L
                currentPath = null
                backendSummary = ""
            }
            val optimalThreads = threads.coerceIn(1, Runtime.getRuntime().availableProcessors().coerceIn(2, 6))
            val newHandle = nativeLoadModel(modelPath, contextTokens, optimalThreads, useGpu)
            if (newHandle == 0L) {
                val err = nativeGetLastError().ifBlank { "模型加载失败" }
                return@withLock Result.failure(IllegalStateException(err))
            }
            handle = newHandle
            currentPath = modelPath
            backendSummary = nativeGetBackendInfo(newHandle)
            Result.success(Unit)
        }
    }

    override suspend fun unloadModel() {
        withContext(Dispatchers.IO) {
            val h = handle
            if (h != 0L) nativeCancel(h)
            mutex.withLock {
                if (handle != 0L) {
                    nativeUnloadModel(handle)
                    handle = 0L
                    currentPath = null
                    backendSummary = ""
                }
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

    override fun cancelGeneration() {
        val h = handle
        if (h != 0L) {
            nativeCancel(h)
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
    ): Long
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
