package com.aqaraassistant.agent

import com.aqaraassistant.llm.LlmToolDefinition
import java.text.Normalizer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

enum class BulkPower { ON, OFF }

/**
 * One light from the local roster. [id] is the host's in-memory key, not an MCP secret.
 * [names] are the card, endpoint, and device labels used only to match a subtype such as 灯带.
 */
data class BulkLightDevice(
    val id: String,
    val roomName: String,
    val names: List<String>,
    val isLight: Boolean,
    val primaryName: String,
)

/** A pure power command. Off commands never carry brightness, color temperature, or color. */
data class BulkLightCommand(
    val power: BulkPower,
    val room: String?,
    val deviceType: String?,
)

data class PlannedLightAction(
    val deviceId: String,
    val name: String,
    val roomName: String,
    val power: BulkPower,
)

data class BulkLightPlan(
    val command: BulkLightCommand,
    val actions: List<PlannedLightAction>,
)

data class BulkLightWriteResult(
    val verified: Boolean,
    val failed: Boolean,
    val detail: String,
)

data class BulkLightDeviceResult(
    val action: PlannedLightAction,
    val write: BulkLightWriteResult,
)

data class BulkLightReport(
    val plan: BulkLightPlan,
    val results: List<BulkLightDeviceResult>,
) {
    fun summary(): String {
        val place = plan.command.room ?: "家中"
        if (plan.actions.isEmpty()) return "${place}没有可控制的灯。"
        val verb = if (plan.command.power == BulkPower.ON) "打开" else "关闭"
        val wholeHome = plan.command.room == null
        fun label(action: PlannedLightAction): String {
            if (!wholeHome) return action.name
            if (action.roomName.isBlank() || action.name.contains(action.roomName)) return action.name
            return "${action.roomName}${action.name}"
        }
        val ok = results.filter { it.write.verified }
        val bad = results.filter { !it.write.verified }
        val head = if (ok.isEmpty()) {
            "没能${verb}${place}的灯。"
        } else {
            "已${verb}${place}的灯：${ok.joinToString("、") { label(it.action) }}。"
        }
        if (bad.isEmpty()) return head
        val tail = bad.joinToString("、") { "${label(it.action)}（${it.write.detail}）" }
        return head + "未能确认：$tail。"
    }
}

/**
 * Validates the explicit scope and direction of a model-proposed light batch.
 * Parsing alone neither invokes the model nor authorizes a device operation.
 */
object BulkLightIntent {
    const val TOOL_NAME: String = "set_devices_power"

    private val specificTypes = listOf(
        "吸顶灯", "落地灯", "床头灯", "氛围灯", "灯带", "射灯", "筒灯", "台灯", "吊灯", "壁灯", "夜灯", "彩灯", "主灯",
    )
    private val genericTypes = setOf("灯", "灯光", "灯具")
    private val typeAlt = (specificTypes + listOf("灯具", "灯光", "灯")).joinToString("|")
    private val verbAlt = "关一下|开一下|关闭|关掉|关上|打开|开启|熄灭|灭掉|关灯|开灯|关了|开了"
    private val quantAlt = "所有|全部|全都|一切"
    private val homeAlt = "整个屋子|整个家|全屋|家里|家中|全家|全宅"
    private val homeWords = setOf("整个屋子", "整个家", "全屋", "家里", "家中", "全家", "全宅")
    private val disqualify = Regex("亮度|色温|颜色|调暖|调冷|调亮|调暗|调到|调至|百分之|%|％|场景|模式|空调|窗帘|风扇|插座|门锁|安防")

    // Do not treat a negation, question, conditional, or exception as permission to write.
    private val nonCommand = Regex("不|别|勿|禁止|取消|除|保留|跳过|只剩|其余|剩下|其他|其它|请问|能否|是否|怎么|如何|如果|假如|定时|稍后|分钟后|小时后|每天|明天")
    private val invalidRoom = Regex("$verbAlt|$quantAlt|.+(?:和|或|与|及|并).+|这间|那间|它们|这些|那些|这里|那里|各个|哪个|重新")
    private val powerKeys = setOf("room", "device_type", "power")

