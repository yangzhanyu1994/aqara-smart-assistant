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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.unit.dp

enum class V3OrbMode {
    Animated, Static, HighContrast,
}

/**
 * Decorative orb only. The parent should expose any meaningful AI status as text.
 * Use Static for reduced motion, power saving or unsupported rendering; use HighContrast
 * when stronger contrast is needed. Motion defaults off until the caller opts in.
 */
@Composable
fun V3Orb(
    modifier: Modifier = Modifier,
    mode: V3OrbMode = V3OrbMode.Static,
) {
    val shader = remember(mode) {
        if (mode == V3OrbMode.Animated && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(V3_ORB_AGSL) }.getOrNull()
        } else {
            null
        }
    }
    val shaderBrush = remember(shader) { shader?.let { ShaderBrush(it) } }
    val phase = remember(shader) { mutableFloatStateOf(0f) }

    if (shaderBrush != null) {
        LaunchedEffect(shader) {
            val start = withFrameNanos { it }
            while (true) {
                phase.floatValue = withFrameNanos { frame ->
                    val elapsed = (frame - start) % 8_000_000_000L
                    (elapsed.toDouble() / 8_000_000_000.0 * 6.283185307).toFloat()
                }
            }
        }
    }

    Canvas(modifier = modifier.size(112.dp)) {
        val radius = size.minDimension / 2f
        if (radius <= 0f) return@Canvas

        when {
            shader != null && shaderBrush != null -> {
                shader.setFloatUniform("resolution", size.width, size.height)
                shader.setFloatUniform("phase", phase.floatValue)
                drawCircle(shaderBrush, radius = radius)
            }
            mode == V3OrbMode.HighContrast -> {
                drawCircle(Color.White, radius = radius)
                drawCircle(Color(0xFF174C78), radius = radius * 0.88f)
            }
            else -> drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFE0F8FF), Color(0xFF5597EE), Color(0xFF42357E)),
                    center = center - androidx.compose.ui.geometry.Offset(radius * 0.30f, radius * 0.32f),
                    radius = radius * 1.30f,
                ),
                radius = radius,
            )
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
