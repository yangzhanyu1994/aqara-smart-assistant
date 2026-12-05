package com.aqaraassistant.app.home

import mcp.AqaraLightEndpoint
import mcp.AqaraPower

internal data class V3LightTarget(val name: String, val endpoint: String, val room: String) {
    val label get() = "$room / $name（端点：$endpoint）"
    fun match(endpoints: List<AqaraLightEndpoint>) = endpoints.singleOrNull {
        it.deviceName == name && it.endpointName == endpoint && it.roomName == room
    }
    override fun toString() = "V3LightTarget(redacted)"
}

internal val AqaraPower.opposite get() = if (this == AqaraPower.ON) AqaraPower.OFF else AqaraPower.ON
internal val AqaraPower.action get() = if (this == AqaraPower.ON) "开灯" else "关灯"
internal val AqaraPower.reading get() = if (this == AqaraPower.ON) "已开启" else "已关闭"

internal data class V3LightConfirmation(val target: V3LightTarget, val expected: AqaraPower) {
    val desired get() = expected.opposite
    val label get() = "对 ${target.label} 执行一次「${desired.action}」？\n${expected.reading}"
    override fun toString() = "V3LightConfirmation(redacted)"
}

internal data class V3LightPowerUi(
    val key: String,
    val busy: Boolean = false,
    val power: AqaraPower? = null,
    val brightnessPercent: Int? = null,
    val colorTempKelvin: Int? = null,
    val ready: Boolean = false,
    val hint: String? = null,
    val pending: V3LightConfirmation? = null,
) {
    override fun toString() = "V3LightPowerUi(redacted)"
}
