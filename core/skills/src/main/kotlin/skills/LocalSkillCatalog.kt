package skills

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

/** A bounded, session-only registry: no raw Markdown, resources, permissions, or execution. */
class LocalSkillCatalog private constructor(private val listings: List<LocalSkillEntry>) {
    constructor() : this(emptyList())
    val entries: List<LocalSkillEntry> get() = listings.toList()

    fun importMarkdown(stream: InputStream): LocalSkillImportResult {
        val bytes = ByteArray(SkillImport.MAX_DOCUMENT_BYTES + 1)
        var size = 0
        while (size < bytes.size) {
            val count = stream.read(bytes, size, bytes.size - size)
            if (count < 0) break
            if (count == 0 || count > bytes.size - size) return LocalSkillImportResult.Invalid
            size += count
        }
        if (size == bytes.size) return LocalSkillImportResult.Invalid
        val skill = try {
            SkillImport.parse(Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, 0, size)).toString())
        } catch (_: CharacterCodingException) {
            return LocalSkillImportResult.Invalid
        } catch (_: InvalidSkill) {
            return LocalSkillImportResult.Invalid
        }
        val found = listings.firstOrNull { it.id == skill.id && it.version == skill.version }
        if (found != null) {
            return if (found.hasFingerprint(skill.fingerprint)) LocalSkillImportResult.Duplicate
                else LocalSkillImportResult.Conflict
        }
        if (listings.size == 16) return LocalSkillImportResult.Full
        return LocalSkillImportResult.Added(LocalSkillCatalog(listings +
            LocalSkillEntry(skill.id, skill.version, skill.fingerprint)))
    }
}

class LocalSkillEntry internal constructor(val id: String, val version: String, private val fingerprint: String) {
    internal fun hasFingerprint(expected: String) = fingerprint == expected
}

sealed interface LocalSkillImportResult {
    data class Added(val catalog: LocalSkillCatalog) : LocalSkillImportResult
    data object Duplicate : LocalSkillImportResult
    data object Conflict : LocalSkillImportResult
    data object Full : LocalSkillImportResult
    data object Invalid : LocalSkillImportResult
}
