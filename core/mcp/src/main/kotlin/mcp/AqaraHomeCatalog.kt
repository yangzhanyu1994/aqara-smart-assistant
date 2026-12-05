package mcp

import host.ToolId
import host.ToolResult
import java.util.Collections
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** An opaque, in-memory key for comparing rows, not a control-tool argument. */
class AqaraCatalogId internal constructor(internal val rawValue: String) {
    override fun equals(other: Any?) = other is AqaraCatalogId && rawValue == other.rawValue
    override fun hashCode() = rawValue.hashCode()
    internal fun matchesEndpointValue(candidate: String): Boolean = rawValue == candidate
    override fun toString() = "AqaraCatalogId(redacted)"
}

data class AqaraCatalogScene internal constructor(val id: AqaraCatalogId, val name: String) {
    override fun toString() = "AqaraCatalogScene(redacted)"
}

data class AqaraCatalogHome internal constructor(val id: AqaraCatalogId, val name: String) {
    override fun toString() = "AqaraCatalogHome(redacted)"
}

data class AqaraCatalogRoom internal constructor(val id: AqaraCatalogId, val name: String) {
    override fun toString() = "AqaraCatalogRoom(redacted)"
}

sealed interface AqaraCatalogDevice {
    val id: AqaraCatalogId
    val endpointName: String
    val deviceName: String
    val deviceType: String
    val room: AqaraCatalogRoom?
}

data class AqaraCatalogLight internal constructor(
    override val id: AqaraCatalogId,
    override val endpointName: String,
    override val deviceName: String,
    override val room: AqaraCatalogRoom?,
) : AqaraCatalogDevice {
    override val deviceType: String get() = "Light"
    override fun toString() = "AqaraCatalogLight(redacted)"
}

data class AqaraCatalogOtherDevice internal constructor(
    override val id: AqaraCatalogId,
    override val endpointName: String,
    override val deviceName: String,
    override val deviceType: String,
    override val room: AqaraCatalogRoom?,
) : AqaraCatalogDevice {
    override fun toString() = "AqaraCatalogOtherDevice(redacted)"
}

/** Only a local display projection. Device state, control handles and raw responses are absent. */
class AqaraCatalogSnapshot internal constructor(
    homes: Collection<AqaraCatalogHome>,
    rooms: Collection<AqaraCatalogRoom>,
    devices: Collection<AqaraCatalogDevice>,
) {
    val homes = homes.catalogList()
    val rooms = rooms.catalogList()
    val devices = devices.catalogList()
    val lights = this.devices.filterIsInstance<AqaraCatalogLight>().catalogList()

    /** A multi-home reply does not identify the server's current home by ID. Never guess one. */
    val currentHome = this.homes.singleOrNull()
    /**
     * Fail closed if the household list, room identity, or unique exact target changed.
     * An unchanged multi-home list is not evidence of a current-home ID.
     */
    fun stillContainsLight(expectedHomeIds: Set<AqaraCatalogId>, expected: AqaraCatalogLight): Boolean {
        val expectedRoom = expected.room ?: return false
        if (expectedHomeIds.isEmpty() || homes.map { it.id }.toSet() != expectedHomeIds) return false
        val actual = lights.singleOrNull {
            it.deviceName == expected.deviceName && it.endpointName == expected.endpointName &&
                it.room?.name == expectedRoom.name
        } ?: return false
        return actual.id == expected.id && actual.room == expectedRoom
    }

    override fun toString() = "AqaraCatalogSnapshot(redacted)"
}

enum class AqaraCatalogProblem {
    HOME_SELECTION_REQUIRED, UNAVAILABLE, SERVICE_ERROR, UNRECOGNIZED_REPLY, INCONSISTENT_REPLY,
}

sealed interface AqaraCatalogResult {
    data class Ready(val snapshot: AqaraCatalogSnapshot) : AqaraCatalogResult
    data class Unavailable(
        val problem: AqaraCatalogProblem,
        val homes: List<AqaraCatalogHome> = emptyList(),
    ) : AqaraCatalogResult {
        override fun toString() = "AqaraCatalogResult.Unavailable($problem)"
    }
}

