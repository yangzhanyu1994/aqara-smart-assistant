package com.aqaraassistant.app

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.aqaraassistant.app.assist.AssistFloatingOverlay
import com.aqaraassistant.app.storage.ThemePreference
import com.aqaraassistant.designsystem.LocalV3Glass
import com.aqaraassistant.designsystem.V3GlassPalette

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
        model = appHomeModel()
        model.setForeground(true)

        setContent {
            val screen by model.state.collectAsState()
            val active by model.homeBarActive.collectAsState()
            val status by model.homeBarStatus.collectAsState()
            val transcript by model.homeBarTranscript.collectAsState()
            var micGranted by remember { mutableStateOf(model.hasMicrophonePermission()) }
            val greeting = stringResource(R.string.voice_greeting)
            val permissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { granted ->
                micGranted = granted
                if (granted) model.tapHomeGeminiBar(greeting = greeting)
            }

            LaunchedEffect(Unit) {
                if (micGranted) {
                    model.tapHomeGeminiBar(greeting = greeting)
                } else {
                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }

            val systemDark = isSystemInDarkTheme()
            val useDark = when (screen.voicePrefs.themeMode) {
                ThemePreference.System -> systemDark
                ThemePreference.Day -> false
                ThemePreference.Night -> true
            }
            val palette = if (useDark) V3GlassPalette.Night else V3GlassPalette.Day
            val scheme = if (useDark) darkColorScheme() else lightColorScheme()

            MaterialTheme(colorScheme = scheme) {
                CompositionLocalProvider(LocalV3Glass provides palette) {
                    AssistFloatingOverlay(
                        voiceActive = active,
                        statusLine = status,
                        transcriptLine = transcript,
                        primaryLabel = if (active) {
                            stringResource(R.string.action_stop_speak)
                        } else {
                            stringResource(R.string.action_continue_speak)
                        },
                        onDismissOverlay = {
                            model.stopHomeVoiceBar()
                            finish()
                        },
                        onClose = {
                            model.stopHomeVoiceBar()
                            finish()
                        },
                        onPrimaryAction = {
                            if (active) {
                                model.stopHomeVoiceBar()
                            } else if (micGranted) {
                                model.tapHomeGeminiBar(greeting = greeting)
                            } else {
                                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        onOpenHome = {
                            model.stopHomeVoiceBar()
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