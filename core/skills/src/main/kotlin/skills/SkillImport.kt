package skills

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

internal val skillIdPattern = Regex("[a-z][a-z0-9]*(?:-[a-z0-9]+)*")
internal val versionPattern = Regex("(?:0|[1-9][0-9]{0,8})(?:\\.(?:0|[1-9][0-9]{0,8})){2}")

class ImportedSkill internal constructor(
    val id: String,
    val version: String,
    val description: String,
    val fingerprint: String,
    val markdown: String,
    private val resources: Map<String, String>,
) {
    val resourcePaths: Set<String> get() = resources.keys.toSet()
    fun readResource(relativePath: String): String? = resources[relativePath]
}

class InvalidSkill internal constructor(message: String) : IllegalArgumentException(message)

/** Imports inert text from an already bounded, trusted reader; performs no IO or extraction. */
object SkillImport {
    const val MAX_DOCUMENT_BYTES = 32 * 1024
    const val MAX_RESOURCE_BYTES = 16 * 1024
    const val MAX_TOTAL_BYTES = 96 * 1024
    const val MAX_RESOURCES = 16
    private val resourcePath = Regex("resources/(?:[a-z0-9][a-z0-9_-]{0,47}/){0,3}[a-z0-9][a-z0-9_-]{0,47}\\.(?:md|txt)")

    fun parse(skillMarkdown: String, textResources: Map<String, String> = emptyMap()): ImportedSkill {
        val documentBytes = bytes(skillMarkdown, MAX_DOCUMENT_BYTES)
        checked(textResources.size <= MAX_RESOURCES, "Too many resources")
        var size = documentBytes.size
        val resources = sortedMapOf<String, String>()
        val hash = MessageDigest.getInstance("SHA-256")
        frame(hash, documentBytes)
        for ((path, content) in textResources.toSortedMap()) {
            checked(path.length <= 220 && resourcePath.matches(path), "Unsupported resource path")
            val encoded = bytes(content, MAX_RESOURCE_BYTES)
            size += encoded.size
            checked(size <= MAX_TOTAL_BYTES, "Bundle too large")
            frame(hash, path.toByteArray(StandardCharsets.UTF_8))
            frame(hash, encoded)
            resources[path] = content
        }
        val lines = skillMarkdown.replace("\r\n", "\n").split('\n')
        checked(lines.size >= 5 && lines.first() == "---", "Missing front matter")
        val end = lines.indexOfFirstAfterOpen()
        checked(end == 4, "Expected name, version and description only")
        val fields = mutableMapOf<String, String>()
        for (line in lines.subList(1, end)) {
            val split = line.indexOf(": ")
            checked(split > 0, "Invalid front matter")
            val key = line.substring(0, split)
            val value = line.substring(split + 2)
            checked(key in setOf("name", "version", "description") && key !in fields, "Unsupported metadata")
            checked(value.isNotBlank() && value == value.trim() && '\t' !in value, "Invalid metadata value")
            fields[key] = value
        }
        val id = fields.getValue("name")
        val version = fields.getValue("version")
        val description = fields.getValue("description")
        checked(id.length <= 64 && skillIdPattern.matches(id), "Invalid name")
        checked(versionPattern.matches(version), "Invalid version")
        checked(description.length <= 256, "Description too long")
        return ImportedSkill(id, version, description, hash.digest().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') },
            lines.drop(end + 1).joinToString("\n"), resources.toMap())
    }

    private fun List<String>.indexOfFirstAfterOpen(): Int =
        indices.drop(1).firstOrNull { this[it] == "---" } ?: -1

    private fun bytes(value: String, max: Int): ByteArray {
        checked(value.length <= max, "Text file too large")
        checked(value.none { it.isISOControl() && it !in "\r\n\t" }, "Invalid text")
        checked(StandardCharsets.UTF_8.newEncoder().canEncode(value), "Invalid Unicode")
        return value.toByteArray(StandardCharsets.UTF_8).also {
            checked(it.size <= max, "Text file too large")
        }
    }

    private fun frame(hash: MessageDigest, bytes: ByteArray) {
        repeat(4) { n -> hash.update((bytes.size ushr (24 - 8 * n)).toByte()) }
        hash.update(bytes)
    }

    private fun checked(condition: Boolean, reason: String) {
        if (!condition) throw InvalidSkill(reason)
    }
}