sealed interface AqaraSceneCatalogResult {
    class Ready(
        val names: List<String>,
        val scenes: List<AqaraCatalogScene> = emptyList(),
    ) : AqaraSceneCatalogResult
    data class Unavailable(val problem: AqaraCatalogProblem) : AqaraSceneCatalogResult
}

/**
 * Dedicated read-only runtime, not exposed to the agent. Constructing the catalog does not connect.
 * Call [refresh] only from an explicit local action and [close] when dropping session credentials.
 * Each refresh uses a short session; neither credentials nor the resulting display data are cached.
 */
class AqaraHomeCatalog(
    private val factory: McpSessionFactory,
    private val credentials: McpCredentialProvider,
    private val timeoutMillis: Long = 15_000,
) {
    init { require(timeoutMillis > 0) }

    private val mutex = Mutex()
    private var closed = false

    suspend fun refresh(): AqaraCatalogResult = mutex.withLock {
        if (closed) return@withLock AqaraCatalogResult.Unavailable(AqaraCatalogProblem.UNAVAILABLE)
        val runtime = McpRuntime(factory, credentials, catalogPolicy, timeoutMillis = timeoutMillis)
            .apply { register(AqaraMcp.config()) }
        try {
            var homes = emptyList<AqaraCatalogHome>()
            try {
                homes = runtime.readHomes()
                if (homes.isEmpty()) {
                    return@withLock AqaraCatalogResult.Ready(AqaraCatalogSnapshot(homes, emptyList(), emptyList()))
                }
                val rooms = runtime.catalogRows(roomTool, roomColumns) { table, row ->
                    val id = table.id(row, "positionid")
                    id to AqaraCatalogRoom(id, table.label(row, "positionname"))
                }
                val devices = runtime.catalogRows(deviceTool, deviceColumns) { table, row ->
                    val id = table.id(row, "endpointid")
                    val endpointName = table.label(row, "endpointname")
                    val deviceName = table.label(row, "devicename")
                    val type = table.label(row, "devicetype")
                    val roomId = table.optionalId(row, "positionid")
                    val roomName = table.label(row, "positionname", optional = true)
                    val room = if (roomId == null && roomName.isEmpty()) null else {
                        roomId?.let(rooms::get)?.takeIf { it.name == roomName }
                            ?: catalogFail(AqaraCatalogProblem.INCONSISTENT_REPLY)
                    }
                    val device: AqaraCatalogDevice = if (type.equals("Light", ignoreCase = true)) {
                        AqaraCatalogLight(id, endpointName, deviceName, room)
                    } else {
                        AqaraCatalogOtherDevice(id, endpointName, deviceName, type, room)
                    }
                    id to device
                }
                AqaraCatalogResult.Ready(AqaraCatalogSnapshot(homes, rooms.values, devices.values))
            } catch (failure: CatalogFailure) {
                AqaraCatalogResult.Unavailable(failure.problem, homes)
            }
        } finally {
            runtime.unregister(AqaraMcp.serverId)
        }
    }

    suspend fun readScenes(): AqaraSceneCatalogResult = mutex.withLock {
        if (closed) return@withLock AqaraSceneCatalogResult.Unavailable(AqaraCatalogProblem.UNAVAILABLE)
        val sceneTool = ToolId(AqaraMcp.serverId, "scene_base_inquiry")
        val runtime = McpRuntime(factory, credentials, McpAuthorization { id, arguments ->
            id == sceneTool && arguments.isEmpty()
        }, timeoutMillis = timeoutMillis).apply { register(AqaraMcp.config()) }
        try {
            val scenes = runtime.catalogRows(sceneTool, setOf("sceneid", "scenename"), allowEmptyMatrix = true) { table, row ->
                val id = table.id(row, "sceneid")
                id to AqaraCatalogScene(id, table.label(row, "scenename"))
            }
            val sceneList = scenes.values.catalogList()
            AqaraSceneCatalogResult.Ready(sceneList.map { it.name }.catalogList(), sceneList)
        } catch (failure: CatalogFailure) {
            AqaraSceneCatalogResult.Unavailable(failure.problem)
        } finally {
            runtime.unregister(AqaraMcp.serverId)
        }
    }

    /** Executes an explicit synced Aqara scene once via official MCP scene_run. */
    suspend fun runScene(scene: AqaraCatalogScene): Boolean = mutex.withLock {
        if (closed) return@withLock false
        val primaryTool = ToolId(AqaraMcp.serverId, "scene_run")
        val legacyTool = ToolId(AqaraMcp.serverId, "run_scenes")
        val runtime = McpRuntime(factory, credentials, McpAuthorization { id, _ ->
            id == primaryTool || id == legacyTool
        }, timeoutMillis = timeoutMillis).apply { register(AqaraMcp.config()) }
        try {
            val tools = runtime.discoverServer(AqaraMcp.serverId)
            val discovered = tools.firstOrNull { it.id == primaryTool }
                ?: tools.firstOrNull { it.id == legacyTool }
                ?: return@withLock false
            val schemaObj = parseCatalogJson(discovered.inputSchemaJson)
            val schemaKeys = (schemaObj?.get("properties") as? JsonObject)?.keys.orEmpty()
            val arguments = when {
                "scene_ids" in schemaKeys -> JsonObject(mapOf("scene_ids" to JsonArray(listOf(JsonPrimitive(scene.id.rawValue)))))
                "scenes" in schemaKeys -> JsonObject(mapOf("scenes" to JsonArray(listOf(JsonPrimitive(scene.id.rawValue)))))
                "scene_id" in schemaKeys -> JsonObject(mapOf("scene_id" to JsonPrimitive(scene.id.rawValue)))
                else -> JsonObject(mapOf("scene_ids" to JsonArray(listOf(JsonPrimitive(scene.id.rawValue)))))
            }
            when (val result = runtime.invoke(discovered.id, arguments.toString())) {
                is ToolResult.Success -> {
                    val parsed = parseCatalogJson(result.contentJson)
                    parsed == null || !catalogServiceError(parsed)
                }
                is ToolResult.Failure -> false
            }
        } catch (_: Exception) {
            false
        } finally {
            runtime.unregister(AqaraMcp.serverId)
        }
    }

    /** Called after the user confirms a specific household. Never retries a switch. */
    suspend fun selectHome(home: AqaraCatalogHome): Boolean = mutex.withLock {
        if (closed) return@withLock false
        val arguments = JsonObject(mapOf("home" to JsonPrimitive(home.name)))
        val runtime = McpRuntime(factory, credentials, McpAuthorization { id, input ->
            (id == homeTool && input.isEmpty()) || (id == switchTool && input == arguments)
        }, timeoutMillis = timeoutMillis).apply { register(AqaraMcp.config()) }
        try {
            if (runtime.readHomes().singleOrNull { it.name == home.name } != home) return@withLock false
            runtime.invoke(switchTool, arguments.toString()) is ToolResult.Success
        } catch (_: CatalogFailure) {
            false
        } finally {
            runtime.unregister(AqaraMcp.serverId)
        }
    }

    suspend fun close() = mutex.withLock { closed = true }
}

