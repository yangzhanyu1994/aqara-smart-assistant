package com.aqaraassistant.app.aqaramcp

import com.aqaraassistant.agent.AgentExecutionStatus
import com.aqaraassistant.agent.AgentToolExecutor
import com.aqaraassistant.agent.BulkLightDevice
import com.aqaraassistant.agent.BulkLightIntent
import com.aqaraassistant.agent.RoomLightLevelIntent
import com.aqaraassistant.agent.SmartHomeAgentOrchestrator
import com.aqaraassistant.app.ModelLightTurn
import com.aqaraassistant.llm.LlmEvent
import com.aqaraassistant.llm.LlmFinishReason
import com.aqaraassistant.llm.LlmGateway
import com.aqaraassistant.llm.LlmMessage
import com.aqaraassistant.llm.LlmRequest
import com.aqaraassistant.llm.LlmToolProposal
import kotlinx.coroutines.flow.flow
import com.aqaraassistant.agent.RoomLightLevelCommand
import com.aqaraassistant.agent.ToolExecutionOutcome
import host.LocalExecutionAttempt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import mcp.AqaraCatalogResult
import mcp.AqaraDeviceController
import mcp.AqaraDeviceStatus
import mcp.AqaraHomeCatalog
import mcp.AqaraPower
import mcp.DeviceVerifyOutcome
import mcp.McpCredentialProvider
import mcp.McpSession
import mcp.McpSessionFactory
import mcp.McpTool
import mcp.McpToolPage
import mcp.McpToolReply

class RoomLightLevelExecutionTest {
    @Test fun screenshotTurnThroughModelAndRealController() = runTest {
        val text = "把客厅所有灯亮度都调到100%，打开。"
        val roster = listOf(
            BulkLightDevice("a", "客厅", listOf("主灯"), true, "主灯"),
            BulkLightDevice("b", "客厅", listOf("灯带"), true, "灯带"),
            BulkLightDevice("otherRoom", "主卧", listOf("主卧灯"), true, "主卧灯"),
        )
        val turn = assertIs<ModelLightTurn.Batch>(ModelLightTurn.resolve(text, 1000, null, null, roster, listOf("客厅", "主卧")))
        assertEquals(setOf("a", "b"), turn.targets)
        val scopedTools = turn.select(listOf(BulkLightIntent.toolDefinition(), RoomLightLevelIntent.toolDefinition()))
        var rounds = 0
        var executions = 0
        val f = Fixture()
        val gateway = object : LlmGateway {
            override fun stream(request: LlmRequest) = flow {
                rounds++
                assertEquals(listOf(RoomLightLevelIntent.TOOL_NAME), request.tools.map { it.name })
                assertTrue(f.writes.isEmpty())
                emit(LlmEvent.TextDelta("已经全部打开！"))
                emit(LlmEvent.ToolProposed(LlmToolProposal("1", turn.toolName, turn.arguments)))
                emit(LlmEvent.ToolProposed(LlmToolProposal("2", turn.toolName, turn.arguments)))
                emit(LlmEvent.Finished(LlmFinishReason.TOOL_CALLS))
            }
        }
        val result = SmartHomeAgentOrchestrator(gateway, AgentToolExecutor { proposal, _ ->
            assertTrue(turn.accepts(proposal))
            executions++
            f.execute()
        }).run("mock", listOf(LlmMessage.User(text)), scopedTools, onTextDelta = { _, _ ->
            throw AssertionError("Model text shown before readback")
        })
        assertEquals(AgentExecutionStatus.SUCCESS, result.status)
        assertTrue(result.reply.contains("100%"))
        assertEquals(1, rounds)
        assertEquals(1, executions)
        assertEquals(listOf("a:on_off", "a:brightness", "b:on_off", "b:brightness"), f.writes)
        assertEquals(listOf("a", "b"), f.reads)
    }

    @Test fun actualControllerWritesOnThenExactLevelOncePerVisibleRoomLight() = runTest {
        val f = Fixture()
        val result = assertIs<ToolExecutionOutcome.Success>(f.execute())
        assertTrue(result.verified)
        assertTrue(result.payload.contains("100%"))
        assertFalse(result.payload.contains("主卧"))
        assertEquals(listOf("a:on_off", "a:brightness", "b:on_off", "b:brightness"), f.writes)
        assertEquals(listOf("a", "b"), f.reads)
        assertEquals(List(2) { LocalExecutionAttempt.READBACK_VERIFIED }, f.audit)
        assertEquals(listOf(100, 100), f.statuses.map { it.brightnessPercent })
    }

