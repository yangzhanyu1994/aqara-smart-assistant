package com.aqaraassistant.app

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider

/**
 * Mika-style Floating Digital Assistant Overlay (ACTION_ASSIST / VOICE_COMMAND / VOICE_ASSIST).
 * Appears as a translucent frosted-glass floating sheet over ANY app on the phone,
 * immediately says "我在" via Doubao TTS, shows the 5-state animated V3Orb, and listens for commands!
 */
class AssistActivity : ComponentActivity() {
    private lateinit var model: V3LocalHomeModel

    override fun onResume() {
        super.onResume()
        model.setForeground(true)
    }

    override fun onPause() {
        model.stopHomeVoiceBar()
        model.setForeground(false)
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        model = ViewModelProvider(this)[V3LocalHomeModel::class.java]
        model.setForeground(true)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val active by model.homeBarActive.collectAsState()
                val status by model.homeBarStatus.collectAsState()
                val transcript by model.homeBarTranscript.collectAsState()
                var micGranted by remember { mutableStateOf(model.hasMicrophonePermission()) }
                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    micGranted = granted
                    if (granted) model.tapHomeGeminiBar(greeting = "我在")
                }

                // Immediately say "我在" and start listening on wake!
                LaunchedEffect(Unit) {
                    if (micGranted) {
                        model.tapHomeGeminiBar(greeting = "我在")
                    } else {
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }

                val latestActive by rememberUpdatedState(active)
                val angleState = remember { mutableFloatStateOf(0f) }
                LaunchedEffect(Unit) {
                    var lastNanos = withFrameNanos { it }
                    var speed = 42f
                    while (true) {
                        withFrameNanos { now ->
                            val dt = ((now - lastNanos).coerceIn(0L, 64_000_000L)) / 1_000_000_000f
                            lastNanos = now
                            val target = if (latestActive) 280f else 42f
                            speed += (target - speed) * (dt * 6f).coerceAtMost(1f)
                            angleState.floatValue = (angleState.floatValue + speed * dt) % 360f
                        }
                    }
                }
                val auroraColors = remember {
                    listOf(
                        Color(0xFF4285F4),
                        Color(0xFF7B61FF),
                        Color(0xFFE066A6),
                        Color(0xFF38BDF8),
                        Color(0xFF34D399),
                        Color(0xFF4285F4),
                    )
                }
                val cardShape = RoundedCornerShape(28.dp)

                // Fullscreen translucent overlay; tapping outside dismisses back to underlying app
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            model.stopHomeVoiceBar()
                            finish()
                        }
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 20.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(20.dp, cardShape, ambientColor = Color(0x664285F4), spotColor = Color(0x889B72CB))
                            .clip(cardShape)
                            .background(Color(0xEB121821))
                            .drawWithContent {
                                drawContent()
                                val cornerPx = 28.dp.toPx()
                                val path = Path().apply {
                                    addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(cornerPx, cornerPx)))
                                }
                                val sweep = Brush.sweepGradient(auroraColors, center)
                                clipPath(path) {
                                    rotate(angleState.floatValue, center) {
                                        drawRoundRect(
                                            brush = sweep,
                                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                                            style = Stroke(width = (if (active) 7.5.dp else 4.dp).toPx()),
                                            alpha = if (active) 0.42f else 0.22f,
                                        )
                                        drawRoundRect(
                                            brush = sweep,
                                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                                            style = Stroke(width = (if (active) 3.dp else 1.8.dp).toPx()),
                                            alpha = if (active) 0.98f else 0.78f,
                                        )
                                    }
                                }
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { /* consume click inside card */ }
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                val assistExpr = when {
                                    status?.contains("处理") == true || status?.contains("执行") == true ->
                                        com.aqaraassistant.designsystem.V3OrbExpression.Thinking
                                    status?.contains("回复") == true || status?.contains("我在") == true ->
                                        com.aqaraassistant.designsystem.V3OrbExpression.Speaking
                                    active -> com.aqaraassistant.designsystem.V3OrbExpression.Listening
                                    status?.contains("失败") == true || status?.contains("未完成") == true ->
                                        com.aqaraassistant.designsystem.V3OrbExpression.Error
                                    else -> com.aqaraassistant.designsystem.V3OrbExpression.Idle
                                }
                                com.aqaraassistant.designsystem.V3Orb(
                                    mode = com.aqaraassistant.designsystem.V3OrbMode.Animated,
                                    expression = assistExpr,
                                    modifier = Modifier.size(44.dp),
                                )
                                Column {
                                    Text("Aqara 智慧助手", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        status ?: if (active) "我在听，请说出指令…" else "轻点继续说话",
                                        color = Color(0xFF7DD3FC),
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                            Text(
                                "✕",
                                color = Color(0xFFA0B3C5),
                                fontSize = 18.sp,
                                modifier = Modifier.clickable(role = Role.Button) {
                                    model.stopHomeVoiceBar()
                                    finish()
                                }.padding(6.dp),
                            )
                        }

                        transcript?.takeIf { it.isNotBlank() }?.let { line ->
                            Box(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0x33FFFFFF))
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Text(line, color = Color.White, fontSize = 14.sp, lineHeight = 20.sp)
                            }
                        }

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier.weight(1f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(if (active) Color(0x33EF4444) else Color(0x334285F4))
                                    .clickable(role = Role.Button) {
                                        if (active) model.stopHomeVoiceBar()
                                        else if (micGranted) model.tapHomeGeminiBar(greeting = "我在")
                                        else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (active) "停止" else "继续说话",
                                    color = if (active) Color(0xFFFCA5A5) else Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            Box(
                                Modifier.clip(RoundedCornerShape(18.dp))
                                    .background(Color(0x26FFFFFF))
                                    .clickable(role = Role.Button) {
                                        model.stopHomeVoiceBar()
                                        startActivity(
                                            Intent(this@AssistActivity, MainActivity::class.java).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                            },
                                        )
                                        finish()
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("打开主页", color = Color(0xFFD4E0E7), fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
