package com.aqaraassistant.app.aqaramcp

import com.aqaraassistant.agent.RoomLightLevelCommand
import com.aqaraassistant.agent.ToolExecutionOutcome
import host.LocalExecutionAttempt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import mcp.AqaraCatalogId
import mcp.AqaraCatalogSnapshot
import mcp.AqaraDeviceController
import mcp.AqaraDeviceStatus
import mcp.AqaraPower
import mcp.DeviceVerifyOutcome

/** A model proposal already bound to the user's exact room and percentage. Never use fuzzy control. */
internal object RoomLightLevelExecution {
    suspend fun execute(
        command: RoomLightLevelCommand,
        snapshot: AqaraCatalogSnapshot,
        visible: Map<AqaraCatalogId, String>,
        controller: AqaraDeviceController,
        stillCurrent: () -> Boolean,
        onStatus: (AqaraCatalogId, AqaraDeviceStatus) -> Unit,
        onAudit: (LocalExecutionAttempt) -> Unit,
    ): ToolExecutionOutcome {
        val changed = ToolExecutionOutcome.Failed("家庭或设备目录已变化，请重新同步后再试。")
        if (!stillCurrent() || snapshot.homes.isEmpty()) return changed
        if (command.brightness !in 1..100) return ToolExecutionOutcome.Failed("亮度必须在 1 到 100 之间。")
        val room = snapshot.rooms.singleOrNull { it.name == command.room }
            ?: return ToolExecutionOutcome.Failed("没有找到唯一的指定房间，请确认房间名称。")
        val roster = snapshot.devices.filter { it.room == room }
        val candidates = roster.filter { it.id in visible }
        if (candidates.isEmpty()) return ToolExecutionOutcome.Failed("指定房间没有可控制的可见灯具。")
        if (candidates.size != visible.size) return changed
        val live = controller.discoverAll() ?: return ToolExecutionOutcome.Failed("未能核对灯具目录，未发送控制指令。")
        // Hidden lights remain excluded. A new or moved light warrants a fresh catalog, not a wider batch.
        if (!stillCurrent() || live.any { ep ->
                ep.roomName == room.name && ep.isLightType() && roster.none { ep.matchesCatalogId(it.id) }
            }) return changed
        val skipped = mutableListOf<String>()
        val targets = candidates.mapNotNull { device ->
            val ep = live.singleOrNull { it.matchesCatalogId(device.id) } ?: return changed
            if (ep.roomName != room.name || ep.deviceName != device.deviceName ||
                ep.endpointName != device.endpointName || !ep.deviceType.equals(device.deviceType, ignoreCase = true)
            ) return changed
            val label = visible.getValue(device.id)
            // A plug or wall switch can have 灯 in its name. Its label is not evidence of a dimmable light.
            if (!ep.isLightType()) {
                skipped += "$label（设备类型不是灯具，未操作）"
                return@mapNotNull null
            }
            device.id to ep.id
        }
        if (targets.isEmpty()) return ToolExecutionOutcome.Failed("没有可核实的灯具，未操作。")
        val verified = mutableListOf<String>()
        val unconfirmed = mutableListOf<String>()
        var unknownDelivery = false
        val goal = "开启且亮度为${command.brightness}%"
        fun summary() = buildString {
            if (verified.isNotEmpty()) append("已核实${room.name}以下灯具$goal：${verified.joinToString("、")}。")
            if (unconfirmed.isNotEmpty()) append("未能确认$goal：${unconfirmed.joinToString("、")}。")
            if (skipped.isNotEmpty()) append("已跳过：${skipped.joinToString("、")}。")
        }
        val interrupted = ToolExecutionOutcome.OutcomeUnknown("家庭或设备已变化，已停止后续操作。先前下发的指令可能已生效，请检查实际状态。")
        for ((id, endpoint) in targets) {
            currentCoroutineContext().ensureActive()
            if (!stillCurrent()) return if (verified.isEmpty() && unconfirmed.isEmpty()) changed else interrupted
            val label = visible.getValue(id)
            var attempt = LocalExecutionAttempt.DELIVERY_UNKNOWN
            try {
                val result = controller.turnOnWithSettingsVerified(
                    endpointId = endpoint, brightness = command.brightness, kelvin = null, stillCurrent = stillCurrent,
                )
                if (!stillCurrent()) return interrupted
                // Failure on the second write may leave the first one applied. Never replay either write.
                val noAck = result.outcome == DeviceVerifyOutcome.FAILED
                val status = if (noAck) controller.readStatuses(listOf(endpoint))[endpoint] else result.actualStatus
                if (!stillCurrent()) return interrupted
                status?.let { onStatus(id, it) }
                if (result.outcome == DeviceVerifyOutcome.VERIFIED && status?.online == true &&
                    status.power == AqaraPower.ON && status.brightnessPercent == command.brightness
                ) {
                    attempt = LocalExecutionAttempt.READBACK_VERIFIED
                    verified += label
                } else {
                    unknownDelivery = unknownDelivery || noAck
                    val note = if (noAck) "指令未获确认，" else ""
                    unconfirmed += "$label（$note${describe(status)}）"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                unconfirmed += "$label（操作中断，结果未知）"
                return ToolExecutionOutcome.OutcomeUnknown(summary() + "已停止后续操作，请检查实际状态。")
            } finally {
                onAudit(attempt)
            }
        }
        val message = summary()
        return when {
            unknownDelivery -> ToolExecutionOutcome.OutcomeUnknown(message)
            unconfirmed.isNotEmpty() || skipped.isNotEmpty() -> ToolExecutionOutcome.SubmittedUnconfirmed(message)
            else -> ToolExecutionOutcome.Success(message)
        }
    }

    private fun describe(status: AqaraDeviceStatus?) = when {
        status == null -> "未收到可核对的状态"
        !status.online -> "设备离线"
        status.power == AqaraPower.OFF -> "回读仍为关闭"
        status.power != AqaraPower.ON -> "未回报开关状态"
        status.brightnessPercent == null -> "已开启，未回报亮度"
        else -> "已开启，回读亮度为${status.brightnessPercent}%"
    }
}
