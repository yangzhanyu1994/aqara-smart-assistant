package com.aqaraassistant.app.aqaramcp

import com.aqaraassistant.app.custommcp.CustomMcpRuntime
import mcp.McpToolPayloadInspector

object LlmDeviceControlPolicy {
    const val SYSTEM_TOOL_DISCIPLINE: String =
        "开关灯/调光/控设备：必须先调用 control_light（参数 device_name + action on/off，可含亮度/色温）" +
            "或 aqara__device_status_control / aqara__fuzzy_device_batch_control，并根据工具返回原文向用户汇报。" +
            "严禁在未调用上述工具、或工具返回失败/含 ERROR/失败/未改变/未找到 时声称「已关灯」「已开灯」「已调好」。" +
            "用户只说「关灯/开灯」且未指明房间时，根据设备列表推断最可能的一盏灯再调用 control_light。"

    val LOCAL_CONTROL_TOOL_NAMES: Set<String> = setOf("control_light", "run_scene")

    val AQARA_WRITE_REMOTE_NAMES: Set<String> = setOf(
        "device_status_control",
        "fuzzy_device_batch_control",
        "scene_run",
    )

    fun isDeviceWriteTool(llmToolName: String): Boolean {
        if (llmToolName in LOCAL_CONTROL_TOOL_NAMES) return true
        val remote = AqaraMcpToolNaming.parseRemoteToolName(llmToolName) ?: return false
        return remote in AQARA_WRITE_REMOTE_NAMES
    }

    fun toolResultLooksLikeFailure(toolResult: String): Boolean {
        val trimmed = toolResult.trim()
        if (trimmed.isEmpty()) return true
        val failureMarkers = listOf(
            "未成功", "失败", "未改变", "没有找到", "未找到", "未配置", "不可用",
            "tool_error", "not_authorized", "outcome_unknown", "ERROR.", "✕",
        )
        if (failureMarkers.any { marker -> trimmed.contains(marker, ignoreCase = true) }) return true
        return false
    }

    fun classifyMcpJson(rawJson: String, serviceName: String, toolName: String): Pair<Boolean, String> {
        val element = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(rawJson) }.getOrNull()
        val businessFailure = element != null && McpToolPayloadInspector.indicatesFailure(element)
        val formatted = if (element != null) {
            CustomMcpRuntime.formatToolResult(serviceName, toolName, element, isError = businessFailure)
        } else {
            rawJson
        }
        val textualFailure = businessFailure || toolResultLooksLikeFailure(formatted)
        val message = if (textualFailure) {
            "【设备控制未确认成功】$formatted"
        } else {
            formatted
        }
        return textualFailure to message
    }
}