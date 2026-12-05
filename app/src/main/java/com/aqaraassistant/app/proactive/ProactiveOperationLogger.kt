package com.aqaraassistant.app.proactive

import android.content.Context
import com.aqaraassistant.app.storage.AiSceneAction

object ProactiveOperationLogger {

    fun logDeviceControl(context: Context, action: AiSceneAction) {
        val store = OperationLogStore(context)
        val (snap, weekday, minuteOfDay) = ProactiveContextCollector.capture(context)
        store.append(
            ProactiveOperationLogEntry(
                weekday = weekday,
                minuteOfDay = minuteOfDay,
                kind = ProactiveOperationKind.DEVICE_CONTROL,
                actionKey = ProactivePatternMiner.actionKeyDevice(action),
                deviceAction = action,
                context = snap,
            ),
        )
    }

    fun logSceneRun(context: Context, sceneId: String, sceneName: String) {
        val store = OperationLogStore(context)
        val (snap, weekday, minuteOfDay) = ProactiveContextCollector.capture(context)
        store.append(
            ProactiveOperationLogEntry(
                weekday = weekday,
                minuteOfDay = minuteOfDay,
                kind = ProactiveOperationKind.RUN_SCENE,
                actionKey = ProactivePatternMiner.actionKeyScene(sceneId, sceneName),
                sceneId = sceneId,
                sceneName = sceneName,
                context = snap,
            ),
        )
    }
}