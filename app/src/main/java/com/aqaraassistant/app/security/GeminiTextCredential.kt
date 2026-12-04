package com.aqaraassistant.app.security

/** Stored as a single encrypted provider record. Never part of a Compose view state. */
internal class GeminiTextCredential private constructor(val model: String, val key: String) {
    fun encode(): String = "$model\n$key"
    override fun toString() = "GeminiTextCredential(redacted)"

    companion object {
        private val safeModel = Regex("gemini-[a-z0-9][a-z0-9.-]{0,79}")
        private val safeKey = Regex("[A-Za-z0-9_-]{1,256}")
        fun create(model: String, key: String): GeminiTextCredential? {
            val normalizedModel = model.trim()
            val normalizedKey = key.trim()
            return if (safeModel.matches(normalizedModel) && safeKey.matches(normalizedKey))
                GeminiTextCredential(normalizedModel, normalizedKey) else null
        }

        fun decode(record: String): GeminiTextCredential? {
            if (record.length > 350 || record.count { it == '\n' } != 1) return null
            return create(record.substringBefore('\n'), record.substringAfter('\n'))
        }
    }
}
