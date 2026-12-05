package mcp

import host.ToolId
import host.ToolResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Generic discovered Aqara device endpoint (lights, wall switches, plugs, sensors, curtains, etc.). */
data class AqaraDeviceEndpoint(
    val id: String,
    val endpointName: String,
    val deviceName: String,
    val deviceType: String,
    val roomName: String,
) {
    fun matchesCatalogId(catalogId: AqaraCatalogId): Boolean = catalogId.matchesEndpointValue(id)

    fun isSwitchableType(): Boolean {
        val norm = deviceType.lowercase().filter(Char::isLetterOrDigit)
        return norm in setOf(
            "light", "lightstrip", "lighting",
            "switch", "wallswitch", "relay", "wirelessswitch",
            "outlet", "plug", "socket",
        ) || deviceName.contains("开关") || deviceName.contains("灯") || deviceName.contains("插座")
    }

    fun isLightType(): Boolean {
        val norm = deviceType.lowercase().filter(Char::isLetterOrDigit)
        return norm in setOf("light", "lightstrip", "lighting")
    }

    override fun toString() = "AqaraDeviceEndpoint(redacted)"
}

/** Parsed live status for any Aqara device: switches, lights, motion/door/cube sensors, etc. */
data class AqaraDeviceStatus(
    val online: Boolean = true,
    val power: AqaraPower? = null,
    val brightnessPercent: Int? = null,
    val colorTempKelvin: Int? = null,
    val colorValue: String? = null,
    val summary: String,
    val attributes: Map<String, String> = emptyMap(),
)

/**
 * Universal Aqara MCP device controller supporting:
 * - Discovering ALL device types (Light, Wall Switch H1, Outlet, Motion/Door/Cube sensors, etc.)
 * - Reading live status for any device & formatting sensor readings into Chinese
 * - Controlling on_off (switches, lights, outlets), brightness (action=set), and color_temperature (action=set)
 */
