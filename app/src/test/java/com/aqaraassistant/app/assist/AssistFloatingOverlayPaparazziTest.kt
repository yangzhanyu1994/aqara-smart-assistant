package com.aqaraassistant.app.assist

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Rule
import org.junit.Test

class AssistFloatingOverlayPaparazziTest {
    private val phoneAspect = DeviceConfig.PIXEL_5.copy(
        screenWidth = AssistScreenshotPhoneWidthPx,
        screenHeight = AssistScreenshotPhoneHeightPx,
    )

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = phoneAspect,
        theme = "android:Theme.Material.Light.NoActionBar",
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
                reply = "正在查询设备状态",
            )
        }
    }

    @Test
    fun speakingState() {
        paparazzi.snapshot {
            AssistOverlayScreenshotScene(
                phase = AssistVoicePhase.Speaking,
                reply = "好的，客厅的灯已经关掉了",
            )
        }
    }

    @Test
    fun compareListeningWithMikaReference() {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = phoneAspect.copy(
                screenWidth = AssistScreenshotPhoneWidthPx * 2,
                screenHeight = AssistScreenshotPhoneHeightPx,
            ),
        )
        paparazzi.snapshot {
            AssistMikaReferenceCompareScene(
                phase = AssistVoicePhase.Listening,
                caption = "帮我关掉客厅的灯",
            )
        }
    }

    @Test
    fun compareThinkingWithMikaReference() {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = phoneAspect.copy(
                screenWidth = AssistScreenshotPhoneWidthPx * 2,
                screenHeight = AssistScreenshotPhoneHeightPx,
            ),
        )
        paparazzi.snapshot {
            AssistMikaReferenceCompareScene(
                phase = AssistVoicePhase.Processing,
                reply = "正在查询设备状态",
            )
        }
    }

    @Test
    fun compareSpeakingWithMikaReference() {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = phoneAspect.copy(
                screenWidth = AssistScreenshotPhoneWidthPx * 2,
                screenHeight = AssistScreenshotPhoneHeightPx,
            ),
        )
        paparazzi.snapshot {
            AssistMikaReferenceCompareScene(
                phase = AssistVoicePhase.Speaking,
                reply = "好的，客厅的灯已经关掉了",
            )
        }
    }
}