package com.aqaraassistant.app.voice

/** Explicit user and runtime authority for a single foreground voice turn. */
internal enum class VoiceStartDecision { Ready, Unconfirmed, Background, PermissionMissing, ConfigurationMissing, Busy }

internal fun decideVoiceStart(
    confirmed: Boolean,
    foreground: Boolean,
    micPermission: Boolean,
    keyConfiguration: Boolean,
    busy: Boolean,
): VoiceStartDecision = when {
    !confirmed -> VoiceStartDecision.Unconfirmed
    !foreground -> VoiceStartDecision.Background
    !micPermission -> VoiceStartDecision.PermissionMissing
    !keyConfiguration -> VoiceStartDecision.ConfigurationMissing
    busy -> VoiceStartDecision.Busy
    else -> VoiceStartDecision.Ready
}