class AqaraDeviceController(
    factory: McpSessionFactory,
    credentials: McpCredentialProvider,
    timeoutMillis: Long = 15_000,
) {
    private val inquiryBaseTool = ToolId(AqaraMcp.serverId, "device_base_inquiry")
    private val inquiryStatusTool = ToolId(AqaraMcp.serverId, "device_status_inquiry")
    private val controlTool = ToolId(AqaraMcp.serverId, "device_status_control")
    private val runtime = McpRuntime(
        factory = factory,
        credentials = credentials,
        authorization = McpAuthorization { id, _ ->
            id == inquiryBaseTool || id == inquiryStatusTool || id == controlTool
        },
        timeoutMillis = timeoutMillis,
    ).apply { register(AqaraMcp.config()) }

    private val mutex = Mutex()
    private var discoveredById: Map<String, AqaraDeviceEndpoint> = emptyMap()

    suspend fun discoverAll(): List<AqaraDeviceEndpoint>? = mutex.withLock {
        val result = runtime.invoke(inquiryBaseTool, "{}") as? ToolResult.Success ?: return@withLock null
        val list = UniversalReply.parseCatalog(result.contentJson) ?: return@withLock null
        discoveredById = list.associateBy { it.id }
        list
    }

    suspend fun readStatus(endpointId: String): AqaraDeviceStatus? = mutex.withLock {
        val args = JsonObject(mapOf("device_ids" to JsonArray(listOf(JsonPrimitive(endpointId)))))
        val result = runtime.invoke(inquiryStatusTool, args.toString()) as? ToolResult.Success ?: return@withLock null
        UniversalReply.parseStatus(result.contentJson, endpointId)
    }

    suspend fun setPower(endpointId: String, desired: AqaraPower): AqaraDeviceStatus? = mutex.withLock {
        val args = JsonObject(
            mapOf(
                "device_ids" to JsonArray(listOf(JsonPrimitive(endpointId))),
                "attribute" to JsonPrimitive("on_off"),
                "action" to JsonPrimitive(desired.wire),
            ),
        )
        val readArgs = JsonObject(mapOf("device_ids" to JsonArray(listOf(JsonPrimitive(endpointId)))))
        val fallbackSummary = if (desired == AqaraPower.ON) "已开启" else "已关闭"
        val readDelaysMs = longArrayOf(450L, 900L, 1_350L)
        var lastParsed: AqaraDeviceStatus? = null
        var acknowledged = false
        for (attempt in readDelaysMs.indices) {
            val write = runtime.invoke(controlTool, args.toString()) as? ToolResult.Success ?: return@withLock null
            if (!UniversalReply.acknowledged(write.contentJson)) return@withLock null
            acknowledged = true
            kotlinx.coroutines.delay(readDelaysMs[attempt])
            val read = runtime.invoke(inquiryStatusTool, readArgs.toString()) as? ToolResult.Success
            val parsed = read?.let { UniversalReply.parseStatus(it.contentJson, endpointId) }
            lastParsed = parsed
            if (parsed != null && parsed.power == desired) {
                return@withLock parsed
            }
            if (parsed == null || parsed.power == null) {
                return@withLock (parsed ?: AqaraDeviceStatus(online = true, power = desired, summary = fallbackSummary))
                    .copy(power = desired, summary = fallbackSummary)
            }
        }
        if (acknowledged) {
            val base = lastParsed ?: AqaraDeviceStatus(online = true, summary = fallbackSummary)
            return@withLock base.copy(
                power = desired,
                brightnessPercent = if (desired == AqaraPower.OFF) null else base.brightnessPercent,
                colorTempKelvin = if (desired == AqaraPower.OFF) null else base.colorTempKelvin,
                summary = fallbackSummary,
            )
        }
        null
    }

    suspend fun setBrightness(endpointId: String, percent: Int): Boolean = mutex.withLock {
        val clamped = percent.coerceIn(1, 100)
        val args = JsonObject(
            mapOf(
                "device_ids" to JsonArray(listOf(JsonPrimitive(endpointId))),
                "attribute" to JsonPrimitive("brightness"),
                "action" to JsonPrimitive("set"),
                "value" to JsonPrimitive(clamped.toString()),
            ),
        )
        val write = runtime.invoke(controlTool, args.toString()) as? ToolResult.Success ?: return@withLock false
        UniversalReply.acknowledged(write.contentJson)
    }

    suspend fun setColorTemperature(endpointId: String, kelvin: Int): Boolean = mutex.withLock {
        val clamped = kelvin.coerceIn(2700, 6500)
        val args = JsonObject(
            mapOf(
                "device_ids" to JsonArray(listOf(JsonPrimitive(endpointId))),
                "attribute" to JsonPrimitive("color_temperature"),
                "action" to JsonPrimitive("set"),
                "value" to JsonPrimitive(clamped.toString()),
            ),
        )
        val write = runtime.invoke(controlTool, args.toString()) as? ToolResult.Success ?: return@withLock false
        UniversalReply.acknowledged(write.contentJson)
    }

    suspend fun setColor(endpointId: String, colorValue: String, fallbackName: String? = null): Boolean = mutex.withLock {
        val primary = colorValue.trim()
        if (primary.isEmpty()) return@withLock false
        val candidates = listOfNotNull(primary, fallbackName?.trim()?.takeIf { it.isNotEmpty() && !it.equals(primary, true) })
        for (candidate in candidates) {
            val args = JsonObject(
                mapOf(
                    "device_ids" to JsonArray(listOf(JsonPrimitive(endpointId))),
                    "attribute" to JsonPrimitive("color"),
                    "action" to JsonPrimitive("set"),
                    "value" to JsonPrimitive(candidate),
                ),
            )
            val write = runtime.invoke(controlTool, args.toString()) as? ToolResult.Success
            if (write != null && UniversalReply.acknowledged(write.contentJson)) {
                return@withLock true
            }
        }
        false
    }

    suspend fun close() = mutex.withLock {
        discoveredById = emptyMap()
        runtime.unregister(AqaraMcp.serverId)
        Unit
    }
}

