package mcp

import host.ToolId
import host.ToolResult
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

enum class AqaraPower(internal val wire: String) { ON("on"), OFF("off") }

/** An in-memory handle from this controller's latest discovery, not an agent-supplied ID. */
class AqaraLightEndpoint internal constructor(
    internal val id: String,
    val endpointName: String,
    val deviceName: String,
    val roomName: String,
) {
    fun matchesCatalogId(catalogId: AqaraCatalogId): Boolean = catalogId.matchesEndpointValue(id)
    override fun toString() = "AqaraLightEndpoint(redacted)"
}

enum class AqaraLightProblem {
    HOME_SELECTION_REQUIRED, UNAVAILABLE, SERVICE_ERROR, UNRECOGNIZED_REPLY,
    AMBIGUOUS_TARGET, TARGET_CHANGED, OFFLINE, STATE_CHANGED, NO_CHANGE, WRITE_NOT_CONFIRMED,
    READBACK_MISMATCH,
}

sealed interface AqaraLightDiscovery {
    data class Ready(val endpoints: List<AqaraLightEndpoint>) : AqaraLightDiscovery
    data class Unavailable(val problem: AqaraLightProblem) : AqaraLightDiscovery
}

sealed interface AqaraLightReading {
    data class Ready(val power: AqaraPower) : AqaraLightReading
    data class Unavailable(val problem: AqaraLightProblem) : AqaraLightReading
}

data class AqaraLightFullState(
    val power: AqaraPower,
    val brightnessPercent: Int? = null,
    val colorTempKelvin: Int? = null,
)

sealed interface AqaraLightFullReading {
    data class Ready(val state: AqaraLightFullState) : AqaraLightFullReading
    data class Unavailable(val problem: AqaraLightProblem) : AqaraLightFullReading
}

sealed interface AqaraLightChange {
    data class Verified(val power: AqaraPower) : AqaraLightChange
    data class NotSent(val problem: AqaraLightProblem) : AqaraLightChange
    data class NotVerified(val problem: AqaraLightProblem, val observed: AqaraPower? = null) : AqaraLightChange
}

private val lightCatalogTool = ToolId(AqaraMcp.serverId, "device_base_inquiry")
private val lightStateTool = ToolId(AqaraMcp.serverId, "device_status_inquiry")
private val lightControlTool = ToolId(AqaraMcp.serverId, "device_status_control")
private val noArguments = JsonObject(emptyMap())

private fun targetArguments(endpoint: AqaraLightEndpoint) =
    JsonObject(mapOf("device_ids" to JsonArray(listOf(JsonPrimitive(endpoint.id)))))

private fun powerArguments(endpoint: AqaraLightEndpoint, desired: AqaraPower) =
    JsonObject(targetArguments(endpoint) + mapOf("attribute" to JsonPrimitive("on_off"), "action" to JsonPrimitive(desired.wire)))

private fun brightnessArguments(endpoint: AqaraLightEndpoint, percent: Int) =
    JsonObject(
        targetArguments(endpoint) + mapOf(
            "attribute" to JsonPrimitive("brightness"),
            "action" to JsonPrimitive("set"),
            "value" to JsonPrimitive(percent.coerceIn(1, 100).toString()),
        ),
    )

private fun colorTempArguments(endpoint: AqaraLightEndpoint, kelvin: Int) =
    JsonObject(
        targetArguments(endpoint) + mapOf(
            "attribute" to JsonPrimitive("color_temperature"),
            "action" to JsonPrimitive("set"),
            "value" to JsonPrimitive(kelvin.coerceIn(2700, 6500).toString()),
        ),
    )

/** This policy belongs only to the local controller's private runtime, never to the agent. */
internal class AqaraOneUseLightAuthorization : McpAuthorization {
    private class Grant(val arguments: JsonObject)
    private val pending = AtomicReference<Grant?>(null)

