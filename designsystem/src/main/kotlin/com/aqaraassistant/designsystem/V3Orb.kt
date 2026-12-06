package com.aqaraassistant.designsystem

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * V3 orb, re-rendered as a monochrome dotted sphere.
 *
 * The face (eyes / mouth / waveform / thinking dots) and the AGSL liquid core
 * are gone. The animation math is a port of the `thinking-orbs` web component
 * (https://github.com/Jakubantalik/thinking-orbs, MIT): pure 2D dot geometry
 * on a [Canvas], one colour only — dark dots on a light background, light
 * dots on a dark background, following the system theme.
 *
 * Public API is unchanged from the old orb: [V3OrbMode], [V3OrbExpression]
 * and the [V3Orb] signature/default size (112.dp) are the same, so the voice
 * call surface and the floating assistant keep working with no edits. Two
 * optional parameters were added at the end ([size] was previously hard-coded
 * to 112.dp inside the component; [speed]/[paused] expose the upstream
 * props): existing callers are unaffected.
 *
 * Expression -> thinking-orbs state mapping:
 * - Idle -> breathing (ring), Listening -> listening (wave),
 *   Thinking -> working (orbits), Speaking -> composing (ribbon),
 *   Error -> shaping (morph) drawn in red, Searching -> searching (globe).
 * The remaining upstream states (solving/rubik, connecting/web,
 * weaving/braid) are implemented too, for future use.
 */
enum class V3OrbMode {
    Animated,
    Static,
    HighContrast,
}

enum class V3OrbExpression {
    Idle,
    Listening,
    Thinking,
    Speaking,
    Error,

    /** Search-type thinking: a dotted globe with a scanning meridian. Additive. */
    Searching,
}

@Composable
fun V3Orb(
    modifier: Modifier = Modifier,
    mode: V3OrbMode = V3OrbMode.Static,
    expression: V3OrbExpression = V3OrbExpression.Idle,
    size: Dp = 112.dp,
    speed: Float = 1f,
    paused: Boolean = false,
    /** When set, paints the dotted sphere in this hue (e.g. Mika-style light blue). */
    inkTint: Color? = null,
) {
    val dark = isSystemInDarkTheme()
    val reducedMotion = rememberReducedMotion()
    val sizeDp = size.value
    val resolved = remember(expression, sizeDp) { resolveOrbPreset(expression, sizeDp) }
    val animated = mode == V3OrbMode.Animated && !paused && !reducedMotion

    // One monotonic clock, never reset when the expression changes (upstream
    // keeps a single running clock across states). Pausing freezes it in
    // place instead of blanking the orb.
    var elapsed by remember { mutableFloatStateOf(0f) }
    if (animated) {
        LaunchedEffect(Unit) {
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                elapsed += (now - last) / 1_000_000_000f
                last = now
            }
        }
    }
    // Static / paused / reduced-motion: one deterministic frame at t = 0.6,
    // the same convention as the upstream reduced-motion behaviour.
    val t = if (animated) elapsed * resolved.speed * speed else 0.6f
    val frame = remember(t, resolved, sizeDp) {
        buildOrbFrame(resolved.mode, sizeDp, t, resolved.opts)
    }

    val density = LocalDensity.current.density
    val highContrast = mode == V3OrbMode.HighContrast
    val isError = expression == V3OrbExpression.Error
    val description = when (expression) {
        V3OrbExpression.Idle -> "Thinking…"
        V3OrbExpression.Listening -> "Listening…"
        V3OrbExpression.Thinking -> "Working…"
        V3OrbExpression.Speaking -> "Composing…"
        V3OrbExpression.Error -> "Shaping…"
        V3OrbExpression.Searching -> "Searching…"
    }
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = description },
    ) {
        // Geometry is computed in dp units; scale to pixels when painting.
        for (line in frame.lines) {
            drawLine(
                color = orbInk(line.white, line.a, dark, isError = false, highContrast, inkTint),
                start = Offset(line.x1 * density, line.y1 * density),
                end = Offset(line.x2 * density, line.y2 * density),
                strokeWidth = line.w * density,
            )
        }
        for (dot in frame.dots) {
            drawCircle(
                color = orbInk(dot.white, dot.a, dark, isError, highContrast, inkTint),
                radius = dot.r * density,
                center = Offset(dot.x * density, dot.y * density),
            )
        }
    }
}

/** Android analogue of `prefers-reduced-motion`: animator duration scale off. */
@Composable
private fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
}

/**
 * Ink for one dot/line. `white` is the paper-theme ink value from the
 * geometry (0 = darkest ink); on a dark background it is mirrored so near
 * dots read bright. Error keeps the depth shading but paints it red.
 * HighContrast snaps near dots to full ink and far dots to a faint grey.
 */
private fun orbInk(
    white: Float,
    alpha: Float,
    dark: Boolean,
    isError: Boolean,
    highContrast: Boolean,
    inkTint: Color? = null,
): Color {
    val w = white.coerceIn(0f, 1f)
    if (inkTint != null && !isError && !highContrast) {
        val strength = 1f - w
        val f = 0.35f + 0.65f * strength
        return inkTint.copy(alpha = (alpha * f).coerceIn(0f, 1f))
    }
    if (isError) {
        // Ink strength is theme-independent: near dots carry dark ink on
        // paper (small `white`), so strength = 1 - white on both themes.
        val strength = 1f - w
        val f = 0.35f + 0.65f * strength
        return Color(0xFFEF4444).copy(alpha = (alpha * f).coerceIn(0f, 1f))
    }
    if (highContrast) {
        val strength = 1f - w
        val snapped = if (strength >= 0.5f) 1f else 0.12f
        val grey = if (dark) snapped else 1f - snapped
        return Color(grey, grey, grey, alpha = 1f)
    }
    val brightness = if (dark) 1f - w else w
    val grey = (brightness * 255f).roundToInt().coerceIn(0, 255) / 255f
    return Color(grey, grey, grey, alpha = alpha.coerceIn(0f, 1f))
}

