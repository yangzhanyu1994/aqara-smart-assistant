package com.aqaraassistant.app.voice

import com.aqaraassistant.llm.ExactChineseLightCommand
import com.aqaraassistant.llm.LocalDeviceKind
import com.aqaraassistant.llm.LocalDeviceTarget
import com.aqaraassistant.llm.LocalLightPower
import com.aqaraassistant.voice.*
import host.LocalExecutionAttempt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.*
import mcp.*

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceLightMcpFixtureTest {
    @Test fun localConfirmationUsesARealControllerAndIndependentReadback() = runTest {
        val fixture = Fixture(this)
        fixture.host.start(emptyFlow())
        runCurrent()
        assertIs<VoiceState.AwaitingDeviceResult>(fixture.host.state.value)
        assertEquals(0, fixture.mcp.writes)
        assertTrue(fixture.speech.isEmpty())
        assertTrue(fixture.consent.respond(true))
        advanceUntilIdle()
        assertEquals(1, fixture.mcp.writes)
        assertEquals(listOf("catalog", "read", "read", "write", "read"), fixture.mcp.calls)
        assertEquals(DeviceOutcome.CONFIRMED, assertIs<VoiceState.Completed>(fixture.host.state.value).outcome)
        assertEquals(listOf(DeviceSpeech().confirmed), fixture.speech)
        assertEquals(listOf(LocalExecutionAttempt.READBACK_VERIFIED), fixture.audit)
        assertFalse(fixture.consent.respond(true))
    }

    @Test fun rejectedOrAmbiguousCommandCannotWrite() = runTest {
        val rejected = Fixture(this)
        rejected.host.start(emptyFlow())
        runCurrent()
        assertTrue(rejected.consent.respond(false))
        advanceUntilIdle()
        assertEquals(listOf("catalog", "read"), rejected.mcp.calls)
        assertEquals(listOf(DeviceSpeech().rejected), rejected.speech)
        assertTrue(rejected.audit.isEmpty())
        val ambiguous = Fixture(this, ambiguous = true)
        ambiguous.host.start(emptyFlow())
        advanceUntilIdle()
        assertTrue(ambiguous.mcp.calls.isEmpty())
        assertEquals(listOf("未找到唯一灯具"), ambiguous.speech)
    }

    @Test fun acknowledgementWithoutPhysicalReadbackDoesNotSpeakSuccess() = runTest {
        val fixture = Fixture(this, applyWrite = false)
        fixture.host.start(emptyFlow())
        runCurrent()
        assertTrue(fixture.consent.respond(true))
        advanceUntilIdle()
        assertEquals(1, fixture.mcp.writes)
        assertEquals(DeviceOutcome.UNKNOWN, assertIs<VoiceState.Completed>(fixture.host.state.value).outcome)
        assertEquals(listOf(DeviceSpeech().unknown), fixture.speech)
        assertEquals(listOf(LocalExecutionAttempt.DELIVERY_UNKNOWN), fixture.audit)
    }

    @Test fun interruptionAndHomeDriftNeverSendCommand() = runTest {
        val cancelled = Fixture(this)
        cancelled.host.start(emptyFlow())
        runCurrent()
        cancelled.host.interrupt()
        advanceUntilIdle()
        cancelled.consent.respond(true)
        assertIs<VoiceState.Interrupted>(cancelled.host.state.value)
        assertEquals(0, cancelled.mcp.writes)
        assertTrue(cancelled.speech.isEmpty())

        val moved = Fixture(this, fresh = false)
        moved.host.start(emptyFlow())
        runCurrent()
        assertTrue(moved.consent.respond(true))
        advanceUntilIdle()
        assertEquals(0, moved.mcp.writes)
        assertEquals(listOf(LocalExecutionAttempt.PRE_DISPATCH), moved.audit)
    }

    private class Fixture(scope: TestScope, ambiguous: Boolean = false, applyWrite: Boolean = true, fresh: Boolean = true) {
        val mcp = FixtureMcp(applyWrite)
        val consent = VoiceLightConsent()
        val audit = mutableListOf<LocalExecutionAttempt>()
        val speech = mutableListOf<String>()
        private val catalog = listOf(LocalDeviceTarget("fixture-1", "床边灯带", LocalDeviceKind.LIGHT)) +
            if (ambiguous) listOf(LocalDeviceTarget("fixture-2", "床边灯带", LocalDeviceKind.OTHER)) else emptyList()
        private var desired: AqaraPower? = null
        val host = VoiceHost(
            scope = scope,
            stt = StreamingStt { flowOf(Transcript.Final("请打开床边灯带。")) },
            resolver = VoiceResolver { heard ->
                val candidate = ExactChineseLightCommand.match(heard, catalog)
                if (candidate == null) VoiceResolution.Reply("未找到唯一灯具")
                else {
                    desired = if (candidate.desired == LocalLightPower.ON) AqaraPower.ON else AqaraPower.OFF
                    VoiceResolution.DeviceRequest("synthetic-turn")
                }
            },
            executor = DeviceExecutor {
                val controller = AqaraLightPowerController(McpSessionFactory { _, _ -> mcp }, McpCredentialProvider { "fixture" })
                try {
                    val endpoint = assertIs<AqaraLightDiscovery.Ready>(controller.discover()).endpoints.single()
                    runVoiceLightWithReadback(controller, endpoint, checkNotNull(desired), { true },
                        { before ->
                            assertEquals(AqaraPower.OFF, before)
                            consent.awaitApproval()
                        }, { fresh }, audit::addAsUnit)
                } finally {
                    controller.close()
                }
            },
            tts = StreamingTts { text ->
                speech.add(text)
                flowOf(AudioFrame(byteArrayOf(0, 0)))
            },
            output = PlaybackOutput {
                object : PlaybackOutput.Session {
                    override fun enqueue(frame: AudioFrame) = Unit
                    override suspend fun drain() = Unit
                    override fun abort() = Unit
                }
            },
        )
    }

    private class FixtureMcp(private val applyWrite: Boolean) : McpSession {
        val calls = mutableListOf<String>()
        var writes = 0
        private var power = "off"
        override suspend fun listTools(cursor: String?) = McpToolPage(
            listOf("device_base_inquiry", "device_status_inquiry", "device_status_control").map {
                McpTool(it, "offline fixture", JsonObject(emptyMap()))
            },
        )

        override suspend fun callTool(name: String, arguments: JsonObject): McpToolReply {
            val payload = when (name) {
                "device_base_inquiry" -> {
                    calls += "catalog"
                    """{"outputs":[["endpointId","endpointName","deviceName","deviceType","positionName"],["fixture-1","strip","床边灯带","Light","fixture-room"]]}"""
                }
                "device_status_inquiry" -> {
                    calls += "read"
                    assertEquals(Json.parseToJsonElement("""{"device_ids":["fixture-1"]}"""), arguments)
                    """{"outputs":[["endpointId","status"],["fixture-1",{"on_off":"$power","online_offline":"online"}]]}"""
                }
                "device_status_control" -> {
                    calls += "write"
                    writes++
                    assertEquals(Json.parseToJsonElement(
                        """{"device_ids":["fixture-1"],"attribute":"on_off","action":"on"}"""), arguments)
                    if (applyWrite) power = (arguments.getValue("action") as JsonPrimitive).content
                    """{"message":"success"}"""
                }
                else -> error("Unexpected fixture call")
            }
            return McpToolReply(Json.parseToJsonElement(payload))
        }

        override suspend fun close() = Unit
    }
}

private fun <T> MutableList<T>.addAsUnit(item: T) { add(item) }
