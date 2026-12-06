package com.aqaraassistant.app.assist

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Rule
import org.junit.Test

class AssistFloatingOverlayPaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenHeight = 780),
        theme = "android:Theme.Material.NoActionBar",
    )

  private val wideDevice = DeviceConfig.PIXEL_5.copy(screenWidth = 860, screenHeight = 720)

    @Test
    fun listeningState() {
        paparazzi.snapshot {
            AssistOverlayScreenshotScene(
                phase = AssistVoicePhase.Listening,
                caption = "帮我关掉客厅的灯",
            )
        }
    }

    @Test
    fun thinkingState() {
        paparazzi.snapshot {
            AssistOverlayScreenshotScene(
                phase = AssistVoicePhase.Processing,
                reply = "正在查询设备状态…",
            )
        }
    }

    @Test
    fun speakingState() {
        paparazzi.snapshot {
            AssistOverlayScreenshotScene(
                phase = AssistVoicePhase.Speaking,
                reply = "好的，我已经为你关闭客厅的灯。",
            )
        }
    }

    @Test
    fun compareListening() {
        paparazzi.unsafeUpdateConfig(deviceConfig = wideDevice)
        paparazzi.snapshot {
            AssistMikaComparisonScene(
                phase = AssistVoicePhase.Listening,
                aqaraCaption = "帮我关掉客厅的灯",
                mikaStatus = "正在听…",
                mikaBody = "帮我关掉客厅的灯",
            )
        }
    }

    @Test
    fun compareThinking() {
        paparazzi.unsafeUpdateConfig(deviceConfig = wideDevice)
        paparazzi.snapshot {
            AssistMikaComparisonScene(
                phase = AssistVoicePhase.Processing,
                aqaraReply = "正在查询设备状态…",
                mikaStatus = "思考中…",
                mikaBody = "正在查询设备状态…",
            )
        }
    }

    @Test
    fun compareSpeaking() {
        paparazzi.unsafeUpdateConfig(deviceConfig = wideDevice)
        paparazzi.snapshot {
            AssistMikaComparisonScene(
                phase = AssistVoicePhase.Speaking,
                aqaraReply = "好的，我已经为你关闭客厅的灯。",
                mikaStatus = "播报中…",
                mikaBody = "好的，我已经为你关闭客厅的灯。",
            )
        }
    }
}