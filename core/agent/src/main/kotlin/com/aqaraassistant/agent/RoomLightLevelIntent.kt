package com.aqaraassistant.agent

import com.aqaraassistant.llm.LlmToolDefinition
import java.text.Normalizer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

data class RoomLightLevelCommand(val room: String, val brightness: Int)

/** Authorization bound for a model proposal, never a shortcut that executes a user utterance. */
object RoomLightLevelIntent {
    const val TOOL_NAME = "turn_on_room_lights_at_brightness"

    private const val target =
        """(?:把|将)?([\p{L}0-9]{1,16}?)(?:里面的|里的|的)?(?:所有|全部|全都)的?(?:灯具|灯光|灯)"""
    private const val on = "(?:都|全部|全都)?(?:打开|开启)"
    private const val level =
        "(?:把|将)?的?(?:都|全部)?(?:亮度(?:都|全部)?)?(?:调到|调至|调整到|调整为|设置为|设为|设到)?(100|[1-9][0-9]?)%"
    private const val join = ",?(?:并且|并|再|然后|同时)?"
    private val forms = listOf(
        Regex("$target$level$join$on"),
        Regex("$on$target$join$level"),
        Regex("$target$on$join$level"),
    )
    private val invalidRoom = Regex(
        "所有|全部|全都|全屋|全宅|全家|家里|家中|整个|设备|开关|灯|亮度|色温|场景|模式|" +
            "不要|不|别|勿|莫|除|如果|假如|等到|分钟|小时|明天|定时|预约|取消|提醒|查询|关闭|关掉|打开|开启|和|与|或|以及|吗|呢|能否|是否|怎么|为什么|请问",
    )
    private val roomForm = Regex("""[\p{L}0-9]{1,16}""")
    private val lead = Regex("^(?:请帮我|麻烦你|麻烦|请你|请|帮我|给我)")
    private val percent = Regex("100|[1-9][0-9]?")

    private fun validRoom(room: String) = roomForm.matches(room) &&
        room !in setOf("家", "全", "都", "把", "将", "所有房间", "这里", "那里") &&
        !invalidRoom.containsMatchIn(room)

    fun parse(raw: String): RoomLightLevelCommand? {
        if (raw.length > 120) return null
        val text = Normalizer.normalize(raw, Normalizer.Form.NFKC)
            .filterNot(Char::isWhitespace)
            .trimEnd('。', '.', '!', '吧')
        val instruction = text.replaceFirst(lead, "")
        for (form in forms) {
            val match = form.matchEntire(instruction) ?: continue
            val room = match.groupValues[1]
            if (validRoom(room)) return RoomLightLevelCommand(room, match.groupValues[2].toInt())
        }
        return null
    }

    fun commandFromArguments(args: JsonObject): RoomLightLevelCommand? {
        if (args.keys != setOf("room", "brightness")) return null
        val room = args["room"] as? JsonPrimitive ?: return null
        val brightness = args["brightness"] as? JsonPrimitive ?: return null
        if (!room.isString || !validRoom(room.content)) return null
        if (brightness.isString || !percent.matches(brightness.content)) return null
        return RoomLightLevelCommand(room.content, brightness.content.toInt())
    }

    fun toolDefinition() = LlmToolDefinition(
        name = TOOL_NAME,
        description = "仅在用户明确要求打开一个房间的所有灯并设置亮度百分比时调用一次。按原文填写房间和亮度，不得拆分或扩大范围。",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("room") {
                    put("type", "string")
                    put("minLength", 1)
                    put("maxLength", 16)
                    put("description", "用户指定的单个房间名，例如客厅。不能省略或填全屋。")
                }
                putJsonObject("brightness") {
                    put("type", "integer")
                    put("minimum", 1)
                    put("maximum", 100)
                    put("description", "用户指定的亮度百分比整数，例如 100。")
                }
            }
            put("required", buildJsonArray {
                add(JsonPrimitive("room"))
                add(JsonPrimitive("brightness"))
            })
            put("additionalProperties", false)
        },
    )
}
