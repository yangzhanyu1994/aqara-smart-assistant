package com.aqaraassistant.app

import com.aqaraassistant.agent.AgentExecutionStatus
import com.aqaraassistant.agent.AgentToolExecutor
import com.aqaraassistant.agent.BulkLightDevice
import com.aqaraassistant.agent.BulkLightIntent
import com.aqaraassistant.agent.BulkPower
import com.aqaraassistant.agent.RoomLightLevelIntent
import com.aqaraassistant.agent.SmartHomeAgentOrchestrator
import com.aqaraassistant.agent.ToolExecutionOutcome
import com.aqaraassistant.llm.LlmEvent
import com.aqaraassistant.llm.LlmFinishReason
import com.aqaraassistant.llm.LlmGateway
import com.aqaraassistant.llm.LlmMessage
import com.aqaraassistant.llm.LlmRequest
import com.aqaraassistant.llm.LlmToolDefinition
import com.aqaraassistant.llm.LlmToolProposal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class ModelLightTurnTest {
    private fun light(id: String, room: String, name: String) = BulkLightDevice(id, room, listOf(name), true, name)
    private val lights = listOf(
        light("1", "客厅", "客厅射灯"), light("2", "客厅", "客厅主灯"),
        light("3", "客厅", "客厅灯带"), light("4", "主卧", "主卧灯带"),
        light("5", "小客厅", "小客厅主灯"),
    )
    private val rooms = listOf("客厅", "主卧", "小客厅")
    private val tools = listOf(
        BulkLightIntent.toolDefinition(), RoomLightLevelIntent.toolDefinition(),
        LlmToolDefinition("control_light", "", JsonObject(emptyMap())),
        LlmToolDefinition("aqara__fuzzy_device_batch_control", "", JsonObject(emptyMap())),
    )
    private val dim = "把客厅所有灯亮度都调到100%，打开。"

    private fun resolve(
        text: String,
        focus: ModelLightTurn.RoomFocus? = null,
        now: Long = 1_000L,
        roster: List<BulkLightDevice> = lights,
        names: List<String> = rooms,
    ) = ModelLightTurn.resolve(text, now, focus, null, roster, names)

    @Test fun explicitAndFollowUpBindSameRoomWithoutRepeatingBrightness() {
        val command = assertIs<ModelLightTurn.Batch>(resolve(dim))
        assertEquals(100, command.level?.brightness)
        assertEquals(setOf("1", "2", "3"), command.targets)
        assertEquals(listOf(RoomLightLevelIntent.TOOL_NAME), command.select(tools).map { it.name })
        assertTrue(command.accepts(LlmToolProposal("p", command.toolName, command.arguments)))
        for (p in listOf("重新打开。", "全部打开。", "全部打开客厅所有的灯。", "打开客厅所有的灯。")) {
            val next = assertIs<ModelLightTurn.Batch>(resolve(p, command.focus(1_000L)), p)
            assertEquals(BulkPower.ON, next.scope.power)
            assertEquals(command.targets, next.targets)
            assertEquals("客厅", next.scope.room)
            assertNull(next.level)
            assertEquals(setOf("room", "power"), next.arguments.keys)
            assertEquals(listOf(BulkLightIntent.TOOL_NAME), next.select(tools).map { it.name })
        }
        val off = assertIs<ModelLightTurn.Batch>(resolve("关闭客厅所有灯。"))
        assertEquals(BulkPower.OFF, off.scope.power)
        assertEquals(command.targets, off.targets)
    }

    @Test fun followUpNeverInheritsWholeHomeOrAChangedOrExpiredRoster() {
        val anchor = assertIs<ModelLightTurn.Batch>(resolve(dim)).focus(1_000L)
        val whole = assertIs<ModelLightTurn.Batch>(resolve("关闭全屋所有灯。"))
        assertNull(whole.focus(1_000L))
        assertIs<ModelLightTurn.Clarify>(resolve("全部打开。"))
        assertIs<ModelLightTurn.Clarify>(resolve("重新打开。", anchor, 91_001L))
        assertIs<ModelLightTurn.Clarify>(resolve("全部打开。", anchor, 999L))
        assertIs<ModelLightTurn.Clarify>(resolve("全部打开。", anchor, roster = lights.drop(1)))
        assertIs<ModelLightTurn.Clarify>(resolve("全部打开。", anchor, roster = lights + light("6", "客厅", "吊灯")))
        assertIs<ModelLightTurn.Clarify>(resolve("全部打开。", anchor, names = rooms + "客厅"))
        assertIs<ModelLightTurn.Clarify>(resolve("打开客厅所有灯", roster = lights.drop(3)))
        assertIs<ModelLightTurn.Clarify>(resolve("打开客厅所有灯", names = rooms + "客厅"))
        val strip = assertIs<ModelLightTurn.Batch>(resolve("关闭客厅所有灯带"))
        val on = assertIs<ModelLightTurn.Batch>(resolve("重新打开。", strip.focus(1_000L)))
        assertEquals("灯带", on.scope.deviceType)
        assertEquals(setOf("3"), on.targets)
    }

    @Test fun safeAliasUsesCanonicalNameOnlyWhenNotConflictingWithTheFullRoomList() {
        val alias = assertIs<ModelLightTurn.Batch>(resolve("打开大厅所有灯"))
        assertEquals("客厅", alias.scope.room)
        assertEquals(setOf("1", "2", "3"), alias.targets)
        assertIs<ModelLightTurn.Clarify>(resolve("打开大厅所有灯", names = rooms + "大厅"))
        assertIs<ModelLightTurn.Clarify>(resolve("打开卧室所有灯", names = rooms + "次卧"))
    }

    @Test fun modelCannotSubstituteAnUnrelatedRoomToolOrSetting() {
        val power = assertIs<ModelLightTurn.Batch>(resolve("全部打开客厅所有的灯。"))
        val level = assertIs<ModelLightTurn.Batch>(resolve(dim))
        val single = assertIs<ModelLightTurn.Single>(resolve("打开客厅主灯"))
        val other = assertIs<ModelLightTurn.Batch>(resolve("打开主卧所有灯"))
        assertFalse(power.accepts(LlmToolProposal("p", power.toolName, other.arguments)))
        assertFalse(power.accepts(LlmToolProposal("p", power.toolName, buildJsonObject { put("power", "on") })))
        assertFalse(power.accepts(LlmToolProposal("p", power.toolName, buildJsonObject {
            put("power", "on"); put("room", "客厅"); put("brightness", 25)
        })))
        assertFalse(power.accepts(LlmToolProposal("p", "aqara__fuzzy_device_batch_control", power.arguments)))
        assertFalse(level.accepts(LlmToolProposal("p", level.toolName, buildJsonObject {
            put("room", "客厅"); put("brightness", 99)
        })))
        assertFalse(level.accepts(LlmToolProposal("p", power.toolName, power.arguments)))
        assertTrue(single.accepts(LlmToolProposal("p", single.toolName, single.arguments)))
        assertFalse(single.accepts(LlmToolProposal("p", single.toolName, buildJsonObject {
            put("device_name", "客厅主灯"); put("action", "on"); put("brightness", 100)
        })))
    }

    @Test fun malformedGroupsCannotEscapeToGenericWrites() {
        val anchor = assertIs<ModelLightTurn.Batch>(resolve(dim)).focus(1_000L)
        for (p in listOf("打开客厅和主卧所有灯", "打开客厅灯和主卧灯", "这些都打开", "打开所有灯，除了主卧", "不要打开客厅所有的灯", "把客厅所有灯调到101%，打开")) {
            assertIs<ModelLightTurn.Clarify>(resolve(p, anchor), p)
        }
        assertTrue(ModelLightTurn.ambiguousGroup("客厅所有灯都开着吗？"))
        assertNull(resolve("查看所有设备状态"))
        assertNull(resolve("明天定时关闭客厅所有灯"))
        assertNull(resolve("查询客厅灯的状态"))
    }

    @Test fun actualOrchestratorNeedsTheModelProposalBeforeItsOneBoundWrite() = runBlocking {
        val bound = assertIs<ModelLightTurn.Batch>(resolve(dim))
        var requests = 0
        var writes = 0
        var streamText = ""
        val gateway = object : LlmGateway {
            override fun stream(request: LlmRequest) = flow {
                requests++
                assertEquals(0, writes)
                assertEquals(listOf(bound.toolName), request.tools.map { it.name })
                assertEquals(LlmMessage.User(dim), request.messages.last())
                emit(LlmEvent.TextDelta("已全部打开"))
                val p = LlmToolProposal("one", bound.toolName, bound.arguments)
                emit(LlmEvent.ToolProposed(p))
                emit(LlmEvent.ToolProposed(p.copy(callId = "two")))
                emit(LlmEvent.Finished(LlmFinishReason.TOOL_CALLS))
            }
        }
        val agent = SmartHomeAgentOrchestrator(
            gateway = gateway,
            executor = AgentToolExecutor { proposal, _ ->
                assertEquals(1, requests)
                assertTrue(bound.accepts(proposal))
                writes++
                ToolExecutionOutcome.Success("回读已核实开关和亮度")
            },
        )
        val result = agent.run(
            modelName = "offline",
            messages = listOf(LlmMessage.System(bound.systemInstruction()), LlmMessage.User(dim)),
            selectedTools = bound.select(tools),
            onTextDelta = { _, text -> streamText += text },
        )
        assertEquals(1, requests)
        assertEquals(1, writes)
        assertEquals("", streamText)
        assertEquals(AgentExecutionStatus.SUCCESS, result.status)
        assertEquals("回读已核实开关和亮度", result.reply)
    }
}
