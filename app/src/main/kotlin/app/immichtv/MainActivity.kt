package app.immichtv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import app.immichtv.debug.DebugGridScreen
import app.immichtv.debug.DebugInfoScreen
import app.immichtv.nav.ImmichTvRoot
import app.immichtv.ui.player.PlayerScreen
import app.immichtv.ui.theme.ImmichTvTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as ImmichTvApp).container
        // Debug-only harnesses: `adb shell am start -n <pkg>/app.immichtv.MainActivity --es debug_screen grid|info`
        val debugScreen = if (BuildConfig.DEBUG_SCREENS) intent.getStringExtra("debug_screen") else null
        setContent {
            when (debugScreen) {
                "grid" -> ImmichTvTheme { DebugGridScreen() }
                "info" -> ImmichTvTheme { DebugInfoScreen() }
                "player" -> ImmichTvTheme {
                    val client = container.client.value
                    val asset = intent.getStringExtra("asset")
                    if (client != null && asset != null) {
                        PlayerScreen(listOf(client.media.videoPlayback(asset), client.media.hlsPlaylist(asset)), container.okHttp, title = "Debug player")
                    }
                }
                else -> ImmichTvRoot(container)
            }
        }
    }
}