private object UniversalReply {
    private fun parseObj(source: String): JsonObject? {
        if (source.length > 512_000) return null
        return try {
            Json.parseToJsonElement(source.trim()) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun extractPayloads(source: String): List<JsonObject> {
        val outer = parseObj(source) ?: return emptyList()
        val carriers = mutableListOf<JsonObject>()
        if ("outputs" in outer || "result" in outer || "message" in outer) carriers += outer
        (outer["structuredContent"] as? JsonObject)?.let(carriers::add)
        val blocks = (outer["content"] as? JsonArray).orEmpty()
        for (block in blocks) {
            if (block !is JsonObject || block["type"].str() != "text") continue
            val raw = block["text"].str()?.trim() ?: continue
            val json = if (raw.startsWith("```") && raw.endsWith("```")) {
                raw.substringAfter('\n', "").removeSuffix("```").trim()
            } else raw
            if (json.startsWith("{")) parseObj(json)?.let(carriers::add)
        }
        return carriers.distinct().map { (it["result"] as? JsonObject) ?: it }.distinct()
    }

    private fun extractTable(payloads: List<JsonObject>): Pair<Map<String, Int>, List<JsonArray>>? {
        for (p in payloads) {
            val data = p["outputs"] as? JsonArray ?: continue
            val head = data.firstOrNull() as? JsonArray ?: continue
            val cols = head.mapIndexedNotNull { idx, el ->
                el.str()?.lowercase()?.filter(Char::isLetterOrDigit)?.takeIf { it.isNotEmpty() }?.let { it to idx }
            }.toMap()
            val rows = data.drop(1).mapNotNull { (it as? JsonArray)?.takeIf { r -> r.size == head.size } }
            return cols to rows
        }
        return null
    }

    fun parseCatalog(source: String): List<AqaraDeviceEndpoint>? {
        val (cols, rows) = extractTable(extractPayloads(source)) ?: return null
        val idCol = cols["endpointid"] ?: return null
        val epNameCol = cols["endpointname"]
        val devNameCol = cols["devicename"] ?: return null
        val typeCol = cols["devicetype"] ?: return null
        val roomCol = cols["positionname"]
        return rows.mapNotNull { row ->
            val id = (row.getOrNull(idCol) as? JsonPrimitive)?.takeUnless { it == JsonNull }?.content?.trim()
                ?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val devName = row.getOrNull(devNameCol).str()?.trim().orEmpty()
            val epName = epNameCol?.let { row.getOrNull(it).str()?.trim() }.orEmpty().ifEmpty { devName }
            val type = row.getOrNull(typeCol).str()?.trim().orEmpty()
            val room = roomCol?.let { row.getOrNull(it).str()?.trim() }.orEmpty()
            AqaraDeviceEndpoint(id, epName, devName, type, room)
        }
    }

    private val pairRegex = Regex("""\s*(['"])([a-zA-Z0-9_]+)\1\s*:\s*(?:(['"])([^'"]*)\3|(-?\d+(?:\.\d+)?|true|false))\s*""")

    private fun parseAttributes(cell: JsonElement?): Map<String, String> {
        if (cell is JsonObject) {
            return cell.mapNotNull { (k, v) ->
                val p = v as? JsonPrimitive ?: return@mapNotNull null
                if (p == JsonNull) null else k.lowercase() to p.content.trim()
            }.toMap()
        }
        val raw = cell.str()?.trim() ?: return emptyMap()
        if (raw.startsWith("{") && raw.endsWith("}")) {
            val body = raw.substring(1, raw.lastIndex)
            val map = linkedMapOf<String, String>()
            var cursor = 0
            while (cursor < body.length) {
                val m = pairRegex.matchAt(body, cursor) ?: break
                val k = m.groupValues[2].lowercase()
                val v = if (m.groupValues[3].isNotEmpty()) m.groupValues[4] else m.groupValues[5]
                map[k] = v.trim()
                cursor = m.range.last + 1
                if (cursor < body.length && body[cursor] == ',') cursor++ else break
            }
            if (map.isNotEmpty()) return map
        }
        return if (raw.isNotEmpty()) mapOf("status" to raw) else emptyMap()
    }

    fun parseStatus(source: String, endpointId: String): AqaraDeviceStatus? {
        val (cols, rows) = extractTable(extractPayloads(source)) ?: return null
        val idCol = cols["endpointid"] ?: return null
        val statusCol = cols["status"] ?: return null
        val row = rows.firstOrNull { r ->
            (r.getOrNull(idCol) as? JsonPrimitive)?.content?.trim() == endpointId
        } ?: rows.singleOrNull() ?: return null
        val attrs = parseAttributes(row.getOrNull(statusCol))
        val online = attrs["online_offline"]?.lowercase() != "offline"
        val power = when (attrs["on_off"]?.lowercase() ?: attrs["switch"]?.lowercase()) {
            "on", "1", "true" -> AqaraPower.ON
            "off", "0", "false" -> AqaraPower.OFF
            else -> null
        }
        val brightness = attrs["brightness"]?.removeSuffix("%")?.toIntOrNull()?.takeIf { it in 0..100 }
        val kelvin = attrs["color_temperature"]?.removeSuffix("K")?.removeSuffix("k")?.toIntOrNull()?.takeIf { it in 1500..10000 }
        val summary = formatSummary(online, power, brightness, kelvin, attrs)
        return AqaraDeviceStatus(
            online = online,
            power = power,
            brightnessPercent = brightness,
            colorTempKelvin = kelvin,
            summary = summary,
            attributes = attrs,
        )
    }

    private fun formatSummary(
        online: Boolean,
        power: AqaraPower?,
        brightness: Int?,
        kelvin: Int?,
        attrs: Map<String, String>,
    ): String {
        if (!online) return "离线"
        val parts = mutableListOf<String>()
        if (power != null) {
            parts += if (power == AqaraPower.ON) "已开启" else "已关闭"
            if (power == AqaraPower.ON) {
                brightness?.let { parts += "$it%" }
                kelvin?.let { parts += "${it}K" }
            }
        }
        // Door / Window contact sensors
        val contact = attrs["open_close"] ?: attrs["contact"] ?: attrs["window_door"] ?: attrs["door_state"]
        if (contact != null) {
            parts += when (contact.lowercase()) {
                "open", "opened", "1", "true" -> "已打开"
                "close", "closed", "0", "false" -> "已关闭"
                else -> contact
            }
        }
        // Human / Motion / Occupancy sensors
        val motion = attrs["motion"] ?: attrs["occupancy"] ?: attrs["presence"] ?: attrs["human_motion"] ?: attrs["someone_move"]
        if (motion != null) {
            parts += when (motion.lowercase()) {
                "detected", "occupied", "present", "motion", "someone", "1", "true" -> "有人移动"
                "clear", "unoccupied", "no_motion", "nobody", "none", "0", "false" -> "无人"
                else -> motion
            }
        }
        // Cube controller / Wireless action
        val action = attrs["action"] ?: attrs["gesture"] ?: attrs["cube_action"] ?: attrs["rotate"]
        if (action != null && action.isNotBlank()) {
            parts += when (action.lowercase()) {
                "shake" -> "摇一摇"
                "flip90" -> "翻转90°"
                "flip180" -> "翻转180°"
                "tap_twice", "double_tap" -> "轻敲两下"
                "move", "slide" -> "平移"
                "rotate" -> "旋转"
                "single", "click" -> "单击"
                "double" -> "双击"
                "long_press" -> "长按"
                else -> "动作：$action"
            }
        }
        // Illuminance / Temp / Humidity / Battery
        (attrs["illuminance"] ?: attrs["lux"])?.takeIf { it.isNotBlank() }?.let { parts += "光照 $it" }
        attrs["temperature"]?.takeIf { it.isNotBlank() }?.let { parts += if (it.endsWith("°") || it.endsWith("C")) it else "${it}°C" }
        attrs["humidity"]?.takeIf { it.isNotBlank() }?.let { parts += if (it.endsWith("%")) "湿度 $it" else "湿度 $it%" }
        attrs["battery"]?.takeIf { it.isNotBlank() }?.let { parts += if (it.endsWith("%")) "电量 $it" else "电量 $it%" }

        if (parts.isNotEmpty()) return parts.joinToString(" · ")
        val remaining = attrs.entries
            .filter { it.key != "online_offline" && it.value.isNotBlank() }
            .take(2)
            .joinToString(" · ") { "${it.key}: ${it.value}" }
        return remaining.ifBlank { "在线" }
    }

    fun acknowledged(source: String): Boolean {
        val payloads = extractPayloads(source)
        if (payloads.isEmpty()) return false
        return payloads.all { obj ->
            val msg = obj["message"].str().orEmpty()
            val code = (obj["code"] as? JsonPrimitive)?.content?.lowercase()
            val error = obj["error"]
            val hasErr = (error != null && error != JsonNull && (error as? JsonPrimitive)?.content?.lowercase() !in setOf("", "0", "false")) ||
                (code != null && code !in setOf("0", "200", "ok", "success")) ||
                Regex("""(?i)fail|error|失败|错误""").containsMatchIn(msg)
            !hasErr
        }
    }
}
