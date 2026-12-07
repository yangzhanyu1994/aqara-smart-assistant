package com.aqaraassistant.localllm

import com.aqaraassistant.llm.LlmEvent
import com.aqaraassistant.llm.LlmException
import com.aqaraassistant.llm.LlmFailure
import com.aqaraassistant.llm.LlmFinishReason
import com.aqaraassistant.llm.LlmMessage
import com.aqaraassistant.llm.LlmRequest
import com.aqaraassistant.llm.LlmToolDefinition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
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

    private class FakeLocalEngine(
        private var loaded: Boolean,
        private val pieces: List<String> = listOf("ok"),
        private val delayPerTokenMs: Long = 0L,
    ) : LocalInferenceEngine {
        var cancelCalls = 0
            private set

        override val isLoaded: Boolean get() = loaded
        override val loadedModelPath: String? get() = if (loaded) "/tmp/fake.gguf" else null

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