private fun <T> Collection<T>.catalogList(): List<T> = Collections.unmodifiableList(ArrayList(this))

private val homeTool = ToolId(AqaraMcp.serverId, "all_homes_inquiry")
private val switchTool = ToolId(AqaraMcp.serverId, "switch_home")

private suspend fun McpRuntime.readHomes(): List<AqaraCatalogHome> =
    catalogRows(homeTool, homeColumns) { table, row ->
        val id = table.id(row, "homeid")
        id to AqaraCatalogHome(id, table.label(row, "homename"))
    }.values.catalogList()

private val roomTool = ToolId(AqaraMcp.serverId, "position_base_inquiry")
private val deviceTool = ToolId(AqaraMcp.serverId, "device_base_inquiry")
private val catalogReadTools = setOf(homeTool, roomTool, deviceTool)
private val catalogPolicy = McpAuthorization { id, arguments -> id in catalogReadTools && arguments.isEmpty() }
private val homeColumns = setOf("homeid", "homename")
private val roomColumns = setOf("positionid", "positionname")
private val deviceColumns = setOf("endpointid", "endpointname", "devicename", "devicetype", "positionid", "positionname")
private const val catalogFence = "\u0060\u0060\u0060"
private val successful = setOf("0", "200", "ok", "success")
private val failedStatuses = setOf("error", "failure", "failed", "unauthorized", "forbidden")

