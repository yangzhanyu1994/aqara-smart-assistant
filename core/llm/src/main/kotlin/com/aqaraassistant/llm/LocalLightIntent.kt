package com.aqaraassistant.llm

import java.text.Normalizer
import java.util.concurrent.atomic.AtomicReference
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

enum class LocalLightPower { ON, OFF }
enum class LocalDeviceKind { LIGHT, OTHER }

/** A trusted, local catalog entry. Never include this object in model inputs or logs. */
class LocalDeviceTarget(
    val localId: String,
    val alias: String,
    val kind: LocalDeviceKind,
) {
    override fun toString() = "LocalDeviceTarget(redacted)"
}

/**
 * One explicitly enabled turn, scoped to a separately captured, exact alias typed by the user.
 * The host creates/disposes this gate on turn change and closes it if the feature is disabled.
 * The catalog and typed alias stay local; the remote schema is static.
 */
class LocalLightIntentGate(
    enabled: Boolean,
    typedAlias: String?,
    catalog: List<LocalDeviceTarget>,
) : AutoCloseable {
    private val expected = if (enabled && typedAlias != null && canonicalAlias(typedAlias)) {
        catalog.filter { it.alias == typedAlias }.singleOrNull()
            ?.takeIf { it.kind == LocalDeviceKind.LIGHT && it.localId.isNotBlank() }
    } else null

    private val pending = AtomicReference<Any>(if (expected == null) Closed else Open)

    /** Untrusted raw model arguments, before parsing into a map (which would lose duplicates). */
    fun propose(toolName: String, rawArguments: String): LocalLightProposal? {
        if (toolName != TOOL_NAME || pending.get() !== Open) return null
        val target = expected ?: return null
        val args = strictArguments(rawArguments) ?: return null
        if ((args["alias"] as JsonPrimitive).content != target.alias) return null
        val power = when ((args["action"] as JsonPrimitive).content) {
            "on" -> LocalLightPower.ON
            "off" -> LocalLightPower.OFF
            else -> return null
        }
        val proposal = LocalLightProposal(target, power)
        return proposal.takeIf { pending.compareAndSet(Open, it) }
    }

    /** Only a trusted local UI confirmation callback may call this, never a model/tool route. */
    fun confirm(
        proposal: LocalLightProposal,
        displayedTarget: LocalDeviceTarget,
        displayedPower: LocalLightPower,
    ): ApprovedLocalLightAction? {
        if (proposal.target !== displayedTarget || proposal.power != displayedPower) return null
        if (!pending.compareAndSet(proposal, Closed)) return null
        return ApprovedLocalLightAction(proposal.target, proposal.power)
    }

    /** Permanently discard this turn's unconfirmed proposal. */
    override fun close() { pending.set(Closed) }

    private object Open
    private object Closed

    companion object {
        const val TOOL_NAME = "suggest_light_power"
        private const val MAX_ALIAS = 64
        private const val MAX_ARGUMENTS = 256

        // Only the fixed two string fields, in either order. Escapes, duplicate keys,
        // non-JSON whitespace and alternative spellings are deliberately not accepted.
        private const val ws = """[ \t\r\n]*"""
        private const val aliasPair = """"alias"$ws:$ws"([^"\\]{1,64})""""
        private const val actionPair = """"action"$ws:$ws"(on|off)""""
        private val argumentsPattern =
            Regex("""$ws\{$ws(?:$aliasPair$ws,$ws$actionPair|$actionPair$ws,$ws$aliasPair)$ws\}$ws""")

        private val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"alias":{"type":"string","minLength":1,"maxLength":64},"action":{"type":"string","enum":["on","off"]}},"required":["alias","action"],"additionalProperties":false}"""
        ) as JsonObject

        fun tools(enabled: Boolean): List<LlmToolDefinition> = if (enabled) listOf(
            LlmToolDefinition(TOOL_NAME, "Suggest on or off for an exact device alias typed by the user. Requires local confirmation.", schema)
        ) else emptyList()

        fun strictArguments(rawArguments: String): JsonObject? {
            if (rawArguments.length > MAX_ARGUMENTS) return null
            val match = argumentsPattern.matchEntire(rawArguments) ?: return null
            val alias = match.groups[1]?.value ?: match.groups[4]?.value ?: return null
            val action = match.groups[2]?.value ?: match.groups[3]?.value ?: return null
            if (!canonicalAlias(alias)) return null
            return JsonObject(mapOf("alias" to JsonPrimitive(alias), "action" to JsonPrimitive(action)))
        }

        private fun canonicalAlias(alias: String): Boolean =
            alias.length in 1..MAX_ALIAS && alias == alias.trim() &&
                Normalizer.isNormalized(alias, Normalizer.Form.NFC) &&
                alias.codePoints().noneMatch {
                    it == '"'.code || it == '\\'.code || Character.isISOControl(it) ||
                        Character.getType(it) in forbiddenCategories
                }

        private val forbiddenCategories = setOf(
            Character.FORMAT.toInt(), Character.SURROGATE.toInt(),
            Character.LINE_SEPARATOR.toInt(), Character.PARAGRAPH_SEPARATOR.toInt(),
        )
    }
}

class LocalLightProposal internal constructor(
    val target: LocalDeviceTarget,
    val power: LocalLightPower,
) {
    override fun toString() = "LocalLightProposal(redacted)"
}

/** Local receipt, not a transport command. Consume once, and revalidate in the device controller. */
class ApprovedLocalLightAction internal constructor(
    target: LocalDeviceTarget,
    power: LocalLightPower,
) {
    private val approved = AtomicReference(ConfirmedLocalLightAction(target, power))

    fun consume(): ConfirmedLocalLightAction? = approved.getAndSet(null)

    override fun toString() = "ApprovedLocalLightAction(redacted)"
}

class ConfirmedLocalLightAction internal constructor(
    val target: LocalDeviceTarget,
    val power: LocalLightPower,
) {
    override fun toString() = "ConfirmedLocalLightAction(redacted)"
}