    // In 「全部打开客厅所有的灯」 the first 全部 modifies the verb, not the room.
    // A second quantifier is optional, but an explicit target and light noun are not.
    private val quantBeforeVerb = Regex(
        "^(?:把|将)?(?:$quantAlt)(?<verb>$verbAlt)(?<room>.+?)的?(?:$quantAlt)?的?(?<type>$typeAlt)$",
    )
    private val verbThenQuant = Regex(
        "^(?:把|将)?(?<verb>$verbAlt)(?<home>$homeAlt)?(?<room>.*?)(?<quant>$quantAlt)的?(?<type>$typeAlt)$",
    )
    private val quantThenVerb = Regex(
        "^(?:把|将)?(?<home>$homeAlt)?(?<room>.*?)(?<quant>$quantAlt)的?(?<type>$typeAlt)(?:都)?(?<verb>$verbAlt)$",
    )
    private val typeThenQuant = Regex(
        "^(?:把|将)?(?<home>$homeAlt)?(?<room>.*?)(?<type>$typeAlt)(?<quant>$quantAlt)(?:都)?(?<verb>$verbAlt)$",
    )
    private val quantThenRoom = Regex(
        "^(?<verb>$verbAlt)?(?<quant>$quantAlt)的?(?<home>$homeAlt)?(?<room>.*?)的?(?<type>$typeAlt)(?:都)?(?<verb2>$verbAlt)?$",
    )
    private val allOfType = Regex(
        "^(?:把|将)?(?<home>$homeAlt)?(?<room>.*?)(?:的)?(?<type>$typeAlt)都(?<verb>$verbAlt)$",
    )
    private val wholeHome = Regex(
        "^(?<verb>$verbAlt)?(?<home>$homeAlt)的?(?<quant>$quantAlt)?的?(?<type>$typeAlt)(?:都)?(?<verb2>$verbAlt)?$",
    )
    private val wholeHomeShort = Regex("^(?<home>$homeAlt)(?<verb>关灯|开灯)$")

    fun parse(raw: String): BulkLightCommand? {
        val text = normalize(raw) ?: return null
        if (text.length !in 2..48) return null
        if (disqualify.containsMatchIn(text) || nonCommand.containsMatchIn(text)) return null
        if (text.contains('吗') || text.contains('呢') || text.contains('？') || text.contains('?')) return null
        val patterns = listOf(quantBeforeVerb, verbThenQuant, quantThenVerb, typeThenQuant, quantThenRoom, allOfType, wholeHome, wholeHomeShort)
        for (pattern in patterns) {
            val match = pattern.matchEntire(text) ?: continue
            commandFromMatch(match)?.let { return it }
        }
        return null
    }

    fun looksLikeBulkUtterance(text: String): Boolean {
        if (parse(text) != null) return true
        val bulk = listOf("所有", "全部", "全都", "全屋").any { text.contains(it) }
        return bulk && text.contains("灯")
    }

    fun plan(command: BulkLightCommand, roster: List<BulkLightDevice>): BulkLightPlan {
        // Resolve once, against the visible roster. A missing or ambiguous room is NOT the whole home.
        val room = command.room?.let { requested ->
            resolveRoom(requested, roster) ?: return BulkLightPlan(command, emptyList())
        }
        val actions = roster.mapNotNull { device ->
            if (!device.isLight || device.id.isBlank()) return@mapNotNull null
            if (room != null && device.roomName.trim() != room) return@mapNotNull null
            val type = command.deviceType
            if (type != null && device.names.none { it.contains(type) }) return@mapNotNull null
            val name = device.primaryName.ifBlank { device.names.firstOrNull { it.isNotBlank() }.orEmpty() }
            if (name.isBlank()) return@mapNotNull null
            PlannedLightAction(device.id, name, device.roomName, command.power)
        }.distinctBy { it.deviceId }
        return BulkLightPlan(command, actions)
    }

