package com.aqaraassistant.designsystem

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class V3OrbMode {
    Animated, Static, HighContrast,
}

/** Distinct animated expression states for Voice Call & Floating Digital Assistant. */
enum class V3OrbExpression {
    Idle,
    Listening,
    Thinking,
    Speaking,
    Error,
}

/**
 * State-aware animated AI Orb with AGSL liquid shader + expressive dynamic face/rings
 * (Idle / Listening / Thinking / Speaking / Error).
 */
@Composable
fun V3Orb(
    modifier: Modifier = Modifier,
    mode: V3OrbMode = V3OrbMode.Static,
    expression: V3OrbExpression = V3OrbExpression.Idle,
) {
    val shader = remember(mode) {
        if (mode == V3OrbMode.Animated && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(V3_ORB_AGSL) }.getOrNull()
        } else {
            null
        }
    }
    val shaderBrush = remember(shader) { shader?.let { ShaderBrush(it) } }
    val phase = remember(mode) { mutableFloatStateOf(0f) }

    if (mode == V3OrbMode.Animated) {
        val periodNanos = when (expression) {
            V3OrbExpression.Idle -> 8_000_000_000L
            V3OrbExpression.Listening -> 3_200_000_000L
            V3OrbExpression.Thinking -> 1_800_000_000L
            V3OrbExpression.Speaking -> 2_400_000_000L
            V3OrbExpression.Error -> 4_000_000_000L
        }
        LaunchedEffect(mode, periodNanos) {
            val start = withFrameNanos { it }
            while (true) {
                phase.floatValue = withFrameNanos { frame ->
                    val elapsed = (frame - start) % periodNanos
                    (elapsed.toDouble() / periodNanos.toDouble() * 2.0 * PI).toFloat()
                }
            }
        }
    }

    Canvas(modifier = modifier.size(112.dp)) {
        val radius = size.minDimension / 2f
        if (radius <= 0f) return@Canvas
        val t = phase.floatValue
        val pulse = 1f + when (expression) {
            V3OrbExpression.Idle -> 0.02f * sin(t)
            V3OrbExpression.Listening -> 0.055f * sin(t * 2f)
            V3OrbExpression.Thinking -> 0.04f * sin(t * 3f)
            V3OrbExpression.Speaking -> 0.07f * abs(sin(t * 3f))
            V3OrbExpression.Error -> 0.03f * sin(t * 2f)
        }
        val orbRadius = radius * 0.84f * pulse

        // Outer state aura rings
        val ringColor = when (expression) {
            V3OrbExpression.Idle -> Color(0x555597EE)
            V3OrbExpression.Listening -> Color(0x8834D399)
            V3OrbExpression.Thinking -> Color(0x99A855F7)
            V3OrbExpression.Speaking -> Color(0x9938BDF8)
            V3OrbExpression.Error -> Color(0x99EF4444)
        }
        if (mode == V3OrbMode.Animated) {
            val waveProgress = ((t / (2f * PI.toFloat())) % 1f + 1f) % 1f
            val ringRadius = orbRadius + (radius - orbRadius) * waveProgress
            drawCircle(
                color = ringColor.copy(alpha = (1f - waveProgress) * 0.7f),
                radius = ringRadius,
                style = Stroke(width = radius * 0.045f),
            )
            if (expression == V3OrbExpression.Thinking) {
                // Orbiting glowing THINK particles
                repeat(3) { i ->
                    val a = t * 1.6f + i * (2f * PI.toFloat() / 3f)
                    val dotPos = Offset(
                        center.x + cos(a) * radius * 0.92f,
                        center.y + sin(a) * radius * 0.92f,
                    )
                    drawCircle(
                        color = Color(0xFFE9D5FF),
                        radius = radius * (0.045f + 0.015f * sin(t * 2f + i)),
                        center = dotPos,
                    )
                }
            }
        }

        // Core glowing sphere (AGSL shader or gradient fallback)
        when {
            shader != null && shaderBrush != null -> {
                shader.setFloatUniform("resolution", size.width, size.height)
                shader.setFloatUniform("phase", t)
                drawCircle(shaderBrush, radius = orbRadius)
            }
            mode == V3OrbMode.HighContrast -> {
                drawCircle(Color.White, radius = orbRadius)
                drawCircle(Color(0xFF174C78), radius = orbRadius * 0.88f)
            }
            else -> {
                val colors = when (expression) {
                    V3OrbExpression.Thinking -> listOf(Color(0xFFF3E8FF), Color(0xFF9333EA), Color(0xFF312E81))
                    V3OrbExpression.Listening -> listOf(Color(0xFFD1FAE5), Color(0xFF10B981), Color(0xFF1D4ED8))
                    V3OrbExpression.Speaking -> listOf(Color(0xFFFEF3C7), Color(0xFF38BDF8), Color(0xFF3B82F6))
                    V3OrbExpression.Error -> listOf(Color(0xFFFEE2E2), Color(0xFFEF4444), Color(0xFF7F1D1D))
                    V3OrbExpression.Idle -> listOf(Color(0xFFE0F8FF), Color(0xFF5597EE), Color(0xFF42357E))
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = colors,
                        center = center - Offset(orbRadius * 0.28f, orbRadius * 0.30f),
                        radius = orbRadius * 1.30f,
                    ),
                    radius = orbRadius,
                )
            }
        }

        // Expressive minimalist eyes & voice/thinking motion overlay
        val eyeOffsetX = orbRadius * 0.27f
        val eyeY = center.y - orbRadius * 0.08f
        val glanceX = when (expression) {
            V3OrbExpression.Thinking -> sin(t * 1.5f) * orbRadius * 0.14f
            V3OrbExpression.Listening -> sin(t) * orbRadius * 0.04f
            else -> 0f
        }
        val glanceY = when (expression) {
            V3OrbExpression.Thinking -> -orbRadius * 0.08f + cos(t * 1.5f) * orbRadius * 0.04f
            else -> 0f
        }
        val blink = expression == V3OrbExpression.Idle && sin(t * 0.5f) > 0.96f
        val eyeW = orbRadius * 0.14f
        val eyeH = when {
            blink -> orbRadius * 0.03f
            expression == V3OrbExpression.Listening -> orbRadius * 0.24f
            expression == V3OrbExpression.Thinking -> orbRadius * 0.17f
            expression == V3OrbExpression.Speaking -> orbRadius * 0.19f
            expression == V3OrbExpression.Error -> orbRadius * 0.06f
            else -> orbRadius * 0.18f
        }
        val eyeColor = Color.White.copy(alpha = 0.94f)
        for (sign in listOf(-1f, 1f)) {
            val left = center.x + sign * eyeOffsetX + glanceX - eyeW / 2f
            val top = eyeY + glanceY - eyeH / 2f
            drawRoundRect(
                color = eyeColor,
                topLeft = Offset(left, top),
                size = Size(eyeW, eyeH),
                cornerRadius = CornerRadius(eyeW / 2f, eyeW / 2f),
            )
        }

        // Dynamic mouth / waveform / thinking dots below eyes
        when (expression) {
            V3OrbExpression.Thinking -> {
                val baseY = center.y + orbRadius * 0.26f
                for (i in -1..1) {
                    val bounce = sin(t * 3f + i * 0.9f) * orbRadius * 0.05f
                    drawCircle(
                        color = eyeColor,
                        radius = orbRadius * 0.045f,
                        center = Offset(center.x + i * orbRadius * 0.15f, baseY + bounce),
                    )
                }
            }
            V3OrbExpression.Speaking -> {
                val baseY = center.y + orbRadius * 0.26f
                for (i in -2..2) {
                    val barH = orbRadius * (0.06f + 0.12f * abs(sin(t * 4f + i * 0.7f)))
                    val barW = orbRadius * 0.055f
                    drawRoundRect(
                        color = eyeColor,
                        topLeft = Offset(center.x + i * orbRadius * 0.11f - barW / 2f, baseY - barH / 2f),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                    )
                }
            }
            V3OrbExpression.Listening -> {
                val baseY = center.y + orbRadius * 0.26f
                val w = orbRadius * (0.18f + 0.08f * abs(sin(t * 2.5f)))
                val h = orbRadius * 0.055f
                drawRoundRect(
                    color = Color(0xFFA7F3D0),
                    topLeft = Offset(center.x - w / 2f, baseY - h / 2f),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(h / 2f, h / 2f),
                )
            }
            else -> Unit
        }
    }
}

private const val V3_ORB_AGSL = """
    uniform float2 resolution;
    uniform float phase;

    half4 main(float2 coord) {
        float2 p = (2.0 * coord - resolution) / min(resolution.x, resolution.y);
        float wave = 0.5 + 0.5 * sin(5.0 * p.x + 3.0 * p.y + phase
            + 1.3 * sin(4.0 * p.y - phase));
        float2 shift = 0.18 * float2(cos(phase), sin(phase));
        float light = 1.0 - smoothstep(0.0, 1.35, length(p + float2(0.25, 0.33) + shift));
        float3 base = mix(float3(0.25, 0.18, 0.49), float3(0.26, 0.63, 0.93), wave);
        float3 rgb = mix(base, float3(0.81, 0.95, 1.0), light * 0.82);
        return half4(half3(rgb), 1.0);
    }
"""