    @Test fun staleOffMissingBrightnessOfflineAndNearMissAreNotVerified() = runTest {
        for ((attributes, detail) in listOf(
            """{"on_off":"off","brightness":100}""" to "仍为关闭",
            """{"on_off":"on"}""" to "未回报亮度",
            """{"on_off":"on","brightness":100,"online_offline":"offline"}""" to "设备离线",
            """{"on_off":"on","brightness":98}""" to "98%",
        )) {
            val f = Fixture().apply { secondStatus = attributes }
            val result = assertIs<ToolExecutionOutcome.SubmittedUnconfirmed>(f.execute())
            assertTrue(result.payload.contains("主灯"))
            assertTrue(result.payload.contains(detail), result.payload)
            assertEquals(listOf(LocalExecutionAttempt.READBACK_VERIFIED, LocalExecutionAttempt.DELIVERY_UNKNOWN), f.audit)
            assertEquals(4, f.writes.size)
        }
    }

    @Test fun ambiguousAndForeignReadbackNeverProveSuccess() = runTest {
        for (fault in listOf("duplicate", "foreign")) {
            val f = Fixture().apply { readFault = fault }
            val result = assertIs<ToolExecutionOutcome.SubmittedUnconfirmed>(f.execute())
            assertTrue(result.payload.contains("未收到可核对的状态"))
            assertEquals(listOf("a", "b", "b"), f.reads)
            assertEquals(1, f.statuses.size)
            assertEquals(4, f.writes.size)
        }
    }

    @Test fun partialWriteGetsReadOnlyReconciliationWithoutReplay() = runTest {
        val f = Fixture().apply {
            failWrite = "b:brightness"
            secondStatus = """{"on_off":"on","brightness":20}"""
        }
        val result = assertIs<ToolExecutionOutcome.OutcomeUnknown>(f.execute())
        assertTrue(result.reason.contains("20%"))
        assertEquals(listOf("a:on_off", "a:brightness", "b:on_off", "b:brightness"), f.writes)
        assertEquals(listOf("a", "b"), f.reads)
        val rejectedPower = Fixture().apply { failWrite = "b:on_off" }
        assertIs<ToolExecutionOutcome.OutcomeUnknown>(rejectedPower.execute())
        assertEquals(listOf("a:on_off", "a:brightness", "b:on_off"), rejectedPower.writes)
    }

    @Test fun contradictoryServiceFailureStopsSettingsAndCannotVerifyAStaleTable() = runTest {
        val nack = Fixture().apply { failWrite = "b:on_off:conflict" }
        assertIs<ToolExecutionOutcome.OutcomeUnknown>(nack.execute())
        assertEquals(listOf("a:on_off", "a:brightness", "b:on_off"), nack.writes)
        val stale = Fixture().apply { readFault = "conflict" }
        assertIs<ToolExecutionOutcome.SubmittedUnconfirmed>(stale.execute())
        assertEquals(listOf("a", "b", "b"), stale.reads)
        assertEquals(1, stale.statuses.size)
        assertEquals(4, stale.writes.size)
    }

    @Test fun strictPowerRequiresOneMatchingOnlineRowAndNoErrorEnvelope() = runTest {
        val good = Fixture()
        assertEquals(DeviceVerifyOutcome.VERIFIED, good.power().outcome)
        assertEquals(listOf("b:on_off"), good.writes)
        for (fault in listOf("foreign", "duplicate", "conflict")) {
            val f = Fixture().apply { readFault = fault }
            val result = f.power()
            assertEquals(DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED, result.outcome, fault)
            assertEquals(null, result.actualStatus)
            assertEquals(listOf("b:on_off"), f.writes)
            assertEquals(listOf("b", "b", "b"), f.reads)
        }
        val offline = Fixture().apply { secondStatus = """{"on_off":"on","online_offline":"offline"}""" }
        assertEquals(DeviceVerifyOutcome.STATE_MISMATCH, offline.power().outcome)
        val nack = Fixture().apply { failWrite = "b:on_off:conflict" }
        assertEquals(DeviceVerifyOutcome.FAILED, nack.power().outcome)
        assertTrue(nack.reads.isEmpty())
    }