    fun commandFromArguments(args: JsonObject): BulkLightCommand? {
        if (args.keys.any { it !in powerKeys } || args.values.any { (it as? JsonPrimitive)?.isString != true }) {
            return null
        }
        val power = when (primitiveText(args["power"])?.lowercase()) {
            "on" -> BulkPower.ON
            "off" -> BulkPower.OFF
            else -> return null
        }
        val room = (args["room"] as? JsonPrimitive)?.content?.trim()
            ?.takeUnless { it.isEmpty() || it in homeWords || it == "全部" }
        val type = (args["device_type"] as? JsonPrimitive)?.content?.trim()
            ?.takeUnless { it.isEmpty() || it in genericTypes || it == "all" || it == "全部" }
        if (type != null && type !in specificTypes) return null
        return BulkLightCommand(power, room, type)
    }

    fun toolDefinition(): LlmToolDefinition = LlmToolDefinition(
        name = TOOL_NAME,
        description = "一次打开或关闭某个房间或全屋的灯，只改开关。room 留空表示全屋；device_type 留空或填「灯」表示该范围全部灯具，也可填灯带/射灯/主灯。power 只能是 on 或 off，关灯时禁止传 on、亮度或色温。",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("room") {
                    put("type", "string")
                    put("description", "房间名，例如客厅。留空表示全屋")
                }
                putJsonObject("device_type") {
                    put("type", "string")
                    put("description", "灯、灯带、射灯、主灯等。留空表示全部灯具")
                }
                putJsonObject("power") {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        add(JsonPrimitive("on"))
                        add(JsonPrimitive("off"))
                    })
                    put("description", "on 打开，off 关闭")
                }
            }
            put("required", buildJsonArray { add(JsonPrimitive("power")) })
            put("additionalProperties", false)
        },
    )

    private fun commandFromMatch(match: MatchResult): BulkLightCommand? {
        val verbs = listOfNotNull(named(match, "verb"), named(match, "verb2"))
        if (verbs.isEmpty()) return null
        val powers = verbs.mapNotNull(::powerOfVerb).distinct()
        if (powers.size != 1) return null
        val typeToken = named(match, "type")
            ?: if (verbs.any { it == "关灯" || it == "开灯" }) "灯" else return null
        val room = when (val cleaned = cleanRoom(named(match, "room").orEmpty())) {
            RoomClean.Invalid -> return null
            RoomClean.Whole -> null
            is RoomClean.Named -> cleaned.name
        }
        return BulkLightCommand(powers.single(), room, deviceTypeOf(typeToken))
    }

    private fun named(match: MatchResult, name: String): String? = try {
        match.groups[name]?.value?.takeIf { it.isNotEmpty() }
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun powerOfVerb(verb: String): BulkPower? = when (verb) {
        "打开", "开启", "开灯", "开一下", "开了" -> BulkPower.ON
        "关闭", "关掉", "关上", "熄灭", "灭掉", "关灯", "关一下", "关了" -> BulkPower.OFF
        else -> null
    }

    private fun deviceTypeOf(type: String): String? = type.takeUnless { it in genericTypes }

    private sealed interface RoomClean {
        data object Whole : RoomClean
        data object Invalid : RoomClean
        data class Named(val name: String) : RoomClean
    }

    private fun cleanRoom(raw: String): RoomClean {
        var room = raw.trim()
        if (room.isEmpty() || room in homeWords) return RoomClean.Whole
        val fillers = listOf("里面的", "里头的", "里边的", "里面", "里头", "里边", "里的", "的")
        var changed = true
        while (changed) {
            changed = false
            for (filler in fillers) {
                if (room.startsWith(filler)) {
                    room = room.removePrefix(filler)
                    changed = true
                }
                if (room.endsWith(filler)) {
                    room = room.removeSuffix(filler)
                    changed = true
                }
            }
        }
        if (room in homeWords) return RoomClean.Whole
        if (room.length !in 1..8 || room.contains('灯') || invalidRoom.containsMatchIn(room)) return RoomClean.Invalid
        if (room.any { it !in '\u4e00'..'\u9fff' && !it.isLetterOrDigit() }) return RoomClean.Invalid
        if (room in setOf("设备", "开关", "家", "全", "都", "把", "将")) return RoomClean.Invalid
        return RoomClean.Named(room)
    }

    private fun resolveRoom(room: String, roster: List<BulkLightDevice>): String? {
        if (room.isBlank()) return null
        val rooms = roster.map { it.roomName.trim() }.filter { it.isNotEmpty() }.toSet()
        if (room in rooms) return room
        return when (room) {
            "卧室" -> rooms.filter { '卧' in it }.singleOrNull()?.takeIf { it == "主卧" || it == "主卧室" }
            "主卧室" -> "主卧".takeIf { it in rooms }
            "主卧" -> "主卧室".takeIf { it in rooms }
            "大厅" -> "客厅".takeIf { it in rooms }
            else -> null
        }
    }

    private fun normalize(raw: String): String? {
        if (raw.length > 120) return null
        var text = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC)
        text = text.replace(Regex("[\\s　]+"), "")
        text = text.trim('。', '！', '!', '～', '~', '.', '，', ',', '、', '；', ';', '吧', '呀', '啊', '哦')
        val leads = listOf("请帮我", "请你", "麻烦你", "帮我", "帮忙", "麻烦", "给我", "请")
        var changed = true
        while (changed) {
            changed = false
            for (lead in leads) {
                if (text.startsWith(lead)) {
                    text = text.removePrefix(lead)
                    changed = true
                }
            }
        }
        text = text.replace("给我", "").replace("帮我", "")
        text = text.removeSuffix("谢谢你").removeSuffix("谢谢").removeSuffix("感谢")
        return text.ifBlank { null }
    }
}