    fun grant(endpoint: AqaraLightEndpoint, desired: AqaraPower) {
        check(pending.compareAndSet(null, Grant(powerArguments(endpoint, desired))))
    }

    fun grantArguments(arguments: JsonObject) {
        check(pending.compareAndSet(null, Grant(arguments)))
    }

    fun clear() { pending.set(null) }

    override fun permits(id: ToolId, arguments: JsonObject): Boolean = when (id) {
        lightCatalogTool -> arguments == noArguments
        lightStateTool -> arguments.keys == setOf("device_ids") &&
            (arguments["device_ids"] as? JsonArray)?.singleOrNull()?.let(::validId) != null
        lightControlTool -> pending.get()?.let { it.arguments == arguments && pending.compareAndSet(it, null) } == true
        else -> false
    }
}

/** Dedicated, local-only controller. Its write capability is never registered with an agent. */
class AqaraLightPowerController(
    factory: McpSessionFactory,
    credentials: McpCredentialProvider,
    timeoutMillis: Long = 15_000,
) {
    private val policy = AqaraOneUseLightAuthorization()
    private val runtime = McpRuntime(factory, credentials, policy, timeoutMillis = timeoutMillis)
        .apply { register(AqaraMcp.config()) }
    private val mutex = Mutex()
    private var endpoints: Set<AqaraLightEndpoint> = emptySet()
    private class ConfirmationBasis(val endpoint: AqaraLightEndpoint, val power: AqaraPower)
    private var confirmationBasis: ConfirmationBasis? = null

    suspend fun discover(): AqaraLightDiscovery = mutex.withLock {
        endpoints = emptySet()
        confirmationBasis = null
        when (val result = runtime.invoke(lightCatalogTool, noArguments.toString())) {
            is ToolResult.Failure -> AqaraLightDiscovery.Unavailable(AqaraLightProblem.UNAVAILABLE)
            is ToolResult.Success -> LightReply.catalog(result.contentJson).also {
                if (it is AqaraLightDiscovery.Ready) endpoints = it.endpoints.toSet()
            }
        }
    }

    suspend fun read(endpoint: AqaraLightEndpoint): AqaraLightReading = mutex.withLock {
        confirmationBasis = null
        readTarget(endpoint).also {
            if (it is AqaraLightReading.Ready) confirmationBasis = ConfirmationBasis(endpoint, it.power)
        }
    }

    suspend fun readFullState(endpoint: AqaraLightEndpoint): AqaraLightFullReading = mutex.withLock {
        confirmationBasis = null
        readTargetFull(endpoint).also {
            if (it is AqaraLightFullReading.Ready) confirmationBasis = ConfirmationBasis(endpoint, it.state.power)
        }
    }

    /** Directly adjusts brightness (1..100%) on an explicit discovered light endpoint. */
    suspend fun setBrightness(endpoint: AqaraLightEndpoint, percent: Int): Boolean = mutex.withLock {
        if (endpoint !in endpoints) return@withLock false
        val clamped = percent.coerceIn(1, 100)
        val args = brightnessArguments(endpoint, clamped)
        policy.grantArguments(args)
        val write = try {
            runtime.invoke(lightControlTool, args.toString())
        } finally {
            policy.clear()
        }
        write is ToolResult.Success && LightReply.acknowledged(write.contentJson)
    }

    /** Directly adjusts color temperature (2700..6500K) on an explicit discovered light endpoint. */
    suspend fun setColorTemperature(endpoint: AqaraLightEndpoint, kelvin: Int): Boolean = mutex.withLock {
        if (endpoint !in endpoints) return@withLock false
        val clamped = kelvin.coerceIn(2700, 6500)
        val args = colorTempArguments(endpoint, clamped)
        policy.grantArguments(args)
        val write = try {
            runtime.invoke(lightControlTool, args.toString())
        } finally {
            policy.clear()
        }
        write is ToolResult.Success && LightReply.acknowledged(write.contentJson)
    }

    /** Call exclusively from an explicit local confirmation for this endpoint and desired state. */
    suspend fun setPower(
        endpoint: AqaraLightEndpoint,
        expected: AqaraPower,
        desired: AqaraPower,
    ): AqaraLightChange = mutex.withLock {
        if (expected == desired) return@withLock AqaraLightChange.NotSent(AqaraLightProblem.NO_CHANGE)
        if (endpoint !in endpoints) return@withLock AqaraLightChange.NotSent(AqaraLightProblem.TARGET_CHANGED)
        val basis = confirmationBasis
        if (basis?.endpoint !== endpoint || basis.power != expected) {
            return@withLock AqaraLightChange.NotSent(AqaraLightProblem.STATE_CHANGED)
        }
        // Consume the displayed state once, even if the precheck or attempted write fails.
        confirmationBasis = null
        when (val before = readTarget(endpoint)) {
            is AqaraLightReading.Unavailable -> return@withLock AqaraLightChange.NotSent(before.problem)
            is AqaraLightReading.Ready -> if (before.power != expected) {
                return@withLock AqaraLightChange.NotSent(AqaraLightProblem.STATE_CHANGED)
            }
        }
        policy.grant(endpoint, desired)
        val write = try {
            runtime.invoke(lightControlTool, powerArguments(endpoint, desired).toString())
        } finally {
            policy.clear()
        }
        // Transport and business errors do not establish whether the device was changed.
        // Always read separately; never retry or automatically undo a write.
        val after = readTarget(endpoint)
        val observed = (after as? AqaraLightReading.Ready)?.power
        if (write !is ToolResult.Success || !LightReply.acknowledged(write.contentJson)) {
            return@withLock AqaraLightChange.NotVerified(AqaraLightProblem.WRITE_NOT_CONFIRMED, observed)
        }
        when (after) {
            is AqaraLightReading.Unavailable -> AqaraLightChange.NotVerified(after.problem)
            is AqaraLightReading.Ready -> if (after.power == desired) AqaraLightChange.Verified(after.power)
                else AqaraLightChange.NotVerified(AqaraLightProblem.READBACK_MISMATCH, after.power)
        }
    }

    suspend fun close() = mutex.withLock {
        endpoints = emptySet()
        confirmationBasis = null
        policy.clear()
        runtime.unregister(AqaraMcp.serverId)
        Unit
    }

    private suspend fun readTarget(endpoint: AqaraLightEndpoint): AqaraLightReading {
        if (endpoint !in endpoints) return AqaraLightReading.Unavailable(AqaraLightProblem.TARGET_CHANGED)
        return when (val response = runtime.invoke(lightStateTool, targetArguments(endpoint).toString())) {
            is ToolResult.Failure -> AqaraLightReading.Unavailable(AqaraLightProblem.UNAVAILABLE)
            is ToolResult.Success -> LightReply.state(response.contentJson, endpoint)
        }
    }

    private suspend fun readTargetFull(endpoint: AqaraLightEndpoint): AqaraLightFullReading {
        if (endpoint !in endpoints) return AqaraLightFullReading.Unavailable(AqaraLightProblem.TARGET_CHANGED)
        return when (val response = runtime.invoke(lightStateTool, targetArguments(endpoint).toString())) {
            is ToolResult.Failure -> AqaraLightFullReading.Unavailable(AqaraLightProblem.UNAVAILABLE)
            is ToolResult.Success -> LightReply.fullState(response.contentJson, endpoint)
        }
    }
}

