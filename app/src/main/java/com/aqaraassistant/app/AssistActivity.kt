package com.aqaraassistant.app

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.core.view.WindowCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.aqaraassistant.app.assist.AssistFloatingOverlay
import com.aqaraassistant.app.assist.AssistVoicePhase
import com.aqaraassistant.app.storage.ThemePreference
import com.aqaraassistant.designsystem.LocalV3Glass
import com.aqaraassistant.designsystem.V3GlassPalette

class AssistActivity : ComponentActivity() {
    private lateinit var model: V3LocalHomeModel

    override fun onResume() {
        super.onResume()
        model.setAssistOverlayForeground(true)
        model.setForeground(true)
    }

    override fun onPause() {
        model.setAssistOverlayForeground(false)
        model.setForeground(false)
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        model = appHomeModel()

        setContent {
            val screen by model.state.collectAsState()
            val phase by model.assistPhase.collectAsState()
            val caption by model.assistCaption.collectAsState()
            val reply by model.assistReply.collectAsState()
            var micGranted by remember { mutableStateOf(model.hasMicrophonePermission()) }
            val shouldClose by model.assistShouldClose.collectAsState()
            val greeting = stringResource(R.string.voice_greeting)
            val permissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { granted ->
                micGranted = granted
                if (granted) model.startAssistFloatingVoice(greeting)
            }

            LaunchedEffect(Unit) {
                if (micGranted) {
                    model.startAssistFloatingVoice(greeting)
                } else {
                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }

            LaunchedEffect(shouldClose) {
                if (shouldClose) finish()
            }

            val systemDark = isSystemInDarkTheme()
            val useDark = when (screen.voicePrefs.themeMode) {
                ThemePreference.System -> systemDark
                ThemePreference.Day -> false
                ThemePreference.Night -> true
            }
            val palette = if (useDark) V3GlassPalette.Night else V3GlassPalette.Day

            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalV3Glass provides palette) {
                    AssistFloatingOverlay(
                        phase = phase,
                        caption = caption,
                        reply = reply,
                        hintLine = if (phase == AssistVoicePhase.Idle) caption else null,
                        onDismissOverlay = {
                            model.stopAssistFloatingVoice()
                            finish()
                        },
                        onClose = {
                            model.stopAssistFloatingVoice()
                            finish()
                        },
                        onStop = {
                            model.stopAssistFloatingVoice()
                        },
                        onOpenHome = {
                            model.stopAssistFloatingVoice()
                            startActivity(
                                Intent(this@AssistActivity, MainActivity::class.java).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                },
                            )
                            finish()
                        },
                    )
                }
            }
        }
    }
}