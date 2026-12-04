package com.aqaraassistant.llm

import java.text.Normalizer

/** A local proposal only. Nothing in this matcher can call a model, tool, or provider. */
class ExactSpokenLightProposal internal constructor(
    val target: LocalDeviceTarget,
    val desired: LocalLightPower,
) {
    override fun toString() = "ExactSpokenLightProposal(redacted)"
}

object ExactChineseLightCommand {
    private val actions = mapOf("打开" to LocalLightPower.ON, "关闭" to LocalLightPower.OFF)

    /**
     * Match the entire current utterance against a unique current catalog alias.
     * An app callback must show the target and desired state and revalidate them at confirmation.
     * Ambiguous aliases (including non-light ones) and non-exact speech cannot become actions.
     */
    fun match(transcript: String, catalog: List<LocalDeviceTarget>): ExactSpokenLightProposal? {
        if (transcript.length !in 3..72 || catalog.size > 1024 ||
            !Normalizer.isNormalized(transcript, Normalizer.Form.NFC) ||
            transcript.any { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
        ) return null
        val sentence = transcript.trim(' ').removeSuffix("。").removePrefix("请")
        for ((verb, desired) in actions) {
            if (!sentence.startsWith(verb)) continue
            val alias = sentence.removePrefix(verb)
            if (alias.length !in 1..64 || alias != alias.trim() ||
                alias.any { it in "？?。.!！;；,，、:：\"\\" }
            ) return null
            val exact = catalog.singleOrNull { it.alias == alias } ?: return null
            if (exact.kind == LocalDeviceKind.LIGHT && exact.localId.isNotBlank()) {
                return ExactSpokenLightProposal(exact, desired)
            }
            return null
        }
        return null
    }
}
