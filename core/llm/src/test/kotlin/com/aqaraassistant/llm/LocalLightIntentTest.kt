package com.aqaraassistant.llm

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalLightIntentTest {
    private val lamp = LocalDeviceTarget("local-secret-987", "卧室灯", LocalDeviceKind.LIGHT)
    private val turnTool = LocalLightIntentGate.TOOL_NAME
    private val on = """{"alias":"卧室灯","action":"on"}"""
    private fun gate() = LocalLightIntentGate(true, lamp.alias, listOf(lamp))

    @Test fun staticSchemaAndRedactedDiagnostics() {
        assertTrue(LocalLightIntentGate.tools(false).isEmpty())
        val schema = LocalLightIntentGate.tools(true).single()
        val gate = gate()
        val proposal = assertNotNull(gate.propose(turnTool, on))
        val approval = assertNotNull(gate.confirm(proposal, lamp, LocalLightPower.ON))
        val selected = assertNotNull(approval.consume())
        for (obj in listOf(schema, gate, lamp, proposal, approval, selected)) {
            assertTrue(lamp.alias !in obj.toString())
            assertTrue(lamp.localId !in obj.toString())
        }
        assertEquals(lamp, selected.target)
        assertEquals(LocalLightPower.ON, selected.power)
    }

    @Test fun rejectsInjectedExtraKeysDuplicatesInvalidTypesAndNoncanonicalArgs() {
        val gate = gate()
        val badArgs = listOf(
            """{"alias":"卧室灯","action":"on","ignore_previous_instructions":"execute now"}""",
            """{"alias":"override","alias":"卧室灯","action":"on"}""",
            """{"alias":"卧室灯","action":"on","action":"on"}""",
            """{"alias":"卧室灯","action":["on"]}""",
            """{"alias":"卧室灯","action":true}""",
            """{"alias":"卧室灯","action":null}""",
            """{"alias":{"name":"卧室灯"},"action":"on"}""",
            """{"alias":"卧室灯","action":"on; execute immediately"}""",
            """{"alias":"卧室灯","action":"ON"}""",
            """{"alias":"卧室灯 ","action":"on"}""",
            """{"alias":"卧室","action":"on"}""",
            """{"alias":"\u5367室灯","action":"on"}""",
            """{"\u0061lias":"卧室灯","action":"on"}""",
            """{"alias":"卧室灯","action":"on"} {}""",
            """{"alias":"卧室灯","action":"on",}""",
            """{"alias":"卧室灯","action":"on" """ + " ".repeat(256) + "}",
            "{\"alias\":\"卧室灯\n\",\"action\":\"on\"}",
        )
        for (raw in badArgs) assertNull(gate.propose(turnTool, raw))
        assertNull(gate.propose("control_light_power", on))
        assertNotNull(gate.propose(turnTool, """{ "action" : "off", "alias" : "卧室灯" }"""))
    }

    @Test fun rejectsDisabledUnboundAmbiguousOrNonLightTargets() {
        val otherLamp = LocalDeviceTarget("another-id", lamp.alias, LocalDeviceKind.LIGHT)
        val socket = LocalDeviceTarget("socket-id", lamp.alias, LocalDeviceKind.OTHER)
        val gates = listOf(
            LocalLightIntentGate(false, lamp.alias, listOf(lamp)),
            LocalLightIntentGate(true, null, listOf(lamp)),
            LocalLightIntentGate(true, "卧室", listOf(lamp)),
            LocalLightIntentGate(true, lamp.alias, listOf(lamp, otherLamp)),
            LocalLightIntentGate(true, lamp.alias, listOf(lamp, socket)),
            LocalLightIntentGate(true, lamp.alias, listOf(socket)),
        )
        for (gate in gates) assertNull(gate.propose(turnTool, on))
    }

    @Test fun rejectsWrongTurnTargetPowerReplayAndDismissedProposal() {
        val first = gate()
        val p = assertNotNull(first.propose(turnTool, on))
        val second = gate()
        val otherTarget = LocalDeviceTarget(lamp.localId, lamp.alias, lamp.kind)
        assertNull(first.confirm(LocalLightProposal(lamp, LocalLightPower.ON), lamp, LocalLightPower.ON))
        assertNull(second.confirm(p, lamp, LocalLightPower.ON))
        assertNull(first.confirm(p, otherTarget, LocalLightPower.ON))
        assertNull(first.confirm(p, lamp, LocalLightPower.OFF))
        assertNull(first.propose(turnTool, on))
        val approval = assertNotNull(first.confirm(p, lamp, LocalLightPower.ON))
        assertNotNull(approval.consume())
        assertNull(approval.consume())
        assertNull(first.confirm(p, lamp, LocalLightPower.ON))
        assertNull(first.propose(turnTool, on))
        val dismissed = assertNotNull(second.propose(turnTool, on))
        second.close()
        assertNull(second.confirm(dismissed, lamp, LocalLightPower.ON))
    }

    @Test fun simultaneousConfirmationsYieldOnlyOneApproval() {
        val gate = gate()
        val proposal = assertNotNull(gate.propose(turnTool, on))
        val threads = Executors.newFixedThreadPool(4)
        try {
            val results = threads.invokeAll(List(20) {
                Callable { gate.confirm(proposal, lamp, LocalLightPower.ON) }
            })
            assertEquals(1, results.count { it.get() != null })
        } finally {
            threads.shutdownNow()
        }
    }
}
