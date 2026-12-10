package com.aqaraassistant.agent

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class AgentPerformanceDiagnosticTest {
    @Test
    fun emitsOnlyFixedFieldsAndDurations() {
        val result = AgentTurnResult(
            reply = "private-reply",
            status = AgentExecutionStatus.PARTIAL_SUCCESS,
            traces = listOf(
                AgentStepTrace(1, "private-tool", "SUCCESS", 120L, "private-payload"),
                AgentStepTrace(2, "private-device", "FAILED", 80L, "private-error"),
            ),
            metrics = AgentInferenceMetrics(
                isLocalModel = true,
                modelName = "private-model",
                ttftMs = 300L,
                totalMs = 900L,
                toolCallsCount = 2,
                selectedToolsCount = 3,
            ),
        )
        val line = result.performanceDiagnosticLine()
        assertEquals(
            "agent status=PARTIAL_SUCCESS local=true totalMs=900 ttftMs=300 calls=2 selected=3 toolMs=200 toolRounds=2",
            line,
        )
        assertFalse(line.contains("private-"))
    }
}
