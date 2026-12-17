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

/** 设备写入后的状态回读核查结果枚举。 */
enum class DeviceVerifyOutcome {
    /** 独立只读回读确认物理状态已与目标一致。 */
    VERIFIED,
    /** 指令已获服务端接受，但设备暂未上报可核查属性，无法确认最终状态。 */
    SUBMITTED_UNCONFIRMED,
    /** 多次限时只读回读后，真实状态仍与期望不一致。 */
    STATE_MISMATCH,
    /** 写入调用失败或未被服务端确认。 */
    FAILED,
}

/** 单次受控设备操作与回读核查结果。 */
data class VerifiedDeviceActionResult(
    val outcome: DeviceVerifyOutcome,
    val actualStatus: AqaraDeviceStatus?,
    val message: String,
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

    /** Bounded batch read; missing, foreign, or duplicate rows must never be attributed to another device. */
    suspend fun readStatuses(endpointIds: List<String>): Map<String, AqaraDeviceStatus> = mutex.withLock {
        val ids = endpointIds.filter { it.isNotBlank() }.distinct()
        if (ids.isEmpty() || ids.size > 6) return@withLock emptyMap()
        val args = JsonObject(mapOf("device_ids" to JsonArray(ids.map { JsonPrimitive(it) })))
        val result = runtime.invoke(inquiryStatusTool, args.toString()) as? ToolResult.Success ?: return@withLock emptyMap()
        ids.mapNotNull { id ->
            UniversalReply.parseStatus(result.contentJson, id, requireExactId = true)?.let { id to it }
        }.toMap()
    }

    suspend fun setPower(endpointId: String, desired: AqaraPower): AqaraDeviceStatus? {
        val verified = setPowerVerified(endpointId, desired)
        return when (verified.outcome) {
            DeviceVerifyOutcome.VERIFIED -> verified.actualStatus
            DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED -> verified.actualStatus
            DeviceVerifyOutcome.STATE_MISMATCH, DeviceVerifyOutcome.FAILED -> null
        }
    }

    /**
     * 安全开关控制：只发送一次写指令，随后在有限次数与时间预算内执行纯只读状态回读。
     * 绝不对结果未知写操作无条件重试，绝不在状态不匹配时伪造成功。
     */
    suspend fun setPowerVerified(
        endpointId: String,
        desired: AqaraPower,
        strictIdentity: Boolean = false,
        stillCurrent: () -> Boolean = { true },
    ): VerifiedDeviceActionResult = mutex.withLock {
        if (!stillCurrent()) return@withLock VerifiedDeviceActionResult(
            DeviceVerifyOutcome.FAILED, null, "设备已变化，未发送控制指令。",
        )
        fun changedAfterDispatch() = VerifiedDeviceActionResult(
            DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED, null, "设备已变化，未能确认刚才下发的开关操作。",
        )
        val args = JsonObject(
            mapOf(
                "device_ids" to JsonArray(listOf(JsonPrimitive(endpointId))),
                "attribute" to JsonPrimitive("on_off"),
                "action" to JsonPrimitive(desired.wire),
            ),
        )
        val readArgs = JsonObject(mapOf("device_ids" to JsonArray(listOf(JsonPrimitive(endpointId)))))
        val desiredLabel = if (desired == AqaraPower.ON) "已开启" else "已关闭"
        val write = runtime.invoke(controlTool, args.toString()) as? ToolResult.Success
            ?: return@withLock VerifiedDeviceActionResult(
                outcome = DeviceVerifyOutcome.FAILED,
                actualStatus = null,
                message = "控制指令未送达或返回协议失败",
            )
        if (!UniversalReply.acknowledged(write.contentJson, validateEnvelope = strictIdentity)) {
            return@withLock VerifiedDeviceActionResult(
                outcome = DeviceVerifyOutcome.FAILED,
                actualStatus = null,
                message = "设备控制请求被服务拒绝或返回业务错误",
            )
        }
        val readDelaysMs = longArrayOf(180L, 1_170L, 1_350L)
        var lastParsed: AqaraDeviceStatus? = null
        for (delayMs in readDelaysMs) {
            if (!stillCurrent()) return@withLock changedAfterDispatch()
            kotlinx.coroutines.delay(delayMs)
            if (!stillCurrent()) return@withLock changedAfterDispatch()
            val read = runtime.invoke(inquiryStatusTool, readArgs.toString()) as? ToolResult.Success
            if (!stillCurrent()) return@withLock changedAfterDispatch()
            val parsed = read?.let { UniversalReply.parseStatus(it.contentJson, endpointId, requireExactId = strictIdentity) }
            if (parsed != null) lastParsed = parsed
            if (parsed != null && parsed.power == desired && (!strictIdentity || parsed.online)) {
                return@withLock VerifiedDeviceActionResult(
                    outcome = DeviceVerifyOutcome.VERIFIED,
                    actualStatus = parsed,
                    message = desiredLabel,
                )
            }
            if (parsed != null && parsed.power == null) {
                // 设备不支持回读 on_off 字段，诚实标记为已提交待确认
                return@withLock VerifiedDeviceActionResult(
                    outcome = DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED,
                    actualStatus = parsed,
                    message = "指令已提交，但该设备未上报开关状态，暂无法回读确认",
                )
            }
        }
        if (lastParsed == null) {
            return@withLock VerifiedDeviceActionResult(
                outcome = DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED,
                actualStatus = null,
                message = "指令已提交，但状态回读查询无响应，暂无法确认设备是否$desiredLabel",
            )
        }
        return@withLock VerifiedDeviceActionResult(
            outcome = DeviceVerifyOutcome.STATE_MISMATCH,
            actualStatus = lastParsed,
            message = "已发送指令但回读显示设备状态仍为「${lastParsed.summary}」，未确认$desiredLabel",
        )
    }

    suspend fun setBrightness(endpointId: String, percent: Int): Boolean =
        setBrightnessVerified(endpointId, percent).outcome in setOf(
            DeviceVerifyOutcome.VERIFIED,
            DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED,
        )

    /** 单次调节亮度并执行有限只读回读核实。 */
    suspend fun setBrightnessVerified(endpointId: String, percent: Int): VerifiedDeviceActionResult = mutex.withLock {
        val clamped = percent.coerceIn(1, 100)
        val args = JsonObject(
            mapOf(
                "device_ids" to JsonArray(listOf(JsonPrimitive(endpointId))),
                "attribute" to JsonPrimitive("brightness"),
                "action" to JsonPrimitive("set"),
                "value" to JsonPrimitive(clamped.toString()),
            ),
        )
        val write = runtime.invoke(controlTool, args.toString()) as? ToolResult.Success
            ?: return@withLock VerifiedDeviceActionResult(DeviceVerifyOutcome.FAILED, null, "亮度调节未送达")
        if (!UniversalReply.acknowledged(write.contentJson)) {
            return@withLock VerifiedDeviceActionResult(DeviceVerifyOutcome.FAILED, null, "亮度调节被拒绝")
        }
        val readArgs = JsonObject(mapOf("device_ids" to JsonArray(listOf(JsonPrimitive(endpointId)))))
        var lastParsed: AqaraDeviceStatus? = null
        for (delayMs in longArrayOf(180L, 1_020L)) {
            kotlinx.coroutines.delay(delayMs)
            val read = runtime.invoke(inquiryStatusTool, readArgs.toString()) as? ToolResult.Success
            val parsed = read?.let { UniversalReply.parseStatus(it.contentJson, endpointId) }
            if (parsed != null) lastParsed = parsed
            val actualBrightness = parsed?.brightnessPercent
            if (actualBrightness != null && kotlin.math.abs(actualBrightness - clamped) <= 2) {
                return@withLock VerifiedDeviceActionResult(DeviceVerifyOutcome.VERIFIED, parsed, "亮度已调至 ${actualBrightness}%")
            }
            if (parsed != null && actualBrightness == null) {
                return@withLock VerifiedDeviceActionResult(
                    DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED,
                    parsed,
                    "亮度调节指令已提交（目标是 ${clamped}%），但设备未返回亮度回读值",
                )
            }
        }
        return@withLock if (lastParsed == null) {
            VerifiedDeviceActionResult(DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED, null, "亮度调节已提交，暂无法回读确认")
        } else {
            VerifiedDeviceActionResult(
                DeviceVerifyOutcome.STATE_MISMATCH,
                lastParsed,
                "亮度已下发 ${clamped}%，但回读仍为 ${lastParsed.brightnessPercent}%",
            )
        }
    }

    suspend fun setColorTemperature(endpointId: String, kelvin: Int): Boolean =
        setColorTemperatureVerified(endpointId, kelvin).outcome in setOf(
            DeviceVerifyOutcome.VERIFIED,
            DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED,
        )

    /** 单次调节色温并执行有限只读回读核实。 */
    suspend fun setColorTemperatureVerified(endpointId: String, kelvin: Int): VerifiedDeviceActionResult = mutex.withLock {
        val clamped = kelvin.coerceIn(2700, 6500)
        val args = JsonObject(
            mapOf(
                "device_ids" to JsonArray(listOf(JsonPrimitive(endpointId))),
                "attribute" to JsonPrimitive("color_temperature"),
                "action" to JsonPrimitive("set"),
                "value" to JsonPrimitive(clamped.toString()),
            ),
        )
        val write = runtime.invoke(controlTool, args.toString()) as? ToolResult.Success
            ?: return@withLock VerifiedDeviceActionResult(DeviceVerifyOutcome.FAILED, null, "色温调节未送达")
        if (!UniversalReply.acknowledged(write.contentJson)) {
            return@withLock VerifiedDeviceActionResult(DeviceVerifyOutcome.FAILED, null, "色温调节被拒绝")
        }
        val readArgs = JsonObject(mapOf("device_ids" to JsonArray(listOf(JsonPrimitive(endpointId)))))
        var lastParsed: AqaraDeviceStatus? = null
        for (delayMs in longArrayOf(180L, 1_020L)) {
            kotlinx.coroutines.delay(delayMs)
            val read = runtime.invoke(inquiryStatusTool, readArgs.toString()) as? ToolResult.Success
            val parsed = read?.let { UniversalReply.parseStatus(it.contentJson, endpointId) }
            if (parsed != null) lastParsed = parsed
            val actualKelvin = parsed?.colorTempKelvin
            if (actualKelvin != null && kotlin.math.abs(actualKelvin - clamped) <= 150) {
                return@withLock VerifiedDeviceActionResult(DeviceVerifyOutcome.VERIFIED, parsed, "色温已调至 ${actualKelvin}K")
            }
            if (parsed != null && actualKelvin == null) {
                return@withLock VerifiedDeviceActionResult(
                    DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED,
                    parsed,
                    "色温调节指令已提交（目标是 ${clamped}K），但设备未返回色温回读值",
                )
            }
        }
        return@withLock if (lastParsed == null) {
            VerifiedDeviceActionResult(DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED, null, "色温调节已提交，暂无法回读确认")
        } else {
            VerifiedDeviceActionResult(
                DeviceVerifyOutcome.STATE_MISMATCH,
                lastParsed,
                "色温已下发 ${clamped}K，但回读仍为 ${lastParsed.colorTempKelvin}K",
            )
        }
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

    /** One endpoint, ordered writes, then one shared readback. Retry reads only. */
    suspend fun turnOnWithSettingsVerified(
        endpointId: String,
        brightness: Int?,
        kelvin: Int?,
        stillCurrent: () -> Boolean,
        onWritesFinished: () -> Unit = {},
    ): VerifiedDeviceActionResult = mutex.withLock {
        require(endpointId.isNotBlank() && (brightness != null || kelvin != null))
        require(brightness == null || brightness in 1..100)
        require(kelvin == null || kelvin in 2700..6500)
        val ids = JsonArray(listOf(JsonPrimitive(endpointId)))
        val writes = buildList<Pair<String, Int?>> {
            add("on_off" to null)
            if (brightness != null) add("brightness" to brightness)
            if (kelvin != null) add("color_temperature" to kelvin)
        }
        for ((attribute, value) in writes) {
            if (!stillCurrent()) return@withLock VerifiedDeviceActionResult(
                DeviceVerifyOutcome.FAILED, null, "设备已变化，已停止后续操作，请检查实际状态。")
            val args = kotlinx.serialization.json.buildJsonObject {
                put("device_ids", ids)
                put("attribute", JsonPrimitive(attribute))
                put("action", JsonPrimitive(if (value == null) "on" else "set"))
                if (value != null) put("value", JsonPrimitive(value.toString()))
            }
            val write = runtime.invoke(controlTool, args.toString()) as? ToolResult.Success
            if (write == null || !UniversalReply.acknowledged(write.contentJson, validateEnvelope = true)) {
                return@withLock VerifiedDeviceActionResult(DeviceVerifyOutcome.FAILED, null,
                    "未能确认全部操作，已停止后续设置，请检查实际状态。")
            }
        }
        onWritesFinished()
        val readArgs = JsonObject(mapOf("device_ids" to ids)).toString()
        var last: AqaraDeviceStatus? = null
        for (wait in longArrayOf(180L, 1020L)) {
            kotlinx.coroutines.delay(wait)
            if (!stillCurrent()) break
            val reply = runtime.invoke(inquiryStatusTool, readArgs) as? ToolResult.Success ?: continue
            val actual = UniversalReply.parseStatus(reply.contentJson, endpointId, requireExactId = true) ?: continue
            if (!stillCurrent()) break
            last = actual
            if (!actual.online || actual.power != AqaraPower.ON) continue
            val b = actual.brightnessPercent
            val k = actual.colorTempKelvin
            if (brightness != null && (b == null || b == 0 || kotlin.math.abs(b - brightness) > 2)) continue
            if (kelvin != null && (k == null || kotlin.math.abs(k - kelvin) > 150)) continue
            val message = buildString {
                append("已开启")
                if (brightness != null) append("，亮度 $b%")
                if (kelvin != null) append("，色温 ${k}K")
            }
            return@withLock VerifiedDeviceActionResult(DeviceVerifyOutcome.VERIFIED, actual, message)
        }
        VerifiedDeviceActionResult(DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED, last,
            "已提交操作，但未能回读确认全部设置，请检查实际状态。")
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

    private fun extractPayloads(source: String, validateEnvelope: Boolean = false): List<JsonObject> {
        val outer = parseObj(source) ?: return emptyList()
        // Inspect the envelope before unwrapping result/structuredContent: a stale success table
        // must not cancel out an explicit service failure elsewhere in the same MCP response.
        if (validateEnvelope && McpToolPayloadInspector.indicatesFailure(outer)) return emptyList()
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

    fun parseStatus(source: String, endpointId: String, requireExactId: Boolean = false): AqaraDeviceStatus? {
        val (cols, rows) = extractTable(extractPayloads(source, validateEnvelope = requireExactId)) ?: return null
        val idCol = cols["endpointid"] ?: return null
        val statusCol = cols["status"] ?: return null
        val matching = rows.filter { r ->
            (r.getOrNull(idCol) as? JsonPrimitive)?.content?.trim() == endpointId
        }
        val row = if (requireExactId) matching.singleOrNull() ?: return null
            else matching.firstOrNull() ?: rows.singleOrNull() ?: return null
        val attrs = parseAttributes(row.getOrNull(statusCol))
        if (requireExactId && attrs.isEmpty()) return null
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

    fun acknowledged(source: String, validateEnvelope: Boolean = false): Boolean {
        val payloads = extractPayloads(source, validateEnvelope)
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
