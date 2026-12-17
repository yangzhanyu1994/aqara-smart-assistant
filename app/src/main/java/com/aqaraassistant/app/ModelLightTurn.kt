package com.aqaraassistant.app

import com.aqaraassistant.agent.BulkLightCommand
import com.aqaraassistant.agent.BulkLightDevice
import com.aqaraassistant.agent.BulkLightIntent
import com.aqaraassistant.agent.BulkPower
import com.aqaraassistant.agent.RoomLightLevelCommand
import com.aqaraassistant.agent.RoomLightLevelIntent
import com.aqaraassistant.llm.LlmToolDefinition
import com.aqaraassistant.llm.LlmToolProposal
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * An authorization envelope, never a tool call. Only a matching proposal from the selected
 * model can cause a write. Assistant text, tool output and conversation history are not inputs.
 */
internal sealed class ModelLightTurn {
    abstract val toolName: String
    abstract val arguments: JsonObject

    class Clarify(val reason: String) : ModelLightTurn() {
        override val toolName = ""
        override val arguments = buildJsonObject {}
    }

    class Single(val command: LightCommands.Command) : ModelLightTurn() {
        override val toolName = "control_light"
        override val arguments = buildJsonObject {
            put("device_name", command.target)
            command.power?.let { put("action", it) }
            command.percent?.let { put("brightness", it) }
            command.kelvin?.let { put("color_temperature", it) }
        }
    }

    class Batch(
        val scope: BulkLightCommand,
        val targets: Set<String>,
        val level: RoomLightLevelCommand?,
    ) : ModelLightTurn() {
        override val toolName = if (level == null) BulkLightIntent.TOOL_NAME else RoomLightLevelIntent.TOOL_NAME
        override val arguments = buildJsonObject {
            scope.room?.let { put("room", it) }
            if (level == null) {
                scope.deviceType?.let { put("device_type", it) }
                put("power", if (scope.power == BulkPower.ON) "on" else "off")
            } else put("brightness", level.brightness)
        }

        // Retain neither prior brightness nor a whole-home permission across user turns.
        fun focus(now: Long): RoomFocus? = if (scope.room == null) null else RoomFocus(scope, targets, now)
    }

    class RoomFocus(val scope: BulkLightCommand, val targets: Set<String>, val time: Long)

    fun select(tools: List<LlmToolDefinition>): List<LlmToolDefinition> =
        if (this is Clarify) emptyList() else tools.filter { it.name == toolName }.take(1)

    fun accepts(proposal: LlmToolProposal): Boolean {
        if (this is Clarify || proposal.name != toolName) return false
        val args = proposal.arguments
        return when {
            this is Single -> args == arguments
            this is Batch && level != null -> RoomLightLevelIntent.commandFromArguments(args) == level
            this is Batch -> args.keys.all { it in setOf("room", "device_type", "power") } &&
                BulkLightIntent.commandFromArguments(args) == scope
            else -> false
        }
    }

    fun systemInstruction(): String =
        "根据用户本轮请求决定是否调用工具。仅允许调用一次 $toolName，授权参数为 $arguments。" +
            "这些参数是范围限制，不是执行结果。不得扩大范围、补充其他设置或重复执行。" +
            "没有工具回读前不得宣布成功。"