    @Test fun strictPowerIsBoundToTheCurrentHomeBeforeAndAfterDispatch() = runTest {
        val before = Fixture()
        assertEquals(DeviceVerifyOutcome.FAILED, before.power(active = false).outcome)
        assertTrue(before.writes.isEmpty())
        val after = Fixture().apply { driftAfterPower = true }
        val result = after.power()
        assertEquals(DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED, result.outcome)
        assertEquals(null, result.actualStatus)
        assertEquals(listOf("b:on_off"), after.writes)
        assertTrue(after.reads.isEmpty())
    }

    @Test fun changedEndpointIdentityOrDuplicateTargetStopsBeforeAnyWrite() = runTest {
        for (fault in listOf("renamed", "moved", "replaced", "duplicate", "type")) {
            val f = Fixture().apply { catalogFault = fault }
            assertIs<ToolExecutionOutcome.Failed>(f.execute())
            assertTrue(f.writes.isEmpty(), fault)
        }
    }

    @Test fun aPlugNamedLikeALightIsNotALight() = runTest {
        val f = Fixture().apply { includePlug = true }
        val result = assertIs<ToolExecutionOutcome.SubmittedUnconfirmed>(f.execute())
        assertTrue(result.payload.contains("设备类型不是灯具"))
        assertTrue(f.writes.none { it.startsWith("plug:") })
    }

    @Test fun failureAfterOneVerifiedLightRetainsThatReadbackAndStops() = runTest {
        val f = Fixture().apply { interruptOnSecondStatus = true }
        val result = assertIs<ToolExecutionOutcome.OutcomeUnknown>(f.execute())
        assertTrue(result.reason.contains("100%：主灯"))
        assertTrue(result.reason.contains("灯带（操作中断，结果未知）"))
        assertEquals(listOf(LocalExecutionAttempt.READBACK_VERIFIED, LocalExecutionAttempt.DELIVERY_UNKNOWN), f.audit)
        assertEquals(4, f.writes.size)
    }

    @Test fun changedHomeOrCancellationAbortsRemainingWrites() = runTest {
        val moved = Fixture().apply { driftAfterPower = true }
        assertIs<ToolExecutionOutcome.OutcomeUnknown>(moved.execute())
        assertEquals(listOf("a:on_off"), moved.writes)
        assertTrue(moved.statuses.isEmpty())
        assertEquals(listOf(LocalExecutionAttempt.DELIVERY_UNKNOWN), moved.audit)
        val stopped = Fixture().apply { cancelAfterPower = true }
        assertFailsWith<CancellationException> { stopped.execute() }
        assertEquals(listOf("a:on_off"), stopped.writes)
    }

    /** The MCP transport alone is synthetic. Catalog parsing, dispatch and keyed readback are production code. */
    private class Fixture : McpSession {
        val writes = mutableListOf<String>()
        val reads = mutableListOf<String>()
        val audit = mutableListOf<LocalExecutionAttempt>()
        val statuses = mutableListOf<AqaraDeviceStatus>()
        var secondStatus = ok
        var readFault = ""
        var catalogFault = ""
        var failWrite = ""
        var includePlug = false
        var driftAfterPower = false
        var cancelAfterPower = false
        var interruptOnSecondStatus = false
        private var current = true
        private var catalogRead = false

        suspend fun power(active: Boolean = true): mcp.VerifiedDeviceActionResult {
            val controller = AqaraDeviceController(McpSessionFactory { _, _ -> this }, McpCredentialProvider { "offline" })
            return try {
                controller.setPowerVerified("b", AqaraPower.ON, strictIdentity = true, stillCurrent = { active && current })
            } finally {
                controller.close()
            }
        }