private fun JsonElement?.string(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun validId(element: JsonElement?): String? {
    val value = element as? JsonPrimitive ?: return null
    if (value == JsonNull || (!value.isString && value.content.toLongOrNull() == null)) return null
    return value.content.takeIf { id -> id.length in 1..150 && id.all { it in '!'..'~' } }
}

private object LightReply {
    private const val MAX_JSON = 512_000

    private fun parse(source: String): JsonObject? {
        if (source.length > MAX_JSON) return null
        var depth = 0
        var escaped = false
        var quoted = false
        for (ch in source) {
            if (escaped) escaped = false
            else if (quoted && ch == '\\') escaped = true
            else if (ch == '"') quoted = !quoted
            else if (!quoted) {
                if (ch == '{' || ch == '[') depth++
                if (ch == '}' || ch == ']') depth--
                if (depth !in 0..40) return null
            }
        }
        if (depth != 0 || quoted) return null
        return try { Json.parseToJsonElement(source) as? JsonObject } catch (_: IllegalArgumentException) { null }
    }

    private class Payloads(val values: List<JsonObject>, val problem: AqaraLightProblem? = null)

    private fun payloads(source: String): Payloads {
        val outer = parse(source) ?: return Payloads(emptyList(), AqaraLightProblem.UNRECOGNIZED_REPLY)
        val carriers = mutableListOf<JsonObject>()
        if (isError(outer)) return Payloads(emptyList(), AqaraLightProblem.SERVICE_ERROR)
        if ("outputs" in outer || "result" in outer || "message" in outer) carriers += outer
        (outer["structuredContent"] as? JsonObject)?.let(carriers::add)
        val blocks = (outer["content"] as? JsonArray).orEmpty()
        if (blocks.size > 24) return Payloads(emptyList(), AqaraLightProblem.UNRECOGNIZED_REPLY)
        for (block in blocks) {
            if (block !is JsonObject || block["type"].string() != "text") continue
            val raw = block["text"].string()?.trim() ?: continue
            val json = if (raw.startsWith("```json\n") && raw.endsWith("```")) {
                raw.removePrefix("```json\n").removeSuffix("```").trim()
            } else raw
            if (json.startsWith("{")) {
                carriers += parse(json) ?: return Payloads(emptyList(), AqaraLightProblem.UNRECOGNIZED_REPLY)
            }
        }
        if (carriers.isEmpty()) return Payloads(emptyList(), AqaraLightProblem.UNRECOGNIZED_REPLY)
        val values = mutableListOf<JsonObject>()
        for (carrier in carriers.distinct()) {
            val payload = (carrier["result"] as? JsonObject) ?: carrier
            val output = payload["outputs"] as? JsonObject
            val objects = listOfNotNull(carrier, payload, output)
            if (objects.any { it["code"].string() == "ERROR.MultiHomesNeedChoice" }) {
                return Payloads(emptyList(), AqaraLightProblem.HOME_SELECTION_REQUIRED)
            }
            if (objects.any(::isError)) return Payloads(emptyList(), AqaraLightProblem.SERVICE_ERROR)
            values += payload
        }
        return Payloads(values.distinct())
    }

    private fun isError(obj: JsonObject): Boolean {
        fun value(key: String) = (obj[key] as? JsonPrimitive)?.takeUnless { it == JsonNull }?.content?.lowercase()
        val error = obj["error"]
        return value("isError") == "true" || value("success") == "false" ||
            error != null && error != JsonNull && value("error") !in setOf("", "0", "false") ||
            value("status") in setOf("error", "failure", "failed", "unauthorized", "forbidden") ||
            listOf("code", "errcode", "errorCode").any { key ->
                val raw = obj[key]
                raw != null && raw != JsonNull && value(key) !in setOf("0", "200", "ok", "success")
            }
    }

    private class Table(val rows: List<JsonArray>, private val columns: Map<String, Int>) {
        fun get(row: JsonArray, column: String): JsonElement? = columns[column]?.let(row::getOrNull)
    }

    private fun table(payloads: Payloads, required: Set<String>): Table? {
        val arrays = payloads.values.map { it["outputs"] as? JsonArray ?: return null }
        // Structured and text carriers can repeat the same response; conflicting tables never pick a winner.
        val data = arrays.distinct().singleOrNull() ?: return null
        val head = data.firstOrNull() as? JsonArray ?: return null
        if (data.size > 10_001 || head.size !in 2..64) return null
        val labels = head.map { it.string()?.lowercase()?.filter(Char::isLetterOrDigit) ?: return null }
        if (!labels.containsAll(required) || labels.distinct().size != labels.size) return null
        val rows = data.drop(1).map { (it as? JsonArray)?.takeIf { row -> row.size == head.size } ?: return null }
        return Table(rows, labels.withIndex().associate { it.value to it.index })
    }

    fun catalog(source: String): AqaraLightDiscovery {
        val reply = payloads(source)
        fun failed(problem: AqaraLightProblem) = AqaraLightDiscovery.Unavailable(problem)
        reply.problem?.let { return failed(it) }
        val table = table(reply, setOf("endpointid", "endpointname", "devicename", "devicetype", "positionname"))
            ?: return failed(AqaraLightProblem.UNRECOGNIZED_REPLY)
        val ids = table.rows.map { validId(table.get(it, "endpointid"))
            ?: return failed(AqaraLightProblem.UNRECOGNIZED_REPLY) }
        val knownIds = ids.toSet()
        if (knownIds.size != ids.size) return failed(AqaraLightProblem.AMBIGUOUS_TARGET)
        val lights = mutableListOf<AqaraLightEndpoint>()
        for ((index, row) in table.rows.withIndex()) {
            val type = table.get(row, "devicetype").string() ?: return failed(AqaraLightProblem.UNRECOGNIZED_REPLY)
            if (!type.equals("Light", ignoreCase = true)) continue
            val endpoint = label(table.get(row, "endpointname"), allowBlank = false)
                ?: return failed(AqaraLightProblem.UNRECOGNIZED_REPLY)
            val device = label(table.get(row, "devicename"), allowBlank = false)
                ?: return failed(AqaraLightProblem.UNRECOGNIZED_REPLY)
            val room = label(table.get(row, "positionname"), allowBlank = true)
                ?: return failed(AqaraLightProblem.UNRECOGNIZED_REPLY)
            val positionId = validId(table.get(row, "positionid"))
            if (listOf(endpoint, device, room).any { it in knownIds || it == positionId }) continue
            lights += AqaraLightEndpoint(ids[index], endpoint, device, room)
        }
        if (lights.groupingBy { Triple(it.endpointName, it.deviceName, it.roomName) }.eachCount().any { it.value > 1 }) {
            return failed(AqaraLightProblem.AMBIGUOUS_TARGET)
        }
        return AqaraLightDiscovery.Ready(lights.toList())
    }

    private fun label(element: JsonElement?, allowBlank: Boolean): String? =
        element.string()?.trim()?.takeIf { it.length <= 240 && (allowBlank || it.isNotBlank()) &&
            it.none { ch -> ch.isISOControl() || ch in '\u202A'..'\u202E' || ch in '\u2066'..'\u2069' }
        }

    fun state(source: String, endpoint: AqaraLightEndpoint): AqaraLightReading =
        when (val full = fullState(source, endpoint)) {
            is AqaraLightFullReading.Ready -> AqaraLightReading.Ready(full.state.power)
            is AqaraLightFullReading.Unavailable -> AqaraLightReading.Unavailable(full.problem)
        }

    fun fullState(source: String, endpoint: AqaraLightEndpoint): AqaraLightFullReading {
        val reply = payloads(source)
        fun failed(problem: AqaraLightProblem) = AqaraLightFullReading.Unavailable(problem)
        reply.problem?.let { return failed(it) }
        val table = table(reply, setOf("endpointid", "status")) ?: return failed(AqaraLightProblem.UNRECOGNIZED_REPLY)
        val row = table.rows.singleOrNull() ?: return failed(AqaraLightProblem.AMBIGUOUS_TARGET)
        if (validId(table.get(row, "endpointid")) != endpoint.id) return failed(AqaraLightProblem.TARGET_CHANGED)
        val type = table.get(row, "devicetype")
        if (type != null && !type.string().equals("Light", ignoreCase = true)) return failed(AqaraLightProblem.TARGET_CHANGED)
        for ((column, expected) in listOf("endpointname" to endpoint.endpointName,
            "devicename" to endpoint.deviceName, "positionname" to endpoint.roomName)) {
            val cell = table.get(row, column)
            if (cell != null && cell.string()?.trim() != expected) return failed(AqaraLightProblem.TARGET_CHANGED)
        }
        val attributes = statusMap(table.get(row, "status")) ?: return failed(AqaraLightProblem.UNRECOGNIZED_REPLY)
        when (attributes["online_offline"]) {
            "offline" -> return failed(AqaraLightProblem.OFFLINE)
            null, "online" -> Unit
            else -> return failed(AqaraLightProblem.UNRECOGNIZED_REPLY)
        }
        val power = AqaraPower.entries.singleOrNull { it.wire == attributes["on_off"] }
            ?: return failed(AqaraLightProblem.UNRECOGNIZED_REPLY)
        val brightness = attributes["brightness"]
            ?.trim()?.removeSuffix("%")?.toIntOrNull()?.takeIf { it in 0..100 }
        val colorTemp = attributes["color_temperature"]
            ?.trim()?.removeSuffix("K")?.removeSuffix("k")?.toIntOrNull()?.takeIf { it in 1500..10000 }
        return AqaraLightFullReading.Ready(AqaraLightFullState(power, brightness, colorTemp))
    }

    private val stringPair = Regex("""\s*(['"])([a-zA-Z0-9_]+)\1\s*:\s*(?:(['"])([^'"]*)\3|(-?\d+(?:\.\d+)?))\s*""")

    /** The observed status cell is a bounded, quoted flat map, never executed as code. */
    private fun statusMap(cell: JsonElement?): Map<String, String>? {
        if (cell is JsonObject) {
            return cell.mapNotNull { (key, value) ->
                val primitive = value as? JsonPrimitive ?: return@mapNotNull null
                if (primitive == JsonNull) null else key to primitive.content
            }.toMap()
        }
        val value = cell.string()?.trim() ?: return null
        if (value.length !in 2..4096 || value.first() != '{' || value.last() != '}') return null
        val body = value.substring(1, value.lastIndex)
        val entries = mutableMapOf<String, String>()
        var cursor = 0
        while (cursor < body.length) {
            val match = stringPair.matchAt(body, cursor) ?: return null
            val key = match.groupValues[2]
            val content = if (match.groupValues[3].isNotEmpty()) match.groupValues[4] else match.groupValues[5]
            if (entries.put(key, content) != null) return null
            cursor = match.range.last + 1
            if (cursor == body.length) break
            if (body[cursor] != ',' || cursor + 1 == body.length) return null
            cursor++
        }
        return entries
    }

    fun acknowledged(source: String): Boolean {
        val reply = payloads(source)
        if (reply.problem != null) return false
        return reply.values.all { value ->
            val message = value["message"].string().orEmpty()
            val output = value["outputs"] as? JsonObject
            fun hasSuccessMarker(node: JsonObject?) = node?.let {
                (it["code"] as? JsonPrimitive)?.content?.lowercase() in setOf("0", "200", "ok", "success") ||
                    (it["success"] as? JsonPrimitive)?.content == "true"
            } == true
            !Regex("""(?i)fail|error|unsuccess|not\s+success|失败|错误|未成功""").containsMatchIn(message) &&
                (hasSuccessMarker(value) || hasSuccessMarker(output) ||
                    Regex("""(?i)\bsuccess(?:ful(?:ly)?)?\b|成功""").containsMatchIn(message))
        }
    }
}
