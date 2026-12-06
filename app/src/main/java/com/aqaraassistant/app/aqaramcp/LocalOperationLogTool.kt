package com.aqaraassistant.app.aqaramcp

import com.aqaraassistant.app.proactive.OperationLogStore
import com.aqaraassistant.app.proactive.ProactiveOperationLogEntry
import com.aqaraassistant.llm.LlmToolDefinition
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

object LocalOperationLogTool {
    const val TOOL_NAME: String = "read_local_operation_log"

    fun definition(): LlmToolDefinition = LlmToolDefinition(
        name = TOOL_NAME,
        description = "读取本 App 本地主动操作日志（设备控制与场景执行记录，只读）。",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("since_ms") {
                    put("type", "integer")
                    put("description", "起始时间毫秒时间戳，可选")
                }
                putJsonObject("until_ms") {
                    put("type", "integer")
                    put("description", "结束时间毫秒时间戳，可选")
                }
                putJsonObject("device_query") {
                    put("type", "string")
                    put("description", "按设备动作关键词过滤，可选")
                }
                putJsonObject("limit") {
                    put("type", "integer")
                    put("description", "返回条数上限，默认 40")
                }
            }
        }
    )

    fun execute(store: OperationLogStore, args: JsonObject): String {
        val since = (args["since_ms"] as? JsonPrimitive)?.content?.toLongOrNull()
        val until = (args["until_ms"] as? JsonPrimitive)?.content?.toLongOrNull()
        val query = (args["device_query"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val limit = ((args["limit"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 40).coerceIn(1, 120)
        var entries = store.entries()
        if (since != null) entries = entries.filter { it.atMs >= since }
        if (until != null) entries = entries.filter { it.atMs <= until }
        if (query.isNotEmpty()) {
            entries = entries.filter { entry ->
                entry.displaySummary().contains(query, ignoreCase = true) ||
                    entry.actionKey.contains(query, ignoreCase = true)
            }
        }
        entries = entries.take(limit)
        if (entries.isEmpty()) return "本地操作日志为空或没有符合筛选条件的记录。"
        return entries.joinToString("\n") { it.formatLine() }
    }

    private fun ProactiveOperationLogEntry.formatLine(): String =
        "${atMs}\t${kind.name}\t${displaySummary()}"
}