object BulkLightBatch {
    suspend fun execute(
        plan: BulkLightPlan,
        setPower: suspend (PlannedLightAction) -> BulkLightWriteResult,
    ): BulkLightReport {
        if (plan.actions.isEmpty()) return BulkLightReport(plan, emptyList())
        val results = plan.actions.map { action ->
            BulkLightDeviceResult(action, setPower(action))
        }
        return BulkLightReport(plan, results)
    }
}

internal data class PowerCallEffect(
    val turnsOn: Boolean,
    val turnsOff: Boolean,
    val adjustsAppearance: Boolean,
    val deviceKey: String?,
    val power: BulkPower?,
)

private val appearanceKeys = setOf("brightness", "color_temperature", "color", "color_temp")
private val appearanceAttributes = setOf("brightness", "color_temperature", "color", "color_temp")

/**
 * Rejects a tool call whose on/off direction contradicts the current user utterance,
 * and rejects a later call that flips a device already switched in this turn.
 * An explicit off may still carry hallucinated brightness fields; those must be stripped
 * by the host and are not themselves a reason to skip the off.
 */
object ExplicitPowerGuard {
    private val offVerb = Regex("关闭|关掉|关上|熄灭|关灯|关一下|灭掉|都关|全关|关了")
    private val onVerb = Regex("打开|开启|开灯|开一下|都开|全开|开了")

    fun direction(raw: String): BulkPower? {
        val text = raw.trim()
        if (text.isEmpty() || text.length > 200) return null
        if (listOf("吗", "？", "?", "为什么", "怎么", "哪些", "是不是", "有没有").any { text.contains(it) }) {
            return null
        }
        val off = offVerb.containsMatchIn(text) ||
            Regex("关[^开]{0,16}灯").containsMatchIn(text) ||
            Regex("灯[^开]{0,6}关").containsMatchIn(text)
        val on = onVerb.containsMatchIn(text) ||
            Regex("开[^关]{0,16}灯").containsMatchIn(text) ||
            Regex("灯[^关]{0,6}开").containsMatchIn(text)
        return when {
            off && !on -> BulkPower.OFF
            on && !off -> BulkPower.ON
            else -> null
        }
    }

    fun userIntentRejection(userText: String, toolName: String, arguments: JsonObject): String? {
        val want = direction(userText) ?: return null
        val effect = describe(toolName, arguments) ?: return null
        if (effect.turnsOn && effect.turnsOff) return "拒绝未标明方向的开关操作"
        if (want == BulkPower.OFF && effect.turnsOn) return "关灯指令不会执行打开"
        if (want == BulkPower.OFF && effect.adjustsAppearance && !effect.turnsOff) {
            return "关灯指令不会调节亮度、色温或颜色"
        }
        if (want == BulkPower.ON && effect.turnsOff && !effect.turnsOn) return "开灯指令不会执行关闭"
        return null
    }

