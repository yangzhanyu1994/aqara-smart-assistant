package com.aqaraassistant.app.model

import com.aqaraassistant.app.readiness.AppSessionReadiness
import com.aqaraassistant.app.settings.V3CredentialStatus
import com.aqaraassistant.app.storage.ModelRunMode

/**
 * 端云三模式路由决策结果：
 * - 端侧模式下绝不隐式回退云端；
 * - 智能混合模式仅在显式授权且本地不可用时才回退云端，并标注来源。
 */
sealed interface ModelRouteDecision {
    data class UseLocal(
        val modelId: String,
        val modelDisplayName: String,
    ) : ModelRouteDecision

    data class UseCloud(
        val profile: TextModelProfile,
        val isHybridFallback: Boolean,
    ) : ModelRouteDecision

    data class Unavailable(
        val reason: String,
    ) : ModelRouteDecision
}

object ModelRunModePolicy {

    fun decide(
        mode: ModelRunMode,
        localModelLoaded: Boolean,
        loadedLocalModelId: String?,
        loadedLocalModelName: String?,
        activeCloudProfile: TextModelProfile?,
        activeCloudStatus: V3CredentialStatus,
        hybridAllowCloudFallback: Boolean,
    ): ModelRouteDecision = when (mode) {
        ModelRunMode.ON_DEVICE -> {
            if (localModelLoaded && !loadedLocalModelId.isNullOrBlank()) {
                ModelRouteDecision.UseLocal(
                    modelId = loadedLocalModelId,
                    modelDisplayName = loadedLocalModelName ?: "MiniCPM 本地模型",
                )
            } else {
                ModelRouteDecision.Unavailable(
                    "当前为端侧模式，请先在「我的 → 模型配置」下载或导入并加载 MiniCPM 本地模型（端侧模式不会隐式回退云端）。",
                )
            }
        }
        ModelRunMode.CLOUD -> {
            if (activeCloudProfile != null && AppSessionReadiness.credentialUsable(activeCloudStatus)) {
                ModelRouteDecision.UseCloud(activeCloudProfile, isHybridFallback = false)
            } else if (activeCloudProfile == null) {
                ModelRouteDecision.Unavailable("请先在「我的 → 模型配置」填写云端模型 API Key。")
            } else {
                ModelRouteDecision.Unavailable("请先在「我的 → 模型配置」为 ${activeCloudProfile.name} 填写有效的 API Key。")
            }
        }
        ModelRunMode.HYBRID -> {
            if (localModelLoaded && !loadedLocalModelId.isNullOrBlank()) {
                ModelRouteDecision.UseLocal(
                    modelId = loadedLocalModelId,
                    modelDisplayName = loadedLocalModelName ?: "MiniCPM 本地模型",
                )
            } else if (hybridAllowCloudFallback &&
                activeCloudProfile != null &&
                AppSessionReadiness.credentialUsable(activeCloudStatus)
            ) {
                ModelRouteDecision.UseCloud(activeCloudProfile, isHybridFallback = true)
            } else if (!hybridAllowCloudFallback) {
                ModelRouteDecision.Unavailable(
                    "智能混合模式下 MiniCPM 本地模型未加载，且未开启「允许回退云端模型」隐私授权。",
                )
            } else {
                ModelRouteDecision.Unavailable("本地模型未加载，且云端备选模型尚未配置 API Key。")
            }
        }
    }

    fun isTextModelReadyForMode(
        mode: ModelRunMode,
        localModelLoaded: Boolean,
        activeCloudStatus: V3CredentialStatus,
        hasActiveCloudProfile: Boolean,
        hybridAllowCloudFallback: Boolean,
    ): Boolean = when (mode) {
        ModelRunMode.ON_DEVICE -> localModelLoaded
        ModelRunMode.CLOUD -> hasActiveCloudProfile && AppSessionReadiness.credentialUsable(activeCloudStatus)
        ModelRunMode.HYBRID -> localModelLoaded ||
            (hybridAllowCloudFallback && hasActiveCloudProfile && AppSessionReadiness.credentialUsable(activeCloudStatus))
    }
}
