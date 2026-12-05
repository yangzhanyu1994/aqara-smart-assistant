package com.aqaraassistant.app.automation.runtime

import com.aqaraassistant.app.automation.LocalAutomationRule

interface AutomationRuntimeHandler {
    suspend fun executeRule(rule: LocalAutomationRule): String
    suspend fun readSensorAttributes(endpointId: String): Map<String, String>?
}

object AutomationRuntimeBridge {
    @Volatile
    var handler: AutomationRuntimeHandler? = null
}