    companion object {
        private const val ASK_ROOM = "请说明要开关哪个房间的哪些灯，例如「打开客厅所有灯」。"
        private val retryPower = Regex("^(?:请|请帮我|帮我)?(?:重新|再|全部|全都|都|重新全部|全部重新|再全部)(打开|开启|关闭|关掉)(?:一下)?(?:吧)?[。！!.]*$")
        private val scopeMarker = Regex("所有|全部|全都|全屋|全家|全宅|整个家|一切|都|除|不含|不包括|保留|跳过|(?:和|以及|与|、).+灯")
        private val unscopedPower = Regex("^(?:请|请帮我|帮我)?(?:重新|再|全部|全都|都|重新全部|全部重新|再全部)?(?:打开|开启|关闭|关掉)(?:一下)?(?:吧|吗)?[。！!.？?]*$")

        private val unanchoredGroup = Regex("^(?:请|帮我|把|将|给我)*(?:除.+(?:之外|以外|外))?(?:其余|剩下|其他|其它|这些|那些|它们|所有|全部|全都|都|再|重新)+(?:打开|关闭|开启|关掉|关上|开|关)(?:一下)?(?:吧)?[。！!.？?]*$")
        private val immediateControl = Regex("打开|开启|关闭|关掉|关上|熄灭|调到|调至|改成|设为|调亮|调暗|开灯|关灯")
        private val indirectRequest = Regex("定时|自动化|分钟后|小时后|每天|明天|记住|创建场景|创建模式|状态|查看|查询|哪些|是否|了吗|开着|关着")

        /** Never allow an unparsed group or an unresolved pronoun to escape through raw MCP. */
        fun ambiguousGroup(text: String): Boolean {
            val compact = text.filterNot { it.isWhitespace() }
            return ("灯" in compact && scopeMarker.containsMatchIn(compact)) ||
                unscopedPower.matches(compact) || unanchoredGroup.matches(compact)
        }

        fun resolve(
            prompt: String,
            now: Long,
            roomFocus: RoomFocus?,
            singleFocus: LightCommands.Focus?,
            roster: List<BulkLightDevice>,
            rooms: List<String>,
        ): ModelLightTurn? {
            val compact = prompt.filterNot { it.isWhitespace() }
            val retry = retryPower.matchEntire(compact)
            val level = RoomLightLevelIntent.parse(prompt)
            val scope = when {
                retry != null -> {
                    val previous = roomFocus?.takeIf {
                        it.scope.room != null && now - it.time in 0L..90_000L
                    } ?: return Clarify(ASK_ROOM)
                    val action = retry.groupValues[1]
                    previous.scope.copy(power = if (action == "打开" || action == "开启") BulkPower.ON else BulkPower.OFF)
                }
                level != null -> BulkLightCommand(BulkPower.ON, level.room, null)
                else -> BulkLightIntent.parse(prompt)
            }
            if (scope != null) {
                val actions = BulkLightIntent.plan(scope, roster).actions
                if (actions.isEmpty()) return Clarify("没有匹配的可见灯具，请核对房间和灯名。")
                // Respect only aliases already resolved by the planner. A room with no visible
                // lights must not silently redirect a request to a similarly named room.
                val actualRoom = scope.room?.let { requested ->
                    val room = actions.map { it.roomName.trim() }.distinct().singleOrNull()
                    val names = rooms.map { it.trim() }
                    if (room.isNullOrBlank() || names.count { it == room } != 1) return Clarify(ASK_ROOM)
                    if (requested != room && (requested in names ||
                            (requested == "卧室" && names.count { '卧' in it } != 1))
                    ) return Clarify(ASK_ROOM)
                    room
                }
                val ids = actions.map { it.deviceId }.toSet()
                if (retry != null && ids != roomFocus?.targets) return Clarify("灯具范围已变化，请重新指定房间和灯具。")
                val boundLevel = level?.copy(room = actualRoom ?: return Clarify(ASK_ROOM))
                return Batch(scope.copy(room = actualRoom), ids, boundLevel)
            }
            if (unscopedPower.matches(compact) || unanchoredGroup.matches(compact)) return Clarify(ASK_ROOM)
            if (ambiguousGroup(prompt) && immediateControl.containsMatchIn(compact) &&
                !indirectRequest.containsMatchIn(compact)
            ) return Clarify("请一次指定一个房间、要控制的灯和操作。未向设备发送指令。")
            if (LightCommands.isRelative(prompt)) {
                val command = LightCommands.follow(prompt, singleFocus, now)
                    ?: return Clarify("请说一下要调哪盏灯和目标值。")
                return Single(command)
            }
            val single = LightCommands.parse(prompt) ?: return null
            if ("灯" !in single.target || ambiguousGroup(prompt)) return null
            if (single.target in setOf("灯", "灯光")) return Clarify("请告诉我要控制哪个房间的哪盏灯。")
            return Single(single)
        }
    }
}
