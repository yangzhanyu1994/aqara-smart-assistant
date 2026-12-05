package com.aqaraassistant.app.readiness

import com.aqaraassistant.app.model.TextModelProfile
import com.aqaraassistant.app.model.TextModelProtocol
import com.aqaraassistant.app.settings.V3CredentialStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSessionReadinessTest {

    @Test
    fun voiceAssistReadyAfterLegacyMigrationShape() {
        val input = AppReadinessInput(
            microphoneGranted = true,
            voiceStt = V3CredentialStatus.SavedLocally,
            voiceTts = V3CredentialStatus.Verified,
            activeTextModelStatus = V3CredentialStatus.SavedLocally,
            hasActiveTextModel = true,
        )
        assertTrue(AppSessionReadiness.evaluateVoiceAssist(input).ready)
    }

    @Test
    fun voiceAssistNotReadyBeforeHydrationDefaults() {
        val input = AppReadinessInput(
            microphoneGranted = false,
            voiceStt = V3CredentialStatus.NotConfigured,
            voiceTts = V3CredentialStatus.NotConfigured,
            activeTextModelStatus = V3CredentialStatus.NotConfigured,
            hasActiveTextModel = false,
        )
        val result = AppSessionReadiness.evaluateVoiceAssist(input)
        assertFalse(result.ready)
        assertTrue(ReadinessGap.TEXT_MODEL in result.gaps)
    }

    @Test
    fun workModelReadyMatchesMigratedDeepSeekProfile() {
        val profile = TextModelProfile.create(
            id = "deepseek",
            name = "DeepSeek",
            protocol = TextModelProtocol.OPENAI_COMPATIBLE,
            model = "deepseek-chat",
            endpoint = "https://api.deepseek.com/chat/completions",
        )!!
        assertTrue(
            AppSessionReadiness.workModelReady(
                profiles = listOf(profile),
                activeTextModelId = "deepseek",
                statusById = mapOf("deepseek" to V3CredentialStatus.Verified),
            ),
        )
    }
}