// ---------------------------------------------------------------------------
// Engine (port of thinking-orbs src/engine/*). Geometry is pure math and
// theme-blind; theme is applied only at paint time in orbInk().
// ---------------------------------------------------------------------------

private data class OrbDot(
    val x: Float,
    val y: Float,
    val z: Float,
    val r: Float,
    val white: Float,
    val a: Float = 1f,
)

private data class OrbLine(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val white: Float,
    val a: Float = 1f,
    val w: Float,
)

private data class OrbFrame(
    val dots: List<OrbDot>,
    val lines: List<OrbLine> = emptyList(),
)

private typealias ModeOpts = Map<String, Float>

private fun ModeOpts.f(key: String, default: Float): Float = this[key] ?: default
private fun ModeOpts.i(key: String, default: Int): Int = (this[key] ?: default.toFloat()).toInt()

private enum class OrbState {
    Working, Searching, Solving, Listening, Connecting, Weaving, Composing, Breathing, Shaping,
}

private enum class OrbMode {
    Orbits, Globe, Rubik, Wave, Web, Braid, Ribbon, Ring, Morph,
}

private data class ResolvedOrbPreset(
    val mode: OrbMode,
    val speed: Float,
    val opts: ModeOpts,
)

// --- Shared primitives (src/engine/core.ts) --------------------------------

/** JavaScript Math.round: round half up (NOT Kotlin's banker's roundToInt). */
private fun roundJs(x: Float): Int = floor(x + 0.5f).toInt()

private fun frac(x: Float): Float = x - floor(x)

/** Deterministic pseudo-random in [0, 1). Ported exactly (Double sin). */
private fun hashD(a: Float, b: Float): Float {
    val h = sin(a.toDouble() * 12.9898 + b.toDouble() * 78.233) * 43758.5453
    return (h - floor(h)).toFloat()
}

private fun vnoise(x: Float, y: Float): Float {
    val xi = floor(x).toInt()
    val yi = floor(y).toInt()
    var fx = x - xi
    var fy = y - yi
    fx = fx * fx * (3f - 2f * fx)
    fy = fy * fy * (3f - 2f * fy)
    val a = hashD(xi.toFloat(), yi.toFloat())
    val b = hashD((xi + 1).toFloat(), yi.toFloat())
    val c = hashD(xi.toFloat(), (yi + 1).toFloat())
    val d = hashD((xi + 1).toFloat(), (yi + 1).toFloat())
    return a + (b - a) * fx + (c - a) * fy + (a - b - c + d) * fx * fy
}

private fun fibDir(i: Int, n: Int): Triple<Float, Float, Float> {
    val golden = PI.toFloat() * (3f - sqrt(5f))
    val y = 1f - (2f * (i + 0.5f)) / n
    val rad = sqrt(max(0f, 1f - y * y))
    val a = i * golden
    return Triple(rad * cos(a), y, rad * sin(a))
}

private fun angleDelta(a: Float, b: Float): Float = atan2(sin(a - b), cos(a - b))

private fun radiusScale(size: Float, pow: Float): Float = (size / 300f).pow(pow)

/**
 * Shared yaw/tilt orthographic projector. Returns screen (x, y) plus depth
 * z in [-1, 1] for unit-sphere inputs (or [-R, R] when inputs are pre-scaled
 * by R and scale = 1 — callers divide by R themselves).
 */
private fun makeProj(
    yaw: Float,
    tilt: Float,
    cx: Float,
    cy: Float,
    scale: Float,
): (Float, Float, Float) -> Triple<Float, Float, Float> {
    val st = sin(tilt)
    val ct = cos(tilt)
    val sy = sin(yaw)
    val cyw = cos(yaw)
    return { x, y, z ->
        val x1 = x * cyw + z * sy
        val z1 = -x * sy + z * cyw
        val y1 = y * ct - z1 * st
        val z2 = y * st + z1 * ct
        Triple(cx + x1 * scale, cy - y1 * scale, z2)
    }
}

private fun finalizeFrame(dots: List<OrbDot>, lines: List<OrbLine>, rMin: Float): OrbFrame {
    val visible = dots
        .filter { it.a >= 0.02f }
        .map { if (it.r < rMin) it.copy(r = rMin) else it }
        .sortedBy { it.z }
    return OrbFrame(visible, lines.filter { it.a >= 0.02f })
}

// --- Presets (resolved tables; upstream presets.ts + profiles.ts) -----------

private fun resolveOrbPreset(expression: V3OrbExpression, sizeDp: Float): ResolvedOrbPreset {
    val state = when (expression) {
        V3OrbExpression.Idle -> OrbState.Breathing
        V3OrbExpression.Listening -> OrbState.Listening
        V3OrbExpression.Thinking -> OrbState.Working
        V3OrbExpression.Speaking -> OrbState.Composing
        V3OrbExpression.Error -> OrbState.Shaping
        V3OrbExpression.Searching -> OrbState.Searching
    }
    // The upstream tunings exist for canvas sizes 64 and 20 only; other
    // sizes reuse the nearest preset (split at the 20..64 midpoint).
    return orbPreset(state, sizeDp >= 42f)
}

