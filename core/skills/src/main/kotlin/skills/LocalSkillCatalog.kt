package skills

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.security.MessageDigest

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
        val text = try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, 0, size)).toString()
        } catch (_: CharacterCodingException) {
            return LocalSkillImportResult.Invalid
        }
        val entry = try {
            val skill = SkillImport.parse(text)
            LocalSkillEntry(skill.id, skill.version, skill.fingerprint)
        } catch (_: InvalidSkill) {
            val id = UnversionedSkillPreview.nameOf(text) ?: return LocalSkillImportResult.Invalid
            // No InstalledSkill, ImportedSkill, description or source identity is produced.
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(bytes, 0, size)
            val fingerprint = digest.digest().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
            LocalSkillEntry(id, null, fingerprint)
        }
        val found = listings.firstOrNull { it.id == entry.id && it.version == entry.version }
        if (found != null) {
            return if (found.sameDocument(entry)) LocalSkillImportResult.Duplicate
                else LocalSkillImportResult.Conflict
        }
        if (listings.size == 16) return LocalSkillImportResult.Full
        return LocalSkillImportResult.Added(LocalSkillCatalog(listings + entry))
    }
}

class LocalSkillEntry internal constructor(val id: String, val version: String?, private val fingerprint: String) {
    internal fun sameDocument(other: LocalSkillEntry) = fingerprint == other.fingerprint
}

sealed interface LocalSkillImportResult {
    data class Added(val catalog: LocalSkillCatalog) : LocalSkillImportResult
    data object Duplicate : LocalSkillImportResult
    data object Conflict : LocalSkillImportResult
    data object Full : LocalSkillImportResult
    data object Invalid : LocalSkillImportResult
}
