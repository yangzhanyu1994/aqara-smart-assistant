package com.aqaraassistant.agent

/**
 * 真实 MCP 设备目录中的可验证设备条目。
 */
data class CatalogDeviceDescriptor(
    val deviceId: String,
    val name: String,
    val roomName: String? = null,
    val category: String? = null,
)

/**
 * 视觉模型从图片或屏幕内容中识别出的设备线索。
 */
data class VisualDeviceHint(
    val label: String,
    val roomHint: String? = null,
    val categoryHint: String? = null,
)

/**
 * 视觉识别结果与真实 MCP 设备目录的映射结果。
 * 绝不基于照片外观虚构不存在的设备 ID，也不在映射存在歧义时放行控制。
 */
sealed interface VisualMatchResult {
    data class Unique(val device: CatalogDeviceDescriptor) : VisualMatchResult
    data class Ambiguous(val candidates: List<CatalogDeviceDescriptor>, val reason: String) : VisualMatchResult
    data class NotFound(val reason: String) : VisualMatchResult
}

/**
 * 将视觉识别出的设备描述严格绑定到 Aqara MCP 设备目录。
 */
object VisualDeviceMatcher {
    fun matchFromCatalog(
        hint: VisualDeviceHint,
        catalog: List<CatalogDeviceDescriptor>,
    ): VisualMatchResult {
        val normalizedLabel = hint.label.trim().lowercase()
        if (normalizedLabel.isEmpty() || catalog.isEmpty()) {
            return VisualMatchResult.NotFound("设备目录为空或视觉识别标签缺失，无法映射真实设备")
        }

        val normalizedRoom = hint.roomHint?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val normalizedCategory = hint.categoryHint?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

        val scopedCatalog = if (normalizedRoom != null) {
            val roomMatches = catalog.filter { dev ->
                val room = dev.roomName?.lowercase().orEmpty()
                val name = dev.name.lowercase()
                room.contains(normalizedRoom) || normalizedRoom.contains(room).and(room.isNotEmpty()) ||
                    name.contains(normalizedRoom)
            }
            if (roomMatches.isEmpty()) {
                return VisualMatchResult.NotFound("未在指定房间「${hint.roomHint}」找到匹配设备")
            }
            roomMatches
        } else {
            catalog
        }

        val scored = scopedCatalog.mapNotNull { device ->
            val score = scoreDevice(device, normalizedLabel, normalizedRoom, normalizedCategory)
            if (score > 0) device to score else null
        }.sortedByDescending { it.second }

        if (scored.isEmpty()) {
            return VisualMatchResult.NotFound("未在 MCP 设备目录中找到与「${hint.label}」匹配的设备")
        }

        val topScore = scored.first().second
        val topCandidates = scored.filter { it.second == topScore }.map { it.first }
        if (topCandidates.size > 1) {
            return VisualMatchResult.Ambiguous(
                candidates = topCandidates,
                reason = "发现多个同名或相似设备（${topCandidates.joinToString("、") { it.name }}），需用户确认具体设备",
            )
        }

        // 若未给出房间且未精确命中设备名，且目录中同类别设备超过 1 台，则视为存在歧义
        val winner = topCandidates.single()
        val winnerNameLower = winner.name.lowercase()
        val exactOrNameContained = winnerNameLower == normalizedLabel ||
            winnerNameLower.contains(normalizedLabel) ||
            normalizedLabel.contains(winnerNameLower)
        if (!exactOrNameContained && scored.size > 1) {
            return VisualMatchResult.Ambiguous(
                candidates = scored.map { it.first },
                reason = "仅凭视觉类别匹配存在多个候选设备，禁止直接控制",
            )
        }

        return VisualMatchResult.Unique(winner)
    }

    private fun scoreDevice(
        device: CatalogDeviceDescriptor,
        normalizedLabel: String,
        normalizedRoom: String?,
        normalizedCategory: String?,
    ): Int {
        var score = 0
        val nameLower = device.name.lowercase()
        val roomLower = device.roomName?.lowercase().orEmpty()
        val catLower = device.category?.lowercase().orEmpty()

        if (nameLower == normalizedLabel) {
            score += 10
        } else if (nameLower.contains(normalizedLabel) || normalizedLabel.contains(nameLower)) {
            score += 6
        }

        if (normalizedRoom != null && (roomLower == normalizedRoom || roomLower.contains(normalizedRoom))) {
            score += 4
        }

        if (normalizedCategory != null && catLower.isNotEmpty() &&
            (catLower == normalizedCategory || catLower.contains(normalizedCategory) || normalizedCategory.contains(catLower))
        ) {
            score += 3
        } else if (catLower.isNotEmpty() && normalizedLabel.contains(catLower)) {
            score += 2
        }

        return score
    }
}
