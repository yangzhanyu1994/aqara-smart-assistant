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
        paparazzi.snapshot {
            AssistMikaComparisonScene(
                phase = AssistVoicePhase.Listening,
                mikaPhaseLabel = "正在听…",
                mikaSubtitle = "胶囊卡片 322dp · 圆角 22dp",
                caption = "帮我关掉客厅的灯",
                mikaBody = "帮我关掉客厅的灯",
            )
        }
    }

    @Test
    fun compareThinking() {
        paparazzi.snapshot {
            AssistMikaComparisonScene(
                phase = AssistVoicePhase.Processing,
                mikaPhaseLabel = "思考中…",
                mikaSubtitle = "OrbMotion · 思考动效",
                reply = "正在查询设备状态…",
                mikaBody = "正在查询设备状态…",
            )
        }
    }

    @Test
    fun compareSpeaking() {
        paparazzi.snapshot {
            AssistMikaComparisonScene(
                phase = AssistVoicePhase.Speaking,
                mikaPhaseLabel = "播报中…",
                mikaSubtitle = "底部小卡片 · 非全屏 dim",
                reply = "好的，我已经为你关闭客厅的灯。",
                mikaBody = "好的，我已经为你关闭客厅的灯。",
            )
        }
    }
}