private fun orbPreset(state: OrbState, big: Boolean): ResolvedOrbPreset = when (state) {
    OrbState.Working -> if (big) ResolvedOrbPreset(
        OrbMode.Orbits, 1.885f, mapOf(
            "orbitN" to 12f, "ghostN" to 40f, "ghostR" to 0.9f, "ghostA" to 0.5f, "particles" to 3f,
            "partR" to 1.2f, "partRDepth" to 1.6f, "rsPow" to 0.6f, "rMin" to 0.3f,
        ),
    ) else ResolvedOrbPreset(
        OrbMode.Orbits, 3.9f, mapOf(
            "orbitN" to 3f, "ghostN" to 10f, "ghostR" to 2.16f, "ghostA" to 0.5f, "particles" to 3f,
            "partR" to 2.88f, "partRDepth" to 3.84f, "rsPow" to 0.6f, "rMin" to 0.3f,
        ),
    )
    OrbState.Searching -> if (big) ResolvedOrbPreset(
        OrbMode.Globe, 2.015f, mapOf(
            "latRings" to 11f, "lonDensity" to 29f, "rBase" to 0.69f, "rDepth" to 1.955f, "rBoost" to 1f,
            "inkFar" to 0.62f, "inkSpan" to 0.54f, "rsPow" to 0.6f, "rMin" to 0.3f,
            "scanMul" to 4.08f, "dimBase" to 0.45f,
        ),
    ) else ResolvedOrbPreset(
        OrbMode.Globe, 2.665f, mapOf(
            "latRings" to 6f, "lonDensity" to 14f, "rBase" to 1.05f, "rDepth" to 2.975f, "rBoost" to 1f,
            "inkFar" to 0.62f, "inkSpan" to 0.54f, "rsPow" to 0.6f, "rMin" to 0.3f,
            "scanMul" to 4.335f, "dimBase" to 0.45f,
        ),
    )
    OrbState.Solving -> if (big) ResolvedOrbPreset(
        OrbMode.Rubik, 1.82f, mapOf(
            "latRings" to 9f, "lonDensity" to 24f, "moveCount" to 14f, "rBase" to 0.63f, "rDepth" to 1.785f,
            "rActive" to 0.315f, "inkFar" to 0.62f, "inkSpan" to 0.54f, "rsPow" to 0.6f, "rMin" to 0.3f,
        ),
    ) else ResolvedOrbPreset(
        OrbMode.Rubik, 1.95f, mapOf(
            "latRings" to 4f, "lonDensity" to 12f, "moveCount" to 14f, "rBase" to 1.14f, "rDepth" to 3.23f,
            "rActive" to 0.57f, "inkFar" to 0.62f, "inkSpan" to 0.54f, "rsPow" to 0.6f, "rMin" to 0.3f,
        ),
    )
    OrbState.Listening -> if (big) ResolvedOrbPreset(
        OrbMode.Wave, 4.388f, mapOf(
            "rings" to 9f, "lonDensity" to 23f, "rBase" to 0.6f, "rDepth" to 1.7f, "rsPow" to 0.6f, "rMin" to 0.3f,
        ),
    ) else ResolvedOrbPreset(
        OrbMode.Wave, 3.998f, mapOf(
            "rings" to 5f, "lonDensity" to 13f, "rBase" to 0.96f, "rDepth" to 2.72f, "rsPow" to 0.6f, "rMin" to 0.3f,
        ),
    )
    OrbState.Connecting -> if (big) ResolvedOrbPreset(
        OrbMode.Web, 3.315f, mapOf(
            "nodeN" to 41f, "thr" to 0.72f, "signals" to 7f, "nodeR" to 1.33f, "nodeRDepth" to 1.71f,
            "lineW" to 0.8f, "rsPow" to 0.6f, "rMin" to 0.3f,
        ),
    ) else ResolvedOrbPreset(
        OrbMode.Web, 6.63f, mapOf(
            "nodeN" to 8f, "thr" to 0.72f, "signals" to 1f, "nodeR" to 2.128f, "nodeRDepth" to 2.736f,
            "lineW" to 0.8f, "rsPow" to 0.6f, "rMin" to 0.3f,
        ),
    )
    OrbState.Weaving -> if (big) ResolvedOrbPreset(
        OrbMode.Braid, 1.625f, mapOf(
            "strandN" to 26f, "turns" to 3f, "ghostN" to 75f, "rBase" to 1.2f, "rDepth" to 1.8f,
            "rsPow" to 0.6f, "rMin" to 0.3f,
        ),
    ) else ResolvedOrbPreset(
        OrbMode.Braid, 2.75f, mapOf(
            "strandN" to 6f, "turns" to 3f, "ghostN" to 17f, "rBase" to 1.632f, "rDepth" to 2.448f,
            "rsPow" to 0.6f, "rMin" to 0.3f,
        ),
    )
    OrbState.Composing -> if (big) ResolvedOrbPreset(
        OrbMode.Ribbon, 2.34f, mapOf(
            "lanes" to 3f, "segs" to 44f, "ghostN" to 38f, "rBase" to 0.935f, "rDepth" to 1.445f,
            "rsPow" to 0.6f, "rMin" to 0.3f, "spin" to 0f, "bandMul" to 3.9f, "wobMul" to 1f,
        ),
    ) else ResolvedOrbPreset(
        OrbMode.Ribbon, 3.12f, mapOf(
            "lanes" to 2f, "segs" to 20f, "ghostN" to 8f, "rBase" to 1.1803f, "rDepth" to 1.8241f,
            "rsPow" to 0.6f, "rMin" to 0.3f, "spin" to 0f, "bandMul" to 4.94f, "wobMul" to 1f,
        ),
    )
    OrbState.Breathing -> if (big) ResolvedOrbPreset(
        OrbMode.Ring, 3.24f, mapOf(
            "lanes" to 3f, "segs" to 44f, "ghostN" to 0f, "faceOn" to 1f, "rBase" to 1.0516f, "rDepth" to 1.6252f,
            "rsPow" to 0.6f, "rMin" to 0.3f, "spin" to 0f, "bandMul" to 3.627f, "wobMul" to 0.368f,
        ),
    ) else ResolvedOrbPreset(
        OrbMode.Ring, 3.78f, mapOf(
            "lanes" to 2f, "segs" to 15f, "ghostN" to 0f, "faceOn" to 1f, "rBase" to 1.7842f, "rDepth" to 2.7574f,
            "rsPow" to 0.6f, "rMin" to 0.3f, "spin" to 0f, "bandMul" to 3.968f, "wobMul" to 0.565f,
        ),
    )
    OrbState.Shaping -> if (big) ResolvedOrbPreset(
        OrbMode.Morph, 2.405f, mapOf(
            "rDot" to 0.008295f, "iconD" to 0.702f, "rMin" to 0.25f, "spread" to 1.45f,
        ),
    ) else ResolvedOrbPreset(
        OrbMode.Morph, 2.08f, mapOf(
            "rDot" to 0.021231f, "iconD" to 0.53f, "rMin" to 0.25f, "spread" to 1.45f,
        ),
    )
}

