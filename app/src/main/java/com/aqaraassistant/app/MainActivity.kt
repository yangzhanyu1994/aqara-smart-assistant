package com.aqaraassistant.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.rememberAsyncImagePainter
import coil.decode.SvgDecoder
import com.aqaraassistant.app.home.V3HomeScreen
import com.aqaraassistant.app.home.V3HomeUiState
import com.aqaraassistant.designsystem.V3BottomNavigation
import com.aqaraassistant.designsystem.V3Destination
import com.aqaraassistant.designsystem.V3Orb

/** M2 visual preview. No live services are configured by opening this screen. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var destination by remember { mutableStateOf(V3Destination.Home) }
                val context = LocalContext.current.applicationContext
                val loader = remember(context) {
                    ImageLoader.Builder(context).components { add(SvgDecoder.Factory()) }.build()
                }
                DisposableEffect(loader) { onDispose { loader.shutdown() } }
                val thumb = rememberAsyncImagePainter("file:///android_asset/v3_switch_thumb.svg", imageLoader = loader)
                if (destination == V3Destination.Home) {
                    V3HomeScreen(
                        uiState = V3HomeUiState(),
                        toggleThumb = thumb,
                        onSelectRoom = {},
                        onToggleDevice = { _, _ -> },
                        onSelectDestination = { destination = it },
                    )
                } else {
                    Column(
                        Modifier.fillMaxSize().background(Color(0xFF10151B)).safeDrawingPadding().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Spacer(Modifier.weight(1f))
                        if (destination == V3Destination.Assistant) V3Orb()
                        Text(if (destination == V3Destination.Assistant) "AI 服务尚未连接" else "配置入口尚未接入")
                        Spacer(Modifier.weight(1f))
                        V3BottomNavigation(
                            selected = destination,
                            onSelect = { destination = it },
                            icon = {},
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}
