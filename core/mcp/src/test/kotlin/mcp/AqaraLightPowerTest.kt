package mcp

import host.ToolId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class AqaraLightPowerTest {
    private val syntheticId = "dev-fixture-1"
    private val noArgs = JsonObject(emptyMap())
    private val catalogColumns = """["endpoint id","endpoint name","device name","device type","position name","position id"]"""
    private val lampRow = """["$syntheticId","Fixture lamp output","Fixture lamp","Light","Fixture room","fixture-room"]"""
    private val outletRow = """["outlet-fixture","Fixture outlet output","Fixture outlet","Outlet","Fixture room","fixture-room"]"""
    private val ack = carrier("""{"message":"success","outputs":{"code":0}}""")
    private val businessError = carrier("""{"outputs":{"code":"ERROR.Fixture","message":"not applied"}}""")

    private fun carrier(payload: String, shape: String = "nested"): McpToolReply {
        val body = Json.parseToJsonElement(payload)
        val response = when (shape) {
            "structured" -> mapOf("structuredContent" to body)
            "text" -> mapOf("content" to JsonArray(listOf(JsonObject(mapOf(
                "type" to JsonPrimitive("text"), "text" to JsonPrimitive(payload),
            )))))
            else -> mapOf("structuredContent" to JsonObject(mapOf("result" to body)))
        }
        return McpToolReply(JsonObject(response + ("isError" to JsonPrimitive(false))))
    }

    private fun catalog(vararg rows: String, shape: String = "nested") =
        carrier("""{"outputs":[${(listOf(catalogColumns) + rows).joinToString(",")}]}""", shape)

    private fun state(power: String, id: String = syntheticId, online: String = "online", shape: String = "nested") =
        carrier("""{"outputs":[["endpoint id","status"],["$id", "{'on_off': '$power', 'online_offline': '$online'}"]]}""", shape)

    private class Fake(
        var catalog: McpToolReply,
        val states: ArrayDeque<McpToolReply> = ArrayDeque(),
        var write: () -> McpToolReply,
    ) : McpSession {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        val writes get() = calls.filter { it.first == "device_status_control" }
        override suspend fun listTools(cursor: String?) = McpToolPage(
            listOf("device_base_inquiry", "device_status_inquiry", "device_status_control", "switch_home", "scene_execute")
                .map { McpTool(it, "", JsonObject(emptyMap())) }
        )
        override suspend fun callTool(name: String, arguments: JsonObject): McpToolReply {
            calls += name to arguments
            return when (name) {
                "device_base_inquiry" -> catalog
                "device_status_inquiry" -> states.removeFirst()
                "device_status_control" -> write()
                else -> error("Unexpected tool dispatched")
            }
        }
        override suspend fun close() = Unit
    }

    private fun fake(vararg states: McpToolReply) =
        Fake(catalog(lampRow, outletRow), ArrayDeque(states.toList())) { ack }

    private fun controller(fake: Fake) = AqaraLightPowerController(McpSessionFactory { _, _ -> fake }, McpCredentialProvider { null })
    private suspend fun discover(controller: AqaraLightPowerController) =
        assertIs<AqaraLightDiscovery.Ready>(controller.discover()).endpoints.single()

    @Test
    fun discoversOnlyTypedLightsAndReadsQuotedPowerAcrossObservedCarriers() = runBlocking {
        val fake = fake(state("on", shape = "text"))
        fake.catalog = catalog(lampRow, outletRow, shape = "structured")
        val controller = controller(fake)
        val light = discover(controller)
        assertEquals("Fixture lamp", light.deviceName)
        assertFalse(light.toString().contains(syntheticId))
        assertFalse(light.toString().contains(light.deviceName))
        assertEquals(AqaraLightReading.Ready(AqaraPower.ON), controller.read(light))
        assertEquals(noArgs, fake.calls.first().second)
        assertEquals("""{"device_ids":["$syntheticId"]}""", fake.calls.last().second.toString())
        controller.close()
    }

    @Test
    fun rawIdentifiersAreNeverOfferedAsDisplayLabels() = runBlocking {
        val fake = fake()
        fake.catalog = catalog(lampRow.replace("Fixture lamp output", syntheticId))
        assertTrue(assertIs<AqaraLightDiscovery.Ready>(controller(fake).discover()).endpoints.isEmpty())
    }

    @Test
    fun nestedBusinessErrorAndHomeRequirementAreNotTransportSuccess() = runBlocking {
        val fake = fake(businessError, businessError.copy(isError = true))
        val controller = controller(fake)
        val light = discover(controller)
        assertEquals(AqaraLightReading.Unavailable(AqaraLightProblem.SERVICE_ERROR), controller.read(light))
        assertEquals(AqaraLightReading.Unavailable(AqaraLightProblem.UNAVAILABLE), controller.read(light))
        fake.catalog = carrier("""{"outputs":{"code":"ERROR.MultiHomesNeedChoice"}}""")
        assertEquals(AqaraLightDiscovery.Unavailable(AqaraLightProblem.HOME_SELECTION_REQUIRED), controller.discover())
        assertTrue(fake.writes.isEmpty())
    }

    @Test
    fun duplicateEndpointOrDisplayedTargetIsRejected() = runBlocking {
        val fake = fake()
        for (second in listOf(lampRow, lampRow.replace(syntheticId, "second-fixture"))) {
            fake.catalog = catalog(lampRow, second)
            assertEquals(AqaraLightDiscovery.Unavailable(AqaraLightProblem.AMBIGUOUS_TARGET), controller(fake).discover())
        }
    }

    @Test
    fun nonmatchingAmbiguousOrOfflineReadNeverArmsWrite() = runBlocking {
        val duplicate = carrier("""{"outputs":[["endpoint id","status"],["$syntheticId",{"on_off":"off"}],["$syntheticId",{"on_off":"off"}]]}""")
        val forgedStatus = carrier("""{"outputs":[["endpoint id","status"],["$syntheticId","{'on_off': 'off', 'on_off': 'on'}"]]}""")
        val fake = fake(state("off", id = "outlet-fixture"), duplicate, state("off", online = "offline"), forgedStatus)
        val controller = controller(fake)
        val light = discover(controller)
        assertEquals(AqaraLightReading.Unavailable(AqaraLightProblem.TARGET_CHANGED), controller.read(light))
        assertEquals(AqaraLightReading.Unavailable(AqaraLightProblem.AMBIGUOUS_TARGET), controller.read(light))
        assertEquals(AqaraLightReading.Unavailable(AqaraLightProblem.OFFLINE), controller.read(light))
        assertEquals(AqaraLightReading.Unavailable(AqaraLightProblem.UNRECOGNIZED_REPLY), controller.read(light))
        assertIs<AqaraLightChange.NotSent>(controller.setPower(light, AqaraPower.OFF, AqaraPower.ON))
        assertTrue(fake.writes.isEmpty())
    }

    @Test
    fun differentControllerOrStaleDiscoveryHandleCannotBeUsed() = runBlocking {
        val fake = fake(state("off"))
        val controller = controller(fake)
        val light = discover(controller)
        val other = controller(fake)
        val foreign = discover(other)
        assertEquals(AqaraLightReading.Unavailable(AqaraLightProblem.TARGET_CHANGED), controller.read(foreign))
        assertIs<AqaraLightReading.Ready>(controller.read(light))
        discover(controller)
        assertEquals(AqaraLightChange.NotSent(AqaraLightProblem.TARGET_CHANGED),
            controller.setPower(light, AqaraPower.OFF, AqaraPower.ON))
        assertTrue(fake.writes.isEmpty())
    }

    @Test
    fun grantIsExactAndConsumedOnce() {
        val policy = AqaraOneUseLightAuthorization()
        val light = AqaraLightEndpoint(syntheticId, "Fixture lamp", "Fixture lamp", "")
        val tool = ToolId(AqaraMcp.serverId, "device_status_control")
        fun args(id: String = syntheticId, action: String = "on", attribute: String = "on_off") =
            JsonObject(mapOf("device_ids" to JsonArray(listOf(JsonPrimitive(id))),
                "action" to JsonPrimitive(action), "attribute" to JsonPrimitive(attribute)))
        assertFalse(policy.permits(tool, args()))
        policy.grant(light, AqaraPower.ON)
        assertFalse(policy.permits(tool, args(id = "outlet-fixture")))
        assertFalse(policy.permits(tool, args(action = "off")))
        assertFalse(policy.permits(tool, args(attribute = "brightness")))
        assertFalse(policy.permits(tool, JsonObject(args() + ("value" to JsonPrimitive(1)))))
        assertFalse(policy.permits(tool, JsonObject(args() +
            ("device_ids" to JsonArray(listOf(JsonPrimitive(syntheticId), JsonPrimitive("outlet-fixture")))))))
        assertFalse(policy.permits(ToolId("other", tool.name), args()))
        assertFalse(policy.permits(ToolId(AqaraMcp.serverId, "switch_home"), noArgs))
        assertFalse(policy.permits(ToolId(AqaraMcp.serverId, "scene_execute"), noArgs))
        assertTrue(policy.permits(tool, args()))
        assertFalse(policy.permits(tool, args()))
    }

    @Test
    fun verifiesOnlyAfterIndependentReadAndConsumesDisplayedState() = runBlocking {
        val fake = fake(state("off"), state("off"), state("on"))
        val controller = controller(fake)
        val light = discover(controller)
        assertEquals(AqaraLightReading.Ready(AqaraPower.OFF), controller.read(light))
        val requests = List(2) { async { controller.setPower(light, AqaraPower.OFF, AqaraPower.ON) } }.awaitAll()
        assertEquals(1, requests.count { it == AqaraLightChange.Verified(AqaraPower.ON) })
        assertEquals(1, requests.count { it is AqaraLightChange.NotSent })
        assertEquals(listOf("device_base_inquiry", "device_status_inquiry", "device_status_inquiry",
            "device_status_control", "device_status_inquiry"), fake.calls.map { it.first })
        assertEquals(Json.parseToJsonElement("""{"device_ids":["$syntheticId"],"attribute":"on_off","action":"on"}"""),
            fake.writes.single().second)
    }

    @Test
    fun precheckStateChangeAndCrossDeviceResponseDoNotSend() = runBlocking {
        for ((next, problem) in listOf(state("on") to AqaraLightProblem.STATE_CHANGED,
            state("off", id = "outlet-fixture") to AqaraLightProblem.TARGET_CHANGED)) {
            val fake = fake(state("off"), next)
            val controller = controller(fake)
            val light = discover(controller)
            controller.read(light)
            assertEquals(AqaraLightChange.NotSent(problem), controller.setPower(light, AqaraPower.OFF, AqaraPower.ON))
            assertTrue(fake.writes.isEmpty())
        }
    }

    @Test
    fun positiveAcknowledgementWithoutMatchingReadbackIsNotSuccess() = runBlocking {
        val fake = fake(state("off"), state("off"), state("off"))
        val controller = controller(fake)
        val light = discover(controller)
        controller.read(light)
        assertEquals(AqaraLightChange.NotVerified(AqaraLightProblem.READBACK_MISMATCH, AqaraPower.OFF),
            controller.setPower(light, AqaraPower.OFF, AqaraPower.ON))
        assertIs<AqaraLightChange.NotSent>(controller.setPower(light, AqaraPower.OFF, AqaraPower.ON))
        assertEquals(1, fake.writes.size)
    }

    @Test
    fun businessAndTransportWriteFailuresStillReadButNeverRetryOrClaimSuccess() = runBlocking {
        for (write in listOf({ businessError }, { error("synthetic ambiguous delivery") })) {
            val fake = fake(state("off"), state("off"), state("on"))
            fake.write = write
            val controller = controller(fake)
            val light = discover(controller)
            controller.read(light)
            assertEquals(AqaraLightChange.NotVerified(AqaraLightProblem.WRITE_NOT_CONFIRMED, AqaraPower.ON),
                controller.setPower(light, AqaraPower.OFF, AqaraPower.ON))
            assertEquals(1, fake.writes.size)
            assertEquals("device_status_inquiry", fake.calls.last().first)
        }
    }
}