        suspend fun execute(): ToolExecutionOutcome {
            val factory = McpSessionFactory { _, _ -> this }
            val credentials = McpCredentialProvider { "offline" }
            val catalog = AqaraHomeCatalog(factory, credentials)
            val snapshot = assertIs<AqaraCatalogResult.Ready>(catalog.refresh()).snapshot
            catalog.close()
            val visible = snapshot.devices.filter {
                it.room?.name == "客厅" && it.deviceName != "隐藏灯" && (includePlug || it.deviceType != "Plug")
            }.associate { it.id to it.deviceName }
            val controller = AqaraDeviceController(factory, credentials)
            return try {
                RoomLightLevelExecution.execute(
                    RoomLightLevelCommand("客厅", 100), snapshot, visible, controller,
                    stillCurrent = {
                        if (cancelAfterPower && writes.isNotEmpty()) throw CancellationException("offline cancellation")
                        current
                    },
                    onStatus = { _, status ->
                        if (interruptOnSecondStatus && statuses.isNotEmpty()) error("offline interruption")
                        statuses += status
                    },
                    onAudit = { audit += it },
                )
            } finally {
                controller.close()
            }
        }

        override suspend fun listTools(cursor: String?) = McpToolPage(
            listOf("all_homes_inquiry", "position_base_inquiry", "device_base_inquiry", "device_status_inquiry", "device_status_control")
                .map { McpTool(it, "offline fixture", JsonObject(emptyMap())) },
        )

        override suspend fun callTool(name: String, arguments: JsonObject): McpToolReply {
            fun id() = arguments.getValue("device_ids").jsonArray.single().jsonPrimitive.content
            val payload = when (name) {
                "all_homes_inquiry" -> """{"outputs":[["homeId","homeName"],["h","家庭"]]}"""
                "position_base_inquiry" -> """{"outputs":[["positionId","positionName"],["r","客厅"],["s","主卧"]]}"""
                "device_base_inquiry" -> {
                    val fault = if (catalogRead) catalogFault else ""
                    catalogRead = true
                    val second = """["b","灯带","灯带","LightStrip","r","客厅"]"""
                    val row = when (fault) {
                        "renamed" -> second.replace("灯带", "其他")
                        "moved" -> second.replace("客厅", "主卧")
                        "replaced" -> second.replace("\"b\"", "\"other\"")
                        "duplicate" -> "$second,$second"
                        "type" -> second.replace("LightStrip", "Plug")
                        else -> second
                    }
                    """{"outputs":[["endpointId","endpointName","deviceName","deviceType","positionId","positionName"],
                       ["a","主灯","主灯","Light","r","客厅"],$row,
                       ["hidden","隐藏灯","隐藏灯","Light","r","客厅"],
                       ["plug","落地灯","落地灯","Plug","r","客厅"],
                       ["otherRoom","主卧灯","主卧灯","Light","s","主卧"]]}"""
                }
                "device_status_control" -> {
                    val id = id()
                    val attr = arguments.getValue("attribute").jsonPrimitive.content
                    val expected = when (attr) {
                        "on_off" -> """{"device_ids":["$id"],"attribute":"on_off","action":"on"}"""
                        "brightness" -> """{"device_ids":["$id"],"attribute":"brightness","action":"set","value":"100"}"""
                        else -> throw AssertionError("unexpected write")
                    }
                    assertEquals(Json.parseToJsonElement(expected), arguments)
                    writes += "$id:$attr"
                    if (driftAfterPower) current = false
                    when (failWrite) {
                        writes.last() -> """{"code":400,"message":"error"}"""
                        writes.last() + ":conflict" -> """{"success":false,"result":{"message":"success"}}"""
                        else -> """{"message":"success"}"""
                    }
                }
                "device_status_inquiry" -> {
                    val id = id()
                    reads += id
                    val rows = when {
                        id != "b" -> """["$id",$ok]"""
                        readFault == "duplicate" -> """["b",$ok],["b",$ok]"""
                        readFault == "foreign" -> """["another",$ok]"""
                        else -> """["b",$secondStatus]"""
                    }
                    val table = """{"outputs":[["endpointId","status"],$rows]}"""
                    if (id == "b" && readFault == "conflict") {
                        """{"status":"failed","structuredContent":$table}"""
                    } else table
                }
                else -> throw AssertionError("unexpected tool")
            }
            return McpToolReply(Json.parseToJsonElement(payload))
        }

        override suspend fun close() = Unit
    }

    private companion object {
        const val ok = """{"on_off":"on","brightness":"100","online_offline":"online"}"""
    }
}
