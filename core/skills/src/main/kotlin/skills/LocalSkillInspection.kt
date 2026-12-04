package skills

import host.ToolDescriptor
import host.ToolId
import host.ToolProvider
import host.ToolResult

/** The only Android-invocable skill here is bundled and can only count the in-memory catalog. */
object LocalSkillInspection {
    private val readCount = ToolId("local-skills", "catalog.count")
    private val bundled = SkillImport.parse(
        "---\nname: local-catalog-inspection\nversion: 1.0.0\ndescription: Count local entries\n---\n",
    )

    suspend fun countEntries(catalog: LocalSkillCatalog, confirmed: Boolean): Int? {
        if (!confirmed) return null
        var count: Int? = null
        val provider = object : ToolProvider {
            override suspend fun discover(): List<ToolDescriptor> = emptyList()
            override suspend fun invoke(id: ToolId, argumentsJson: String): ToolResult {
                if (id != readCount || argumentsJson != "{}" || count != null) {
                    return ToolResult.Failure("denied", "Unsupported local invocation")
                }
                count = catalog.entries.size
                return ToolResult.Success("{}")
            }
        }
        val runtime = SkillRuntime(
            provider = provider,
            installations = listOf(InstalledSkill(
                bundled.id, bundled.version, bundled.fingerprint, enabled = true,
                steps = listOf(SkillStep(readCount, "{}")),
            )),
            tools = listOf(SkillToolPolicy(readCount, ToolEffect.READ_ONLY) { it.isEmpty() }),
            audit = {},
            permitted = { it.tool == readCount && it.argumentsJson == "{}" && it.stepIndex == 0 },
        )
        return if (runtime.execute(bundled) == SkillOutcome.COMPLETE) count else null
    }
}
