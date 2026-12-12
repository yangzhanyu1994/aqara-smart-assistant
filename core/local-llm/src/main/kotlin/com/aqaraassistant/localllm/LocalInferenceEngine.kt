package com.aqaraassistant.localllm

/** 单次推理采样与上下文参数。 */
data class LocalGenerationConfig(
    val maxTokens: Int = 512,
    val temperature: Float = 0.35f,
    val topP: Float = 0.9f,
    val timeoutMs: Long = 90_000L,
)

/** Conservative tuning for the two supported built-in models; imported models keep their configuration. */
object LocalGenerationPolicy {
    private val shortSocial = setOf("你好", "您好", "嗨", "hello", "hi", "早上好", "晚上好", "谢谢", "你是谁", "你会什么", "介绍一下自己")

    fun forTurn(
        base: LocalGenerationConfig,
        modelId: String,
        userText: String,
        hasTools: Boolean,
    ): LocalGenerationConfig {
        if (modelId !in setOf(MiniCpmModelCatalog.MINICPM5_2B_ID, MiniCpmModelCatalog.MINICPM_V_47_1B_ID)) return base
        val normalized = userText.trim().lowercase().trimEnd('。', '！', '？', '!', '?', '.')
        val light = modelId == MiniCpmModelCatalog.MINICPM_V_47_1B_ID
        return when {
            hasTools -> base.copy(temperature = minOf(base.temperature, if (light) 0.15f else 0.20f))
            normalized in shortSocial -> base.copy(maxTokens = minOf(base.maxTokens, if (light) 96 else 128))
            else -> base
        }
    }
}

/** 单次本地推理性能指标。 */
data class LocalInferenceStats(
    val modelId: String,
    val ttftMs: Long,
    val totalMs: Long,
    val generatedTokens: Int,
    val tokensPerSecond: Float,
    val decodeTokensPerSecond: Float = tokensPerSecond,
    val backendInfo: String = "",
    val firstVisibleMs: Long? = null,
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