    internal fun describe(toolName: String, args: JsonObject): PowerCallEffect? {
        val remote = toolName.removePrefix("aqara__")
        val relevant = toolName == "control_light" ||
            toolName == BulkLightIntent.TOOL_NAME ||
            remote == "device_status_control" ||
            remote == "fuzzy_device_batch_control"
        if (!relevant) return null
        if (toolName == BulkLightIntent.TOOL_NAME) {
            val power = when (primitiveText(args["power"])?.lowercase()) {
                "on" -> BulkPower.ON
                "off" -> BulkPower.OFF
                else -> null
            }
            val appearance = args.keys.any { it in appearanceKeys }
            if (power == null && !appearance) return null
            return PowerCallEffect(
                turnsOn = power == BulkPower.ON,
                turnsOff = power == BulkPower.OFF,
                adjustsAppearance = appearance,
                deviceKey = "bulk:${primitiveText(args["room"]).orEmpty()}:${primitiveText(args["device_type"]).orEmpty()}",
                power = power,
            )
        }
        val attribute = primitiveText(args["attribute"])?.lowercase()
        val action = primitiveText(args["action"])?.lowercase()
        val attrAppearance = attribute in appearanceAttributes
        val toggle = action == "toggle" || action == "切换"
        val on = action == "on" || action == "turn_on"
        val off = action == "off" || action == "turn_off"
        val attrPower = attribute == null || attribute == "on_off" || attribute == "power"
        val turnsOn = !attrAppearance && (toggle || (attrPower && on))
        val turnsOff = !attrAppearance && (toggle || (attrPower && off))
        val adjusts = attrAppearance || (args.keys.any { it in appearanceKeys } && !off)
        if (!turnsOn && !turnsOff && !adjusts) return null
        val power = when {
            turnsOn && !turnsOff -> BulkPower.ON
            turnsOff && !turnsOn -> BulkPower.OFF
            else -> null
        }
        return PowerCallEffect(turnsOn, turnsOff, adjusts, deviceKey(args), power)
    }

    private fun deviceKey(args: JsonObject): String? {
        primitiveText(args["device_name"])?.let { return "name:${it.lowercase()}" }
        primitiveText(args["device_query"])?.let { return "name:${it.lowercase()}" }
        val ids = (args["device_ids"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf(String::isNotEmpty) }
            ?.sorted()
            .orEmpty()
        if (ids.isNotEmpty()) return "ids:${ids.joinToString(",")}"
        return null
    }
}

/** Per-turn memory of power writes so a later call cannot flip the same device. */
class TurnPowerLedger {
    private val powerByKey = mutableMapOf<String, BulkPower>()

    fun rejection(userText: String, toolName: String, arguments: JsonObject): String? {
        ExplicitPowerGuard.userIntentRejection(userText, toolName, arguments)?.let { return it }
        val effect = ExplicitPowerGuard.describe(toolName, arguments) ?: return null
        val key = effect.deviceKey ?: return null
        val prior = powerByKey[key] ?: return null
        if (prior == BulkPower.OFF && (effect.turnsOn || (effect.adjustsAppearance && !effect.turnsOff))) {
            return "本轮已关闭该设备，拒绝再打开或调节亮度色温"
        }
        if (prior == BulkPower.ON && effect.turnsOff && !effect.turnsOn) {
            return "本轮已打开该设备，拒绝再关闭"
        }
        return null
    }

    fun record(toolName: String, arguments: JsonObject) {
        val effect = ExplicitPowerGuard.describe(toolName, arguments) ?: return
        val key = effect.deviceKey ?: return
        val power = effect.power ?: return
        if (effect.turnsOn && effect.turnsOff) return
        powerByKey.putIfAbsent(key, power)
    }
}

private fun primitiveText(element: kotlinx.serialization.json.JsonElement?): String? =
    (element as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