private fun buildOrbFrame(mode: OrbMode, size: Float, t: Float, o: ModeOpts): OrbFrame = when (mode) {
    OrbMode.Orbits -> frameOrbits(size, t, o)
    OrbMode.Globe -> frameGlobe(size, t, o)
    OrbMode.Rubik -> frameRubik(size, t, o)
    OrbMode.Wave -> frameWave(size, t, o)
    OrbMode.Web -> frameWeb(size, t, o)
    OrbMode.Braid -> frameBraid(size, t, o)
    OrbMode.Ribbon -> frameRibbon(size, t, o)
    OrbMode.Ring -> frameRibbon(size, t, o)
    OrbMode.Morph -> frameMorph(size, t, o)
}

// --- working / orbits (src/engine/orbits.ts) --------------------------------

private fun frameOrbits(size: Float, t: Float, o: ModeOpts): OrbFrame {
    val cx = size / 2f
    val cy = size / 2f
    val r = size / 2f * 0.82f
    val proj = makeProj(t * 0.12f, 0.3f, cx, cy, 1f)
    val rs = radiusScale(size, o.f("rsPow", 0.6f))
    val orbitN = o.i("orbitN", 12)
    val ghostN = o.i("ghostN", 40)
    val ghostR = o.f("ghostR", 0.9f)
    val ghostA = o.f("ghostA", 0.5f)
    val particles = o.i("particles", 3)
    val partR = o.f("partR", 1.2f)
    val partRDepth = o.f("partRDepth", 1.6f)
    val dots = ArrayList<OrbDot>()
    for (orb in 0 until orbitN) {
        val h1 = hashD(orb.toFloat(), 1.7f)
        val h2 = hashD(orb.toFloat(), 5.2f)
        val h3 = hashD(orb.toFloat(), 8.9f)
        val ro = r * (0.45f + 0.52f * h1)
        val th = h1 * 2f * PI.toFloat()
        val phi = acos(2f * h2 - 1f)
        val nx = sin(phi) * cos(th)
        val ny = cos(phi)
        val nz = sin(phi) * sin(th)
        val uLen = max(1e-6f, sqrt(nx * nx + ny * ny))
        val ux = -ny / uLen
        val uy = nx / uLen
        val uz = 0f
        val vx = ny * uz - nz * uy
        val vy = nz * ux - nx * uz
        val vz = nx * uy - ny * ux
        val speed = (0.25f + 0.55f * h3) * (if (h3 > 0.5f) 1f else -1f)
        for (k in 0 until ghostN) {
            val a = (k.toFloat() / ghostN) * 2f * PI.toFloat()
            val px = (ux * cos(a) + vx * sin(a)) * ro
            val py = (uy * cos(a) + vy * sin(a)) * ro
            val pz = (uz * cos(a) + vz * sin(a)) * ro
            val (sx, sy, sz) = proj(px, py, pz)
            val depth = (sz / ro + 1f) / 2f
            dots += OrbDot(sx, sy, sz, ghostR * rs, 0.72f, ghostA * (0.4f + 0.6f * depth))
        }
        for (m in 0 until particles) {
            val a = t * speed + (m.toFloat() / particles) * 2f * PI.toFloat() + h2 * 6f
            val px = (ux * cos(a) + vx * sin(a)) * ro
            val py = (uy * cos(a) + vy * sin(a)) * ro
            val pz = (uz * cos(a) + vz * sin(a)) * ro
            val (sx, sy, sz) = proj(px, py, pz)
            val depth = (sz / ro + 1f) / 2f
            dots += OrbDot(sx, sy, sz, (partR + partRDepth * depth) * rs, 0.3f - 0.22f * depth, 1f)
        }
    }
    return finalizeFrame(dots, emptyList(), o.f("rMin", 0.3f))
}

// --- searching / globe (src/engine/lattice.ts) -------------------------------

