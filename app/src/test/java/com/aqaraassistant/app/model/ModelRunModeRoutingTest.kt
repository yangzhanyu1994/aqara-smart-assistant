package com.aqaraassistant.app.model

import com.aqaraassistant.app.settings.V3CredentialStatus
import com.aqaraassistant.app.storage.ModelRunMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ModelRunModeRoutingTest {

    private val cloudProfile = TextModelProfile.create(
        id = "deepseek",
        name = "DeepSeek",
        protocol = TextModelProtocol.OPENAI_COMPATIBLE,
        model = "deepseek-chat",
        endpoint = "https://api.deepseek.com/chat/completions",
    )!!

    @Test
    fun onDeviceModeNeverFallsBackToCloudEvenWhenCloudConfigured() {
        val decision = ModelRunModePolicy.decide(
            mode = ModelRunMode.ON_DEVICE,
            localModelLoaded = false,
            loadedLocalModelId = null,
            loadedLocalModelName = null,
            activeCloudProfile = cloudProfile,
            activeCloudStatus = V3CredentialStatus.Verified,
            hybridAllowCloudFallback = true,
        )
        assertIs<ModelRouteDecision.Unavailable>(decision)
        assertFalse(
            ModelRunModePolicy.isTextModelReadyForMode(
                mode = ModelRunMode.ON_DEVICE,
                localModelLoaded = false,
                activeCloudStatus = V3CredentialStatus.Verified,
                hasActiveCloudProfile = true,
                hybridAllowCloudFallback = true,
            ),
        )
    }

    @Test
    fun hybridModeRequiresExplicitAuthorizationBeforeCloudFallback() {
        val denied = ModelRunModePolicy.decide(
            mode = ModelRunMode.HYBRID,
            localModelLoaded = false,
            loadedLocalModelId = null,
            loadedLocalModelName = null,
            activeCloudProfile = cloudProfile,
            activeCloudStatus = V3CredentialStatus.Verified,
            hybridAllowCloudFallback = false,
        )
        assertIs<ModelRouteDecision.Unavailable>(denied)

        val allowed = ModelRunModePolicy.decide(
            mode = ModelRunMode.HYBRID,
            localModelLoaded = false,
            loadedLocalModelId = null,
            loadedLocalModelName = null,
            activeCloudProfile = cloudProfile,
            activeCloudStatus = V3CredentialStatus.Verified,
            hybridAllowCloudFallback = true,
        )
        val cloud = assertIs<ModelRouteDecision.UseCloud>(allowed)
        assertTrue(cloud.isHybridFallback)
    }

    @Test
    fun hybridAndOnDevicePreferLoadedLocalModel() {
        for (mode in listOf(ModelRunMode.ON_DEVICE, ModelRunMode.HYBRID)) {
            val decision = ModelRunModePolicy.decide(
                mode = mode,
                localModelLoaded = true,
                loadedLocalModelId = "minicpm5-2b-q4km",
                loadedLocalModelName = "MiniCPM5-2B (Q4_K_M)",
                activeCloudProfile = cloudProfile,
                activeCloudStatus = V3CredentialStatus.Verified,
                hybridAllowCloudFallback = true,
            )
            val local = assertIs<ModelRouteDecision.UseLocal>(decision)
            assertEquals("minicpm5-2b-q4km", local.modelId)
        }
    }
}