private class CatalogFailure(val problem: AqaraCatalogProblem) : IllegalArgumentException(problem.name)

private fun catalogFail(problem: AqaraCatalogProblem = AqaraCatalogProblem.UNRECOGNIZED_REPLY): Nothing =
    throw CatalogFailure(problem)

private suspend fun <R> McpRuntime.catalogRows(
    id: ToolId,
    columns: Set<String>,
    allowEmptyMatrix: Boolean = false,
    project: (CatalogTable, JsonArray) -> Pair<AqaraCatalogId, R>,
): Map<AqaraCatalogId, R> {
    val source = when (val result = invoke(id, "{}")) {
        is ToolResult.Success -> result.contentJson
        is ToolResult.Failure -> catalogFail(
            if (result.code == "tool_error") AqaraCatalogProblem.SERVICE_ERROR else AqaraCatalogProblem.UNAVAILABLE
        )
    }
    val tables = catalogTables(source)
    val projected = tables.map { matrix ->
        if (allowEmptyMatrix && matrix.isEmpty()) return@map emptyMap()
        val table = CatalogTable(matrix, columns)
        val records = linkedMapOf<AqaraCatalogId, R>()
        for (row in table.rows) {
            val (key, record) = project(table, row)
            if (key in records && records[key] != record) catalogFail(AqaraCatalogProblem.INCONSISTENT_REPLY)
            records[key] = record
        }
        records
    }
    if (projected.any { it != projected.first() }) catalogFail(AqaraCatalogProblem.INCONSISTENT_REPLY)
    return projected.first()
}

private class CatalogTable(matrix: JsonArray, required: Set<String>) {
    val rows: List<JsonArray>
    private val columns: Map<String, Int>

    init {
        val header = matrix.firstOrNull() as? JsonArray ?: catalogFail()
        if (matrix.size > 10_001 || header.size !in required.size..64) catalogFail()
        val labels = header.map { value ->
            val label = value.catalogString()?.takeIf { it.length in 1..64 } ?: catalogFail()
            label.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.takeIf { it.isNotEmpty() }
                ?: catalogFail()
        }
        if (!labels.containsAll(required) || labels.distinct().size != labels.size) catalogFail()
        columns = labels.withIndex().associate { it.value to it.index }
        rows = matrix.drop(1).map { (it as? JsonArray)?.takeIf { row -> row.size == header.size } ?: catalogFail() }
    }

    private fun cell(row: JsonArray, field: String): JsonElement = row[columns.getValue(field)]

    fun id(row: JsonArray, field: String): AqaraCatalogId = optionalId(row, field) ?: catalogFail()

    fun optionalId(row: JsonArray, field: String): AqaraCatalogId? {
        val element = cell(row, field)
        if (element == JsonNull) return null
        val primitive = element as? JsonPrimitive ?: catalogFail()
        if (primitive.isString && primitive.content.isEmpty()) return null
        if (!primitive.isString && primitive.content.toLongOrNull() == null) catalogFail()
        val value = primitive.content
        if (value.length !in 1..150 || value.any { it !in '!'..'~' }) catalogFail()
        return AqaraCatalogId(value)
    }