private fun frameGlobe(size: Float, t: Float, o: ModeOpts): OrbFrame {
    val cx = size / 2f
    val cy = size / 2f
    val radius = size / 2f * 0.82f
    val spin = 0.5f
    val tilt = 0.4f + 0.06f * sin(t * 0.35f)
    val proj = makeProj(t * spin, tilt, cx, cy, radius)
    val rs = radiusScale(size, o.f("rsPow", 0.6f))
    val latRings = o.i("latRings", 17)
    val lonDensity = o.f("lonDensity", 44f)
    val rBase = o.f("rBase", 0.6f)
    val rDepth = o.f("rDepth", 1.7f)
    val rBoost = o.f("rBoost", 1f)
    val inkFar = o.f("inkFar", 0.62f)
    val inkSpan = o.f("inkSpan", 0.54f)
    val scanMul = o.f("scanMul", 1f)
    val dimBase = o.f("dimBase", 0.45f)
    val scan = t * (spin + (1.7f - spin) * scanMul)
    val dots = ArrayList<OrbDot>()
    for (li in 0..latRings) {
        val lat = -PI.toFloat() / 2f + (li.toFloat() / latRings) * PI.toFloat()
        val cosLat = cos(lat)
        val sinLat = sin(lat)
        val lonCount = max(1, roundJs(abs(cosLat) * lonDensity))
        for (lj in 0 until lonCount) {
            val lon = (lj.toFloat() / lonCount) * 2f * PI.toFloat()
            val (px, py, pz) = proj(cosLat * cos(lon), sinLat, cosLat * sin(lon))
            val depth = (pz + 1f) / 2f
            val d = angleDelta(lon + t * spin, scan)
            val boost = exp(-(d * d) / 0.18f) * max(0f, pz)
            val rad = (rBase + rDepth * depth + rBoost * boost) * rs
            val white = inkFar - inkSpan * depth
            val alpha = dimBase + (1f - dimBase) * min(1f, boost)
            dots += OrbDot(px, py, pz, rad, white, alpha)
        }
    }
    return finalizeFrame(dots, emptyList(), o.f("rMin", 0.3f))
}

// --- solving / rubik (src/engine/lattice.ts) ---------------------------------

private data class RubikMove(val axis: Int, val lo: Float, val hi: Float, val ang: Float)

private fun makeRubikMoves(count: Int): List<RubikMove> = (0 until count).map { i ->
    val axis = min(2, floor(hashD(i.toFloat(), 2.3f) * 3f).toInt())
    val lo = -1f + 0.5f * min(3, floor(hashD(i.toFloat(), 5.9f) * 4f).toInt())
    val dir = if (hashD(i.toFloat(), 7.7f) < 0.5f) 1f else -1f
    RubikMove(axis, lo, lo + 0.5f, dir * PI.toFloat() / 2f)
}

// Deterministic; both shipped presets use 14 moves.
private val rubikMoves: List<RubikMove> = makeRubikMoves(14)

/**
 * Forward-then-palindrome-reverse move cycle. Returns per-move applied
 * amounts and the index of the move currently turning (-1 during rest).
 */
private fun rubikCycle(t: Float, count: Int): Pair<FloatArray, Int> {
    val slotDur = 0.42f
    val rest = 1.2f
    val cyc = 2f * count * slotDur + rest
    val tc = ((t % cyc) + cyc) % cyc
    val amount = FloatArray(count)
    var active = -1
    if (tc < 2f * count * slotDur) {
        val slot = floor(tc / slotDur).toInt()
        val p = (tc - slot * slotDur) / slotDur
        val easedIn = min(1f, p / 0.7f)
        val ep = 1f - (1f - easedIn) * (1f - easedIn) * (1f - easedIn)
        if (slot < count) {
            for (j in 0 until slot) amount[j] = 1f
            amount[slot] = ep
            active = slot
        } else {
            val u = 2 * count - 1 - slot
            for (j in 0 until u) amount[j] = 1f
            amount[u] = 1f - ep
            active = u
        }
    }
    return amount to active
}

private fun applyRubikMoves(
    p: Triple<Float, Float, Float>,
    moves: List<RubikMove>,
    amount: FloatArray,
    active: Int,
): Pair<Triple<Float, Float, Float>, Boolean> {
    var (x, y, z) = p
    var inActive = false
    for (i in moves.indices) {
        val amt = amount[i]
        if (amt <= 0f) continue
        val mv = moves[i]
        val coord = when (mv.axis) {
            0 -> x
            1 -> y
            else -> z
        }
        if (coord < mv.lo || coord >= mv.hi) continue
        if (i == active) inActive = true
        val a = mv.ang * amt
        val ca = cos(a)
        val sa = sin(a)
        when (mv.axis) {
            0 -> {
                val y2 = y * ca - z * sa
                val z2 = y * sa + z * ca
                y = y2
                z = z2
            }
            1 -> {
                val x2 = x * ca + z * sa
                val z2 = -x * sa + z * ca
                x = x2
                z = z2
            }
            else -> {
                val x2 = x * ca - y * sa
                val y2 = x * sa + y * ca
                x = x2
                y = y2
            }
        }
    }
    return Triple(x, y, z) to inActive
}

