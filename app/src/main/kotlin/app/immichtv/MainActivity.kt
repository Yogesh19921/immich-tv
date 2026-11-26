package app.immichtv

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.immichtv.ui.login.LoginScreen
import app.immichtv.ui.login.LoginUiState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.immichtv.debug.DebugGridScreen
import app.immichtv.ui.theme.ImmichColors
import app.immichtv.ui.theme.ImmichTvTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val debugScreen = if (BuildConfig.DEBUG_SCREENS) intent.getStringExtra("debug_screen") else null
        setContent {
            ImmichTvTheme {
                when (debugScreen) {
                    "grid" -> DebugGridScreen()
                    "login" -> {
                        var state by remember { mutableStateOf(LoginUiState()) }
                        LoginScreen(
                            state = state,
                            onServerChange = { state = state.copy(server = it) },
                            onEmailChange = { state = state.copy(email = it) },
                            onPasswordChange = { state = state.copy(password = it) },
                            onSignIn = { state = state.copy(error = "Debug: sign-in pressed") },
                            onTryDemo = { state = state.copy(busy = !state.busy) },
                        )
                    }
                    else -> HelloScreen()
                }
            }
        }
    }
}

@Composable
private fun HelloScreen() {
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val maxHeapMb = Runtime.getRuntime().maxMemory() / (1024 * 1024)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(ImmichColors.BackgroundTop, ImmichColors.Background)))
            .padding(horizontal = 48.dp, vertical = 27.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Immich TV", style = MaterialTheme.typography.displayMedium, color = ImmichColors.Primary)
        Text("Hello, Fire TV.", style = MaterialTheme.typography.titleLarge)
        Text(
            "Device: ${Build.MANUFACTURER} ${Build.MODEL} - Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            style = MaterialTheme.typography.bodyLarge,
            color = ImmichColors.TextSecondary,
        )
        Text(
            "Canvas: ${config.screenWidthDp} x ${config.screenHeightDp} dp (density ${density.density})",
            style = MaterialTheme.typography.bodyLarge,
            color = ImmichColors.TextSecondary,
        )
        Text(
            "Java heap limit: $maxHeapMb MB",
            style = MaterialTheme.typography.bodyLarge,
            color = ImmichColors.TextSecondary,
        )
    }
}
