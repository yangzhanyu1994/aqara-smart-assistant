package com.aqaraassistant.localllm

import com.aqaraassistant.llm.LlmEvent
import com.aqaraassistant.llm.LlmException
import com.aqaraassistant.llm.LlmFailure
import com.aqaraassistant.llm.LlmFinishReason
import com.aqaraassistant.llm.LlmMessage
import com.aqaraassistant.llm.LlmRequest
import com.aqaraassistant.llm.LlmToolDefinition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LocalMiniCpmGatewayTest {

    private val sampleSpec = MiniCpmModelCatalog.builtinSpecs.first()

    @Test
    fun failsWithModelNotReadyWhenEngineNotLoaded() = runBlocking {
        val engine = FakeLocalEngine(loaded = false)
        val gw = LocalMiniCpmGateway(sampleSpec, engine)
        val ex = assertFailsWith<LlmException> {
            gw.stream(LlmRequest("minicpm5-2b", listOf(LlmMessage.User("开灯")))).toList()
        }
        assertEquals(LlmFailure.MODEL_NOT_READY, ex.failure)
    }

    @Test
    fun streamsTextAndParsesToolCallsWithStats() = runBlocking {
        var recordedStats: LocalInferenceStats? = null
        val engine = FakeLocalEngine(
            loaded = true,
            pieces = listOf("好的，", "我去查看。", "<function name=\"control_light\">", "<param name=\"device_name\">客厅灯</param><param name=\"action\">off</param></function>"),
        )
        val gw = LocalMiniCpmGateway(
            modelSpec = sampleSpec,
            engine = engine,
            onStatsRecorded = { recordedStats = it },
        )
        val tool = LlmToolDefinition(
            "control_light",
            "控灯",
            buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("device_name") { put("type", "string") }
                    putJsonObject("action") { put("type", "string") }
                }
            },
        )
        val events = gw.stream(LlmRequest("minicpm5-2b", listOf(LlmMessage.User("关客厅灯")), listOf(tool))).toList()
        val text = events.filterIsInstance<LlmEvent.TextDelta>().joinToString("") { it.text }
        val proposed = events.filterIsInstance<LlmEvent.ToolProposed>().single()
        val finished = events.filterIsInstance<LlmEvent.Finished>().single()

        assertEquals("好的，我去查看。", text)
        assertEquals("control_light", proposed.proposal.name)
        assertEquals("off", (proposed.proposal.arguments["action"] as JsonPrimitive).content)
        assertEquals(LlmFinishReason.TOOL_CALLS, finished.reason)
        assertNotNull(recordedStats)
        assertEquals("FakeGPU·Q8 KV", recordedStats?.backendInfo)
        assertTrue((recordedStats?.decodeTokensPerSecond ?: 0f) > 0f)
        assertTrue(gw.capabilities.isLocal)
    }

    @Test
    fun cancellationInvokesNativeCancelAndTimeoutMapsToLlmTimeout() = runBlocking {
        val slowEngine = FakeLocalEngine(loaded = true, delayPerTokenMs = 1500L)
        val gw = LocalMiniCpmGateway(
            sampleSpec,
            slowEngine,
            generationConfig = LocalGenerationConfig(timeoutMs = 150L),
        )
        val timeoutEx = assertFailsWith<LlmException> {
            gw.stream(LlmRequest("minicpm5-2b", listOf(LlmMessage.User("hello")))).toList()
        }
        assertEquals(LlmFailure.TIMEOUT, timeoutEx.failure)
        assertTrue(slowEngine.cancelCalls > 0)

        val cancelEngine = FakeLocalEngine(loaded = true, delayPerTokenMs = 2000L)
        val cancelGw = LocalMiniCpmGateway(sampleSpec, cancelEngine)
        val job = async {
            cancelGw.stream(LlmRequest("minicpm5-2b", listOf(LlmMessage.User("hello")))).toList()
        }
        delay(80L)
        job.cancel()
        assertFailsWith<CancellationException> { job.await() }
        assertTrue(cancelEngine.cancelCalls > 0)
    }

    @Test
    fun streamsSafelyAcrossDefaultDispatcherAndRunBlocking() = runBlocking {
        val crossThreadEngine = object : LocalInferenceEngine {
            override val isLoaded: Boolean = true
            override val loadedModelPath: String = "/tmp/fake.gguf"
            var capturedPrompt: String = ""

            override suspend fun loadModel(modelPath: String, contextTokens: Int, threads: Int) = Result.success(Unit)
            override suspend fun unloadModel() = Unit
            override fun cancelGeneration() = Unit

            override suspend fun generate(
                prompt: String,
                config: LocalGenerationConfig,
                onTokenPiece: suspend (String) -> Unit,
            ): Result<Int> = withContext(Dispatchers.Default) {
                capturedPrompt = prompt
                val chunks = listOf("<think>分析", "设备状态</think>\n\n", "客厅温度", " < 25℃")
                for (chunk in chunks) {
                    // 模拟 JNI C++ 在独立 Dispatcher 上通过 runBlocking 回调 emit
                    runBlocking {
                        onTokenPiece(chunk)
                    }
                }
                Result.success(chunks.size)
            }
        }

        val gw = LocalMiniCpmGateway(sampleSpec, crossThreadEngine)
        val events = gw.stream(LlmRequest("minicpm5-2b", listOf(LlmMessage.User("你好")))).toList()
        val text = events.filterIsInstance<LlmEvent.TextDelta>().joinToString("") { it.text }
        assertEquals("客厅温度 < 25℃", text)
        assertTrue(crossThreadEngine.capturedPrompt.contains("<think>"))

        // MiniCPM-V 系列不应注入 <think> 模板
        val visionSpec = MiniCpmModelCatalog.builtinSpecs.first { it.id == MiniCpmModelCatalog.MINICPM_V_47_1B_ID }
        val visionGw = LocalMiniCpmGateway(visionSpec, crossThreadEngine)
        val visionEvents = visionGw.stream(LlmRequest(visionSpec.id, listOf(LlmMessage.User("你好")))).toList()
        assertEquals("客厅温度 < 25℃", visionEvents.filterIsInstance<LlmEvent.TextDelta>().joinToString("") { it.text })
        assertTrue(!crossThreadEngine.capturedPrompt.contains("<think>"))
    }

    @Test
    fun retriesWithoutThinkingTemplateWhenThinkingPassEmitsZeroTokens() = runBlocking {
        val prompts = mutableListOf<String>()
        val retryEngine = object : LocalInferenceEngine {
            override val isLoaded: Boolean = true
            override val loadedModelPath: String = "/tmp/fake.gguf"

            override suspend fun loadModel(modelPath: String, contextTokens: Int, threads: Int) = Result.success(Unit)
            override suspend fun unloadModel() = Unit
            override fun cancelGeneration() = Unit

            override suspend fun generate(
                prompt: String,
                config: LocalGenerationConfig,
                onTokenPiece: suspend (String) -> Unit,
            ): Result<Int> {
                prompts += prompt
                return if (prompt.contains("<think>")) {
                    // 模拟首 token 直接 EOG 无输出
                    Result.success(0)
                } else {
                    onTokenPiece("你好，")
                    onTokenPiece("已就绪。")
                    Result.success(4)
                }
            }
        }

        val gw = LocalMiniCpmGateway(sampleSpec, retryEngine)
        val events = gw.stream(LlmRequest("minicpm5-2b", listOf(LlmMessage.User("你好")))).toList()
        val text = events.filterIsInstance<LlmEvent.TextDelta>().joinToString("") { it.text }
        assertEquals(2, prompts.size)
        assertTrue(prompts[0].contains("<think>"))
        assertTrue(!prompts[1].contains("<think>"))
        assertEquals("你好，已就绪。", text)
    }

    @Test
    fun reportsUnderlyingFailureReasonBeforeThrowingLocalInferenceFailed() = runBlocking {
        var recordedReason: String? = null
        val failingEngine = object : LocalInferenceEngine {
            override val isLoaded: Boolean = true
            override val loadedModelPath: String = "/tmp/fake.gguf"
            override suspend fun loadModel(modelPath: String, contextTokens: Int, threads: Int) = Result.success(Unit)
            override suspend fun unloadModel() = Unit
            override fun cancelGeneration() = Unit
            override suspend fun generate(
                prompt: String,
                config: LocalGenerationConfig,
                onTokenPiece: suspend (String) -> Unit,
            ): Result<Int> = Result.failure(IllegalStateException("llama_decode failed during prompt prefill"))
        }

        val gw = LocalMiniCpmGateway(
            modelSpec = sampleSpec,
            engine = failingEngine,
            onErrorRecorded = { recordedReason = it },
        )
        val ex = assertFailsWith<LlmException> {
            gw.stream(LlmRequest("minicpm5-2b", listOf(LlmMessage.User("你好")))).toList()
        }
        assertEquals(LlmFailure.LOCAL_INFERENCE_FAILED, ex.failure)
        assertEquals("llama_decode failed during prompt prefill", recordedReason)
    }

    @Test
    fun modelSpecificTuningPreservesComplexTaskBudget() {
        val base = LocalGenerationConfig()
        val main = LocalGenerationPolicy.forTurn(base, MiniCpmModelCatalog.MINICPM5_2B_ID, "你好", false)
        val light = LocalGenerationPolicy.forTurn(base, MiniCpmModelCatalog.MINICPM_V_47_1B_ID, "你好", false)
        assertEquals(128, main.maxTokens)
        assertEquals(96, light.maxTokens)
        val complex = LocalGenerationPolicy.forTurn(base, MiniCpmModelCatalog.MINICPM5_2B_ID, "关闭客厅灯", true)
        assertEquals(base.maxTokens, complex.maxTokens)
        assertEquals(0.20f, complex.temperature)
        assertEquals(base, LocalGenerationPolicy.forTurn(base, "imported-model", "你好", false))
        assertEquals(base, LocalGenerationPolicy.forTurn(base, MiniCpmModelCatalog.MINICPM_V_47_1B_ID, "详细解释设备原理", false))
    }

    @Test
    fun cappedOutputCannotDispatchToolProposals() = runBlocking {
        val engine = FakeLocalEngine(
            loaded = true,
            pieces = listOf("<function name=\"control_light\"><param name=\"action\">on</param></function>"),
        )
        val tool = LlmToolDefinition("control_light", "灯控", JsonObject(emptyMap()))
        val gw = LocalMiniCpmGateway(sampleSpec, engine, LocalGenerationConfig(maxTokens = 1))
        val events = gw.stream(LlmRequest(sampleSpec.id, listOf(LlmMessage.User("开灯")), listOf(tool))).toList()
        assertTrue(events.none { it is LlmEvent.ToolProposed })
        assertEquals(LlmFinishReason.LENGTH, events.filterIsInstance<LlmEvent.Finished>().single().reason)
    }

    private class FakeLocalEngine(
        private var loaded: Boolean,
        private val pieces: List<String> = listOf("ok"),
        private val delayPerTokenMs: Long = 0L,
    ) : LocalInferenceEngine {
        var cancelCalls = 0
            private set

        override val isLoaded: Boolean get() = loaded
        override val loadedModelPath: String? get() = if (loaded) "/tmp/fake.gguf" else null
        override val activeBackendSummary: String = "FakeGPU·Q8 KV"

        override suspend fun loadModel(modelPath: String, contextTokens: Int, threads: Int): Result<Unit> {
            loaded = true
            return Result.success(Unit)
        }

        override suspend fun unloadModel() {
            loaded = false
        }

        override suspend fun generate(
            prompt: String,
            config: LocalGenerationConfig,
            onTokenPiece: suspend (String) -> Unit,
        ): Result<Int> {
            for (piece in pieces) {
                if (delayPerTokenMs > 0L) delay(delayPerTokenMs)
                onTokenPiece(piece)
            }
            return Result.success(pieces.size)
        }

        override fun cancelGeneration() {
            cancelCalls++
        }
    }
}
