package com.aqaraassistant.localllm

/** 单次推理采样与上下文参数。 */
data class LocalGenerationConfig(
    val maxTokens: Int = 512,
    val temperature: Float = 0.35f,
    val topP: Float = 0.9f,
    val timeoutMs: Long = 90_000L,
)

/** 单次本地推理性能指标。 */
data class LocalInferenceStats(
    val modelId: String,
    val ttftMs: Long,
    val totalMs: Long,
    val generatedTokens: Int,
    val tokensPerSecond: Float,
    val decodeTokensPerSecond: Float = tokensPerSecond,
    val backendInfo: String = "",
)

/** 端侧推理底层引擎抽象（支持真实 JNI 实现与 JVM 测试替身）。 */
interface LocalInferenceEngine {
    val isLoaded: Boolean
    val loadedModelPath: String?
    val activeBackendSummary: String get() = ""

    suspend fun loadModel(modelPath: String, contextTokens: Int = 4096, threads: Int = 4): Result<Unit>
    suspend fun loadModel(
        modelPath: String,
        contextTokens: Int = 4096,
        threads: Int = 4,
        useGpu: Boolean = false,
    ): Result<Unit> = loadModel(modelPath, contextTokens, threads)
    suspend fun unloadModel()
    suspend fun warmupPrefix(prompt: String): Result<Unit> = Result.success(Unit)
    suspend fun generate(
        prompt: String,
        config: LocalGenerationConfig,
        onTokenPiece: suspend (String) -> Unit,
    ): Result<Int>

    fun cancelGeneration()
}