private fun frameRubik(size: Float, t: Float, o: ModeOpts): OrbFrame {
    val cx = size / 2f
    val cy = size / 2f
    val r = size / 2f * 0.82f
    val proj = makeProj(t * 0.55f, 0.35f + 0.1f * sin(t * 0.9f), cx, cy, r)
    val rs = radiusScale(size, o.f("rsPow", 0.6f))
    val latRings = o.i("latRings", 15)
    val lonDensity = o.f("lonDensity", 40f)
    val rBase = o.f("rBase", 0.6f)
    val rDepth = o.f("rDepth", 1.7f)
    val rActive = o.f("rActive", 0.3f)
    val inkFar = o.f("inkFar", 0.62f)
    val inkSpan = o.f("inkSpan", 0.54f)
    val (amount, active) = rubikCycle(t, o.i("moveCount", 14))
    val dots = ArrayList<OrbDot>()
    for (li in 0..latRings) {
        val lat = -PI.toFloat() / 2f + (li.toFloat() / latRings) * PI.toFloat()
        val cosLat = cos(lat)
        val sinLat = sin(lat)
        val lonCount = max(1, roundJs(abs(cosLat) * lonDensity))
        for (lj in 0 until lonCount) {
            val lon = (lj.toFloat() / lonCount) * 2f * PI.toFloat()
            val base = Triple(cosLat * cos(lon), sinLat, cosLat * sin(lon))
            val (pt, inActive) = applyRubikMoves(base, rubikMoves, amount, active)
            val (px, py, pz) = proj(pt.first, pt.second, pt.third)
            val depth = (pz + 1f) / 2f
            val rad = (rBase + rDepth * depth + (if (inActive) rActive else 0f)) * rs
            val white = inkFar - inkSpan * depth - (if (inActive) 0.14f else 0f)
            dots += OrbDot(px, py, pz, rad, white, 1f)
        }
    }
    return finalizeFrame(dots, emptyList(), o.f("rMin", 0.3f))
}

// --- listening / wave (src/engine/lattice.ts) --------------------------------

private fun frameWave(size: Float, t: Float, o: ModeOpts): OrbFrame {
    val cx = size / 2f
    val cy = size / 2f
    val r = size / 2f * 0.874f
    val proj = makeProj(t * 0.18f, 0.38f, cx, cy, 1f)
    val rs = radiusScale(size, o.f("rsPow", 0.6f))
    val rings = o.i("rings", 15)
    val lonDensity = o.f("lonDensity", 40f)
    val rBase = o.f("rBase", 0.6f)
    val rDepth = o.f("rDepth", 1.7f)
    val dots = ArrayList<OrbDot>()
    for (ri in 0..rings) {
        val lat = -PI.toFloat() / 2f + (ri.toFloat() / rings) * PI.toFloat()
        val cosLat = cos(lat)
        val sinLat = sin(lat)
        val lonCount = max(1, roundJs(abs(cosLat) * lonDensity))
        val w = 0.62f * sin(t * 2.1f - ri.toFloat() * 0.52f) +
            0.38f * sin(t * 1.27f + ri.toFloat() * 0.83f)
        val rr = r * (0.88f + 0.105f * w)
        val crest = max(0f, w)
        for (lj in 0 until lonCount) {
            val lon = (lj.toFloat() / lonCount) * 2f * PI.toFloat()
            val (px, py, pz) = proj(cosLat * cos(lon) * rr, sinLat * rr, cosLat * sin(lon) * rr)
            val depth = (pz / r + 1f) / 2f
            val rad = (rBase + rDepth * depth) * (1f + 0.4f * crest) * rs
            val white = 0.66f - 0.56f * depth - 0.1f * crest
            dots += OrbDot(px, py, pz, rad, white, 1f)
        }
    }
    return finalizeFrame(dots, emptyList(), o.f("rMin", 0.3f))
}

// --- connecting / web (src/engine/web.ts) — the only mode with lines --------

private fun frameWeb(size: Float, t: Float, o: ModeOpts): OrbFrame {
    val cx = size / 2f
    val cy = size / 2f
    val r = size / 2f * 0.8f
    val proj = makeProj(t * 0.12f, 0.32f, cx, cy, r)
    val rs = radiusScale(size, o.f("rsPow", 0.6f))
    val nodeN = o.i("nodeN", 30)
    val thr = o.f("thr", 0.72f)
    val signals = o.i("signals", 5)
    val nodeR = o.f("nodeR", 1.4f)
    val nodeRDepth = o.f("nodeRDepth", 1.8f)
    val lineW = o.f("lineW", 0.8f)
    val nodes = Array(nodeN) { i ->
        val d = fibDir(i, nodeN)
        var x = d.first + 0.3f * (vnoise(i * 0.31f + 9f, t * 0.24f) - 0.5f) * 2f
        var y = d.second + 0.3f * (vnoise(i * 0.53f + 27f, t * 0.21f) - 0.5f) * 2f
        var z = d.third + 0.3f * (vnoise(i * 0.77f + 55f, t * 0.27f) - 0.5f) * 2f
        val l = sqrt(x * x + y * y + z * z)
        Triple(x / l, y / l, z / l)
    }
    val projected = Array(nodeN) { i -> proj(nodes[i].first, nodes[i].second, nodes[i].third) }
    val lines = ArrayList<OrbLine>()
    for (i in 0 until nodeN) {
        for (j in i + 1 until nodeN) {
            val dx = nodes[i].first - nodes[j].first
            val dy = nodes[i].second - nodes[j].second
            val dz = nodes[i].third - nodes[j].third
            val dist = sqrt(dx * dx + dy * dy + dz * dz)
            if (dist >= thr) continue
            val depth = ((projected[i].third + projected[j].third) / 2f + 1f) / 2f
            lines += OrbLine(
                projected[i].first, projected[i].second,
                projected[j].first, projected[j].second,
                0.42f, (1f - dist / thr) * (0.3f + 0.55f * depth), max(0.6f, lineW * rs),
            )
        }
    }
    val dots = ArrayList<OrbDot>()
    for (i in 0 until nodeN) {
        val (px, py, pz) = projected[i]
        val depth = (pz + 1f) / 2f
        val pulse = 1f + 0.25f * sin(t * 1.4f + i.toFloat() * 2.7f)
        dots += OrbDot(px, py, pz, (nodeR + nodeRDepth * depth) * pulse * rs, 0.55f - 0.45f * depth, 1f)
    }
    for (s in 0 until signals) {
        val seg = floor(t * 0.55f + s.toFloat() * 7.31f)
        val a = floor(hashD(seg, s.toFloat() * 3.1f + 1.7f) * nodeN).toInt()
        val b = floor(hashD(seg, s.toFloat() * 5.7f + 4.2f) * nodeN).toInt()
        if (a == b) continue
        val f = frac(t * 0.55f + s.toFloat() * 7.31f)
        var x = nodes[a].first + (nodes[b].first - nodes[a].first) * f
        var y = nodes[a].second + (nodes[b].second - nodes[a].second) * f
        var z = nodes[a].third + (nodes[b].third - nodes[a].third) * f
        val l = sqrt(x * x + y * y + z * z)
        x /= l
        y /= l
        z /= l
        val (px, py, pz) = proj(x, y, z)
        val depth = (pz + 1f) / 2f
        dots += OrbDot(px, py, pz, (nodeR * 1.5f + nodeRDepth * depth) * rs, 0.05f, 0.5f + 0.5f * depth)
    }
    return finalizeFrame(dots, lines, o.f("rMin", 0.3f))
}

