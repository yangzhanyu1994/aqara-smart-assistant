package com.aqaraassistant.app.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aqaraassistant.app.storage.MemoryGraphTriple
import com.aqaraassistant.designsystem.LocalV3Glass
import com.aqaraassistant.designsystem.V3Glass
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private fun categoryColor(category: String): Color = when {
    category.contains("灯光") -> Color(0xFFF59E0B)
    category.contains("作息") -> Color(0xFF38BDF8)
    category.contains("场景") -> Color(0xFFA855F7)
    category.contains("房间") -> Color(0xFF22C55E)
    else -> Color(0xFFEC4899)
}

/**
 * Interactive Visual Knowledge Graph + CRUD editor for personal preferences & memory triples.
 */
@Composable
internal fun MemoryGraphSection(
    triples: List<MemoryGraphTriple>,
    onAddTriple: (subject: String, relation: String, target: String, category: String, detail: String) -> Unit,
    onUpdateTriple: (id: String, subject: String, relation: String, target: String, category: String, detail: String) -> Unit,
    onDeleteTriple: (String) -> Unit,
    onClearAll: () -> Unit,
) {
    val palette = LocalV3Glass.current
    var editingTriple by remember { mutableStateOf<MemoryGraphTriple?>(null) }
    var addingNew by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Visual Knowledge Graph Canvas
        Box(
            Modifier.fillMaxWidth().height(210.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(palette.cardFill)
                .border(V3Glass.BorderWidth, palette.cardBorder, RoundedCornerShape(18.dp))
                .padding(10.dp),
        ) {
            if (triples.isEmpty()) {
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("✦ 记忆知识图谱已就绪", color = palette.onGlass, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "AI 会在对话中自动记住偏好，你也可以点下方手动添加节点",
                        color = palette.secondaryText,
                        fontSize = 12.sp,
                    )
                }
            } else {
                val visible = triples.take(10)
                val labelColorInt = if (palette.isDark) android.graphics.Color.WHITE else android.graphics.Color.rgb(26, 34, 43)
                val edgeColorInt = if (palette.isDark) android.graphics.Color.argb(190, 197, 233, 244) else android.graphics.Color.argb(200, 58, 71, 84)
                Canvas(Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val rx = size.width * 0.36f
                    val ry = size.height * 0.36f
                    val textPaint = android.graphics.Paint().apply {
                        isAntiAlias = true
                        color = labelColorInt
                        textSize = 26f
                        textAlign = android.graphics.Paint.Align.CENTER
                    }
                    val relPaint = android.graphics.Paint().apply {
                        isAntiAlias = true
                        color = edgeColorInt
                        textSize = 20f
                        textAlign = android.graphics.Paint.Align.CENTER
                    }

                    visible.forEachIndexed { idx, triple ->
                        val angle = (2.0 * PI * idx / visible.size) - PI / 2.0
                        val nodePos = Offset(
                            center.x + (rx * cos(angle)).toFloat(),
                            center.y + (ry * sin(angle)).toFloat(),
                        )
                        val nodeColor = categoryColor(triple.category)
                        drawLine(
                            color = nodeColor.copy(alpha = 0.55f),
                            start = center,
                            end = nodePos,
                            strokeWidth = 3f,
                            cap = StrokeCap.Round,
                        )
                        // Relation midpoint label
                        val mid = Offset((center.x + nodePos.x) / 2f, (center.y + nodePos.y) / 2f - 4f)
                        drawContext.canvas.nativeCanvas.drawText(
                            triple.relation.take(6),
                            mid.x,
                            mid.y,
                            relPaint,
                        )
                        // Outer glow + satellite node
                        drawCircle(color = nodeColor.copy(alpha = 0.25f), radius = 22f, center = nodePos)
                        drawCircle(color = nodeColor, radius = 12f, center = nodePos)
                        drawContext.canvas.nativeCanvas.drawText(
                            triple.target.take(8),
                            nodePos.x,
                            nodePos.y + 34f,
                            textPaint,
                        )
                    }

                    // Center user hub node
                    drawCircle(color = Color(0x4438BDF8), radius = 34f, center = center)
                    drawCircle(color = Color(0xFF2563EB), radius = 22f, center = center)
                    drawContext.canvas.nativeCanvas.drawText("我", center.x, center.y + 9f, textPaint.apply {
                        color = android.graphics.Color.WHITE
                        textSize = 28f
                    })
                }
            }
        }

        // Action row: Add Memory + Clear All
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.chipSelectedFill)
                    .clickable(role = Role.Button) { addingNew = true }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("+ 新增记忆节点", color = palette.chipSelectedText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            if (triples.isNotEmpty()) {
                Box(
                    Modifier.clip(RoundedCornerShape(14.dp))
                        .background(palette.chipFill)
                        .clickable(role = Role.Button, onClick = onClearAll)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("清空", color = Color(0xFFEF4444), fontSize = 13.sp)
                }
            }
        }

        // Editable list of triples
        for (triple in triples.take(15)) {
            val dotColor = categoryColor(triple.category)
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.cardFill)
                    .border(V3Glass.BorderWidth, palette.cardBorder, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(dotColor))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(triple.displayLine(), color = palette.onGlass, fontSize = 13.sp, lineHeight = 18.sp)
                    Text("分类：${triple.category}", color = palette.secondaryText, fontSize = 11.sp)
                }
                Text(
                    "编辑",
                    color = if (palette.isDark) Color(0xFF7DD3FC) else Color(0xFF2563EB),
                    fontSize = 12.sp,
                    modifier = Modifier.clickable(role = Role.Button) { editingTriple = triple }.padding(4.dp),
                )
                Text(
                    "删除",
                    color = Color(0xFFEF4444),
                    fontSize = 12.sp,
                    modifier = Modifier.clickable(role = Role.Button) { onDeleteTriple(triple.id) }.padding(4.dp),
                )
            }
        }
    }

    if (addingNew || editingTriple != null) {
        val current = editingTriple
        var subject by remember(current) { mutableStateOf(current?.subject ?: "用户") }
        var relation by remember(current) { mutableStateOf(current?.relation ?: "偏好") }
        var target by remember(current) { mutableStateOf(current?.target ?: "") }
        var category by remember(current) { mutableStateOf(current?.category ?: "灯光") }
        var detail by remember(current) { mutableStateOf(current?.detail ?: "") }
        AlertDialog(
            onDismissRequest = { addingNew = false; editingTriple = null },
            title = { Text(if (current == null) "新增偏好记忆" else "编辑偏好记忆") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = subject,
                        onValueChange = { subject = it },
                        label = { Text("主体（如：用户、客厅、主卧）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = relation,
                        onValueChange = { relation = it },
                        label = { Text("关系（如：偏好色温、起床时间）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = target,
                        onValueChange = { target = it },
                        label = { Text("目标值（如：暖光3000K、08:00）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("分类（灯光 / 作息 / 场景 / 房间 / 偏好）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = detail,
                        onValueChange = { detail = it },
                        label = { Text("补充说明（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = target.isNotBlank(),
                    onClick = {
                        if (current == null) {
                            onAddTriple(subject, relation, target, category, detail)
                        } else {
                            onUpdateTriple(current.id, subject, relation, target, category, detail)
                        }
                        addingNew = false
                        editingTriple = null
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { addingNew = false; editingTriple = null }) { Text("取消") }
            },
        )
    }
}
