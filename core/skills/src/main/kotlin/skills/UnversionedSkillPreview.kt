package skills

/**
 * Preview-only subset for unversioned documents like Aqara's public SKILL.md.
 * This is not a YAML parser or a path into the executable installation registry.
 */
internal object UnversionedSkillPreview {
    private const val MAX_HEADER_CHARS = 4608
    private const val MAX_HEADER_LINES = 16
    private const val MAX_DESCRIPTION_CHARS = 4096
    private val unsafePlainStarts = setOf('!', '&', '*', '[', ']', '{', '}', '>', '|', '\'', '@', '`', '#', '%', '?', ':')

    fun nameOf(document: String): String? {
        val lines = document.lineSequence().take(MAX_HEADER_LINES + 2).toList()
        if (lines.firstOrNull() != "---") return null
        val close = lines.drop(1).indexOf("---") + 1
        if (close !in 3..MAX_HEADER_LINES || lines.take(close).sumOf { it.length + 1 } > MAX_HEADER_CHARS) return null
        var id: String? = null
        var description = false
        var line = 1
        while (line < close) {
            val text = lines[line]
            when {
                text.startsWith("name: ") -> {
                    if (id != null) return null
                    val candidate = text.removePrefix("name: ")
                    if (candidate.length > 64 || !skillIdPattern.matches(candidate)) return null
                    id = candidate
                }
                text.startsWith("description: ") -> {
                    if (description) return null
                    val first = text.removePrefix("description: ")
                    if (first.startsWith('"')) {
                        val quoted = StringBuilder(first)
                        while (!hasClosingQuote(quoted)) {
                            if (++line >= close) return null
                            quoted.append('\n').append(lines[line])
                            if (quoted.length > MAX_DESCRIPTION_CHARS + 2) return null
                        }
                        if (!validQuote(quoted)) return null
                    } else {
                        if (first.isBlank() || first.length > MAX_DESCRIPTION_CHARS || first != first.trim() ||
                            first.first() in unsafePlainStarts || ':' in first || '#' in first ||
                            first.any { it.isISOControl() }) return null
                    }
                    description = true
                }
                else -> return null // Do not accept tags, merges, aliases, executable metadata, or extra fields.
            }
            line++
        }
        return id.takeIf { description }
    }

    private fun hasClosingQuote(value: CharSequence): Boolean {
        var escaped = false
        for (i in 1 until value.length) {
            val char = value[i]
            if (escaped) escaped = false
            else if (char == '\\') escaped = true
            else if (char == '"') return true
        }
        return false
    }

    private fun validQuote(value: CharSequence): Boolean {
        if (value.length !in 3..(MAX_DESCRIPTION_CHARS + 2)) return false
        var escaped = false
        var content = false
        for (i in 1 until value.length) {
            val char = value[i]
            if (escaped) {
                if (char != '"' && char != '\\') return false
                escaped = false
                content = true
            } else if (char == '\\') escaped = true
            else if (char == '"') return i == value.lastIndex && content
            else if (char.isISOControl() && char != '\n') return false
            else if (!char.isWhitespace()) content = true
        }
        return false
    }
}