// --- weaving / braid (src/engine/braid.ts) -----------------------------------

private fun frameBraid(size: Float, t: Float, o: ModeOpts): OrbFrame {
    val cx = size / 2f
    val cy = size / 2f
    val r = size / 2f * 0.76f
    val proj = makeProj(t * 0.4f, 0.3f, cx, cy, 1f)
    val rs = radiusScale(size, o.f("rsPow", 0.6f))
    val strandN = o.i("strandN", 52)
    val turns = o.f("turns", 3f)
    val ghostN = o.i("ghostN", 150)
    val rBase = o.f("rBase", 1.2f)
    val rDepth = o.f("rDepth", 1.8f)
    val dots = ArrayList<OrbDot>()
    for (i in 0 until ghostN) {
        val d = fibDir(i, ghostN)
        val (px, py, pz) = proj(d.first * r, d.second * r, d.third * r)
        val depth = (pz / r + 1f) / 2f
        dots += OrbDot(px, py, pz, 0.8f * rs, 0.78f, 0.1f + 0.22f * depth)
    }
    for (s in 0..2) {
        val phase = (s / 3f) * 2f * PI.toFloat()
        for (i in 0 until strandN) {
            val u = (frac(i.toFloat() / strandN + t * 0.045f) * 2f - 1f) * 0.96f
            val surf = sqrt(max(0f, 1f - u * u))
            val endFade = min(1f, (1f - abs(u)) / 0.1f)
            val a = u * PI.toFloat() * turns + phase
            val weave = 1f + 0.075f * sin(u * PI.toFloat() * turns * 2f + phase * 2f + t * 0.8f)
            val rr = surf * r * weave
            val (px, py, pz) = proj(cos(a) * rr, u * r * weave, sin(a) * rr)
            val depth = (pz / r + 1f) / 2f
            dots += OrbDot(
                px, py, pz,
                (rBase + rDepth * depth) * rs,
                0.55f - 0.45f * depth,
                endFade * (0.45f + 0.55f * depth),
            )
        }
    }
    return finalizeFrame(dots, emptyList(), o.f("rMin", 0.3f))
}

// --- composing / ribbon + breathing / ring (src/engine/ribbon.ts) ------------
// One painter; `faceOn` (from the ring profile) makes the band read as a true
// circle and turns the wobble into a radial swell/pinch.

private fun frameRibbon(size: Float, t: Float, o: ModeOpts): OrbFrame {
    val cx = size / 2f
    val cy = size / 2f
    val r = size / 2f * 0.78f
    val spin = o.f("spin", 1f)
    val camTilt = 0.3f
    val proj = makeProj(t * 0.1f * spin, camTilt, cx, cy, 1f)
    val rs = radiusScale(size, o.f("rsPow", 0.6f))
    val faceOn = (o["faceOn"] ?: 0f) != 0f
    val ghostN = o.i("ghostN", 150)
    val rBase = o.f("rBase", 1.1f)
    val rDepth = o.f("rDepth", 1.7f)
    val wobMul = o.f("wobMul", 1f)
    val bandMul = o.f("bandMul", 1f)
    val dots = ArrayList<OrbDot>()
    for (i in 0 until ghostN) {
        val d = fibDir(i, ghostN)
        val (px, py, pz) = proj(d.first * r, d.second * r, d.third * r)
        val depth = (pz / r + 1f) / 2f
        dots += OrbDot(px, py, pz, 0.8f * rs, 0.78f, 0.1f + 0.22f * depth)
    }
    val ya = t * 0.24f * spin
    val ta = if (faceOn) -camTilt else 0.55f + 0.3f * sin(t * 0.18f) * spin
    val ux = cos(ya)
    val uy = 0f
    val uz = sin(ya)
    val vx = -uz * sin(ta)
    val vy = cos(ta)
    val vz = ux * sin(ta)
    val nx = uy * vz - uz * vy
    val ny = uz * vx - ux * vz
    val nz = ux * vy - uy * vx
    val wobAmp = 0.23f * wobMul
    val baseR = if (faceOn) r / (1f + 0.85f * wobAmp) else r
    val lanes = max(1, roundJs(o.f("lanes", 5f) * bandMul))
    val segs = o.i("segs", 88)
    for (lane in 0 until lanes) {
        val laneOff = (lane.toFloat() - (lanes - 1) / 2f) * 0.075f
        val edge = abs(lane.toFloat() - (lanes - 1) / 2f) / max(1f, (lanes - 1) / 2f)
        for (k in 0 until segs) {
            val a = (k.toFloat() / segs) * 2f * PI.toFloat()
            val wob = (0.16f * sin(a * 3f - t * 1.7f + lane.toFloat() * 0.22f) +
                0.07f * sin(a * 5f + t * 1.1f)) * wobMul
            val radial: Float
            val off: Float
            if (!faceOn) {
                radial = 1f
                off = laneOff + wob
            } else {
                radial = 1f + wob
                off = laneOff
            }
            var px0 = ux * cos(a) + vx * sin(a) + nx * off
            var py0 = uy * cos(a) + vy * sin(a) + ny * off
            var pz0 = uz * cos(a) + vz * sin(a) + nz * off
            val l = sqrt(px0 * px0 + py0 * py0 + pz0 * pz0)
            val rr = baseR * radial
            px0 = px0 / l * rr
            py0 = py0 / l * rr
            pz0 = pz0 / l * rr
            val (px, py, pz) = proj(px0, py0, pz0)
            val depth = (pz / r + 1f) / 2f
            val rad = (rBase + rDepth * depth) * (1f - 0.25f * edge) * rs
            val white = 0.52f - 0.44f * depth + 0.18f * edge
            val alpha = 0.4f + 0.6f * depth
            dots += OrbDot(px, py, pz, rad, white, alpha)
        }
    }
    return finalizeFrame(dots, emptyList(), o.f("rMin", 0.3f))
}