    fun label(row: JsonArray, field: String, optional: Boolean = false): String {
        val cell = cell(row, field)
        if (optional && cell == JsonNull) return ""
        val raw = cell.catalogString() ?: catalogFail()
        if (raw.length > 240 || raw.any { it.isISOControl() || it in '\u202A'..'\u202E' ||
                it in '\u2066'..'\u2069' || it == '\u061C' || it == '\u200E' || it == '\u200F' }) catalogFail()
        return raw.trim().also { if (!optional && it.isEmpty()) catalogFail() }
    }
}

private fun JsonElement?.catalogString(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun catalogTables(source: String): List<JsonArray> {
    val root = parseCatalogJson(source) ?: catalogFail()
    val carriers = mutableListOf<JsonObject>()
    if ("outputs" in root || "result" in root) carriers += root
    root["structuredContent"]?.takeUnless { it == JsonNull }?.let {
        carriers += it as? JsonObject ?: catalogFail()
    }
    val blocks = root["content"]?.let { it as? JsonArray ?: catalogFail() }.orEmpty()
    if (blocks.size > 24) catalogFail()
    for (node in blocks) {
        val block = node as? JsonObject ?: catalogFail()
        if (block["type"].catalogString() != "text") continue
        val text = block["text"].catalogString()?.trim() ?: catalogFail()
        if (text.startsWith("{") || text.startsWith(catalogFence)) carriers += parseCatalogJson(text) ?: catalogFail()
    }
    val levels = carriers.map { carrier ->
        val payload = carrier["result"]?.let { it as? JsonObject ?: catalogFail() } ?: carrier
        listOfNotNull(carrier, payload, payload["outputs"] as? JsonObject)
    }
    val objects = listOf(root) + levels.flatten()
    if (objects.any { it["code"].catalogString() == "ERROR.MultiHomesNeedChoice" }) {
        catalogFail(AqaraCatalogProblem.HOME_SELECTION_REQUIRED)
    }
    if (objects.any(::catalogServiceError)) catalogFail(AqaraCatalogProblem.SERVICE_ERROR)
    if (levels.isEmpty()) catalogFail()
    return levels.map { nodes -> nodes[1]["outputs"] as? JsonArray ?: catalogFail() }.distinct()
}

private fun catalogServiceError(obj: JsonObject): Boolean {
    fun value(key: String) = (obj[key] as? JsonPrimitive)?.takeUnless { it == JsonNull }?.content?.lowercase()
    val error = obj["error"]
    return value("isError") == "true" || value("success") == "false" ||
        error != null && error != JsonNull && value("error") !in setOf("", "0", "false") ||
        value("status") in failedStatuses ||
        listOf("code", "errcode", "errorCode").any { key ->
            val raw = obj[key]
            raw != null && raw != JsonNull && value(key) !in successful
        }
}

private fun parseCatalogJson(source: String): JsonObject? {
    if (source.length > 512_000) return null
    val trimmed = source.trim()
    val json = if (trimmed.startsWith(catalogFence) && trimmed.endsWith(catalogFence)) {
        val newline = trimmed.indexOf('\n')
        if (newline !in 3 until trimmed.length - 3) return null
        val language = trimmed.substring(3, newline).trim()
        if (language.isNotEmpty() && !language.equals("json", ignoreCase = true)) return null
        trimmed.substring(newline + 1, trimmed.length - 3).trim()
    } else trimmed
    if (!json.startsWith("{")) return null
    var depth = 0
    var quoted = false
    var escaped = false
    for (ch in json) {
        if (escaped) escaped = false
        else if (quoted && ch == '\\') escaped = true
        else if (ch == '"') quoted = !quoted
        else if (!quoted) {
            if (ch == '{' || ch == '[') depth++
            if (ch == '}' || ch == ']') depth--
            if (depth !in 0..40) return null
        }
    }
    if (quoted || depth != 0) return null
    return try { Json.parseToJsonElement(json) as? JsonObject } catch (_: IllegalArgumentException) { null }
}
