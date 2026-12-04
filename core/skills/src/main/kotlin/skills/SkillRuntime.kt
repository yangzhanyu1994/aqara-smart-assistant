package skills

import host.ToolId
import host.ToolProvider
import host.ToolResult
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.CancellationException

enum class ToolEffect { READ_ONLY, STATE_CHANGE }
private val namespacePattern = Regex("[a-z][a-z0-9_-]{0,63}")
private val toolNamePattern = Regex("[a-z][a-z0-9_.-]{0,95}")
private val jsonNumberPattern = Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")
private val fingerprintPattern = Regex("[a-f0-9]{64}")

/** Trusted app catalog only. The validator must constrain targets and value ranges, not just types. */
class SkillToolPolicy(
    val id: ToolId,
    val effect: ToolEffect,
    internal val accepts: (JsonObject) -> Boolean,
) {
    init {
        require(namespacePattern.matches(id.serverId) && toolNamePattern.matches(id.name))
    }
}

/** App-owned declarative fixed plan. No interpolation, output chaining, branching or shell. */
data class SkillStep(val tool: ToolId, val argumentsJson: String)

class InstalledSkill(
    val id: String,
    val version: String,
    val fingerprint: String,
    val enabled: Boolean = false,
    steps: List<SkillStep> = emptyList(),
) {
    internal val steps: List<SkillStep>
    init {
        require(id.length <= 64 && skillIdPattern.matches(id))
        require(versionPattern.matches(version) && fingerprintPattern.matches(fingerprint))
        require(steps.size <= 8)
        this.steps = steps.toList()
    }
}

data class ApprovalRequest(
    val skillId: String,
    val version: String,
    val stepIndex: Int,
    val tool: ToolId,
    val argumentsJson: String,
)

enum class SkillOutcome { COMPLETE, DENIED, TOOL_FAILED }
enum class AuditStatus { DENIED, DISPATCHING, SUCCEEDED, TOOL_FAILED, CANCELLED_UNKNOWN }

data class SkillAudit(
    val skillId: String,
    val version: String,
    val stepIndex: Int?,
    val tool: ToolId?,
    val status: AuditStatus,
)

/**
 * All constructor callbacks, providers and registries belong to the trusted application.
 * No I/O is performed except via these callbacks. Callers must not automatically retry
 * cancelled or failed actions: a previous invocation might already have changed state.
 */
class SkillRuntime(
    private val provider: ToolProvider,
    installations: Collection<InstalledSkill>,
    tools: Collection<SkillToolPolicy>,
    private val audit: (SkillAudit) -> Unit,
    private val permitted: suspend (ApprovalRequest) -> Boolean = { false },
    private val approveChange: suspend (ApprovalRequest) -> Boolean = { false },
) {
    private val installations = installations.associateBy { it.id }.also {
        require(it.size == installations.size)
    }
    private val tools = tools.associateBy { it.id }.also { require(it.size == tools.size) }

    suspend fun execute(skill: ImportedSkill): SkillOutcome {
        currentCoroutineContext().ensureActive()
        val installed = installations[skill.id]
        if (installed == null || !installed.enabled || installed.version != skill.version ||
            installed.fingerprint != skill.fingerprint || installed.steps.isEmpty()
        ) return deny(skill)
        // Validate the entire plan before its first dispatch.
        val plan = installed.steps.mapIndexed { index, step ->
            val tool = tools[step.tool] ?: return deny(skill, index, step.tool)
            val args = normalize(step.argumentsJson) ?: return deny(skill, index, step.tool)
            if (!tool.accepts(args)) return deny(skill, index, step.tool)
            ApprovalRequest(skill.id, skill.version, index, tool.id, args.toString()) to tool.effect
        }
        for ((request, effect) in plan) {
            currentCoroutineContext().ensureActive()
            if (!permitted(request)) return deny(skill, request.stepIndex, request.tool)
            currentCoroutineContext().ensureActive()
            if (effect == ToolEffect.STATE_CHANGE && !approveChange(request)) {
                return deny(skill, request.stepIndex, request.tool)
            }
            currentCoroutineContext().ensureActive()
            val event = SkillAudit(skill.id, skill.version, request.stepIndex, request.tool, AuditStatus.DISPATCHING)
            audit(event)
            currentCoroutineContext().ensureActive()
            val status = try {
                val result = provider.invoke(request.tool, request.argumentsJson)
                currentCoroutineContext().ensureActive()
                if (result is ToolResult.Success) AuditStatus.SUCCEEDED else AuditStatus.TOOL_FAILED
            } catch (cancelled: CancellationException) {
                try {
                    audit(event.copy(status = AuditStatus.CANCELLED_UNKNOWN))
                } catch (auditFailure: Exception) {
                    if (auditFailure !== cancelled) cancelled.addSuppressed(auditFailure)
                }
                throw cancelled
            } catch (_: Exception) {
                AuditStatus.TOOL_FAILED
            }
            audit(event.copy(status = status))
            if (status != AuditStatus.SUCCEEDED) return SkillOutcome.TOOL_FAILED
        }
        return SkillOutcome.COMPLETE
    }

    private fun deny(skill: ImportedSkill, index: Int? = null, tool: ToolId? = null): SkillOutcome {
        audit(SkillAudit(skill.id, skill.version, index, tool, AuditStatus.DENIED))
        return SkillOutcome.DENIED
    }

    private fun normalize(raw: String): JsonObject? {
        if (raw.length > 4096 || raw.toByteArray(Charsets.UTF_8).size > 4096 ||
            !Charsets.UTF_8.newEncoder().canEncode(raw)
        ) return null
        // Disallow deep parser inputs before decoding; count grouping only outside quoted strings.
        var level = 0
        var quoted = false
        var escape = false
        for (c in raw) {
            if (quoted) {
                if (escape) escape = false
                else if (c == '\\') escape = true
                else if (c == '"') quoted = false
            } else when (c) {
                '"' -> quoted = true
                '{' -> if (++level > 1) return null
                '}' -> if (--level < 0) return null
                '[', ']' -> return null
            }
        }
        val obj = try {
            Json.parseToJsonElement(raw) as? JsonObject ?: return null
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (obj.size > 16 || obj.any { (key, value) ->
                key.length > 64 || !namespacePattern.matches(key) || value !is JsonPrimitive ||
                    !Charsets.UTF_8.newEncoder().canEncode(value.content) ||
                    (!value.isString && value.content !in setOf("true", "false", "null") &&
                        !jsonNumberPattern.matches(value.content))
            }
        ) return null
        return obj
    }
}
