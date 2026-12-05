package com.aqaraassistant.app.storage

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.UUID

data class MemoryGraphTriple(
    val id: String = UUID.randomUUID().toString(),
    val subject: String,
    val relation: String,
    val target: String,
    val category: String = "偏好",
    val detail: String = "",
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    fun displayLine(): String {
        val base = "$subject —[$relation]→ $target"
        return if (detail.isNotBlank()) "$base（$detail）" else base
    }
}

/**
 * Local Personal Memory & Preference Knowledge Graph store (inspired by Mika Personal Memory 2.0).
 * Stores entity-relation-target triples for user habits, lighting preferences, schedules, and rooms.
 */
class MemoryGraphStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun triples(): List<MemoryGraphTriple> {
        val raw = prefs.getString(KEY_TRIPLES, null) ?: return emptyList()
        return try {
            val arr = Json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
            arr.mapNotNull { decodeTriple(it as? JsonObject ?: return@mapNotNull null) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun upsertTriple(
        subject: String,
        relation: String,
        target: String,
        category: String = "偏好",
        detail: String = "",
    ): List<MemoryGraphTriple> {
        val s = subject.trim().ifBlank { "用户" }.take(32)
        val r = relation.trim().ifBlank { "偏好" }.take(24)
        val t = target.trim().take(64)
        if (t.isEmpty()) return triples()
        val entry = MemoryGraphTriple(
            subject = s,
            relation = r,
            target = t,
            category = category.trim().ifBlank { "偏好" }.take(16),
            detail = detail.trim().take(80),
            updatedAtMs = System.currentTimeMillis(),
        )
        val filtered = triples().filterNot {
            it.subject.equals(s, true) && it.relation.equals(r, true) && it.target.equals(t, true)
        }
        val updated = (listOf(entry) + filtered).take(MAX_TRIPLES)
        saveTriples(updated)
        return updated
    }

    fun query(keyword: String): List<MemoryGraphTriple> {
        val q = keyword.trim()
        val all = triples()
        if (q.isEmpty()) return all.take(20)
        return all.filter {
            it.subject.contains(q, true) ||
                it.relation.contains(q, true) ||
                it.target.contains(q, true) ||
                it.category.contains(q, true) ||
                it.detail.contains(q, true)
        }.take(20)
    }

    fun deleteTriple(id: String): List<MemoryGraphTriple> {
        val updated = triples().filterNot { it.id == id }
        saveTriples(updated)
        return updated
    }

    fun updateTriple(
        id: String,
        subject: String,
        relation: String,
        target: String,
        category: String,
        detail: String,
    ): List<MemoryGraphTriple> {
        val s = subject.trim().ifBlank { "用户" }.take(32)
        val r = relation.trim().ifBlank { "偏好" }.take(24)
        val t = target.trim().take(64)
        if (t.isEmpty()) return triples()
        val updated = triples().map { item ->
            if (item.id == id) {
                item.copy(
                    subject = s,
                    relation = r,
                    target = t,
                    category = category.trim().ifBlank { "偏好" }.take(16),
                    detail = detail.trim().take(80),
                    updatedAtMs = System.currentTimeMillis(),
                )
            } else item
        }
        saveTriples(updated)
        return updated
    }

    fun clearAll(): List<MemoryGraphTriple> {
        prefs.edit().remove(KEY_TRIPLES).apply()
        return emptyList()
    }

    fun promptSummary(): String {
        val list = triples().take(25)
        if (list.isEmpty()) return ""
        return list.joinToString("；") { it.displayLine() }
    }

    private fun saveTriples(list: List<MemoryGraphTriple>) {
        val encoded = buildJsonArray { list.forEach { add(encodeTriple(it)) } }.toString()
        prefs.edit().putString(KEY_TRIPLES, encoded).apply()
    }

    private fun encodeTriple(t: MemoryGraphTriple): JsonObject = buildJsonObject {
        put("id", t.id)
        put("subject", t.subject)
        put("relation", t.relation)
        put("target", t.target)
        put("category", t.category)
        put("detail", t.detail)
        put("updatedAtMs", t.updatedAtMs)
    }

    private fun decodeTriple(obj: JsonObject): MemoryGraphTriple? {
        val target = (obj["target"] as? JsonPrimitive)?.content?.trim().orEmpty()
        if (target.isEmpty()) return null
        return MemoryGraphTriple(
            id = (obj["id"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            subject = (obj["subject"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: "用户",
            relation = (obj["relation"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: "偏好",
            target = target,
            category = (obj["category"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: "偏好",
            detail = (obj["detail"] as? JsonPrimitive)?.content.orEmpty(),
            updatedAtMs = (obj["updatedAtMs"] as? JsonPrimitive)?.longOrNull ?: 0L,
        )
    }

    private companion object {
        const val PREFS_NAME = "aqara_memory_graph"
        const val KEY_TRIPLES = "memory_graph_triples_v1"
        const val MAX_TRIPLES = 120
    }
}