// --- shaping / morph (src/engine/morph.ts) -----------------------------------
// Dotted outline cycling circle -> triangle -> square (hold 1.4 s, smoothstep
// morph 0.9 s), dots always evenly respaced by arc length. No 3D.

private fun morphPolyPoint(verts: List<Pair<Float, Float>>, f: Float): Pair<Float, Float> {
    val n = verts.size
    val cum = FloatArray(n + 1)
    for (i in 0 until n) {
        val (x1, y1) = verts[i]
        val (x2, y2) = verts[(i + 1) % n]
        cum[i + 1] = cum[i] + sqrt((x2 - x1) * (x2 - x1) + (y2 - y1) * (y2 - y1))
    }
    val total = cum[n]
    val target = f * total
    var segIdx = 0
    while (segIdx < n - 1 && cum[segIdx + 1] < target) segIdx++
    val segStart = cum[segIdx]
    val segLen = cum[segIdx + 1] - segStart
    val g = if (segLen > 0f) (target - segStart) / segLen else 0f
    val (x1, y1) = verts[segIdx]
    val (x2, y2) = verts[(segIdx + 1) % n]
    return Pair(x1 + (x2 - x1) * g, y1 + (y2 - y1) * g)
}

private fun morphShapePoint(shape: Int, f: Float): Pair<Float, Float> = when (shape) {
    0 -> {
        val a = -PI.toFloat() / 2f + f * 2f * PI.toFloat()
        Pair(cos(a) * 0.24f, sin(a) * 0.24f)
    }
    1 -> morphPolyPoint(
        listOf(Pair(0f, -0.26f), Pair(0.24f, 0.16f), Pair(-0.24f, 0.16f)), f,
    )
    else -> morphPolyPoint(
        listOf(
            Pair(0f, -0.2f), Pair(0.2f, -0.2f), Pair(0.2f, 0.2f),
            Pair(-0.2f, 0.2f), Pair(-0.2f, -0.2f),
        ),
        f,
    )
}

private fun frameMorph(size: Float, t: Float, o: ModeOpts): OrbFrame {
    val hold = 1.4f
    val morph = 0.9f
    val seg = 2.3f
    val samples = 160
    val spread = o.f("spread", 1.45f)
    val iconD = o.f("iconD", 1f)
    val rDot = o.f("rDot", 0.021f)
    val tc = ((t % (seg * 3f)) + seg * 3f) % (seg * 3f)
    val k = floor(tc / seg).toInt()
    val local = tc - k * seg
    val m = if (local > hold) {
        val x = ((local - hold) / morph).coerceIn(0f, 1f)
        x * x * (3f - 2f * x)
    } else {
        0f
    }
    val pts = Array(samples) { i ->
        val f = i.toFloat() / samples
        val (ax, ay) = morphShapePoint(k, f)
        val (bx, by) = morphShapePoint((k + 1) % 3, f)
        Pair((ax + (bx - ax) * m) * spread, (ay + (by - ay) * m) * spread)
    }
    val cum = FloatArray(samples + 1)
    for (i in 0 until samples) {
        val (x1, y1) = pts[i]
        val (x2, y2) = pts[(i + 1) % samples]
        cum[i + 1] = cum[i] + sqrt((x2 - x1) * (x2 - x1) + (y2 - y1) * (y2 - y1))
    }
    val total = cum[samples]
    val n = max(6, roundJs(34f * iconD))
    val re = rDot * 1.35f * spread
    val pulse = 1f + 0.02f * sin(local * 3.1f)
    val dots = ArrayList<OrbDot>()
    for (j in 0 until n) {
        val target = j.toFloat() * total / n
        var segIdx = 0
        while (segIdx < samples - 1 && cum[segIdx + 1] < target) segIdx++
        val segStart = cum[segIdx]
        val segLen = cum[segIdx + 1] - segStart
        val g = if (segLen > 0f) (target - segStart) / segLen else 0f
        val (x1, y1) = pts[segIdx]
        val (x2, y2) = pts[(segIdx + 1) % samples]
        val x = x1 + (x2 - x1) * g
        val y = y1 + (y2 - y1) * g
        dots += OrbDot(
            size / 2f + x * size * pulse,
            size / 2f + y * size * pulse,
            0f,
            max(0.35f, re * size),
            0.1f,
            1f,
        )
    }
    return finalizeFrame(dots, emptyList(), o.f("rMin", 0.25f))
}
