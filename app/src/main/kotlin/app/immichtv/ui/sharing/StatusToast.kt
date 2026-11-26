package app.immichtv.ui.sharing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.ui.theme.ImmichColors
import app.immichtv.ui.viewer.UiText
import app.immichtv.ui.viewer.resolve
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

private const val TOAST_MS = 2_600L

/**
 * Shows every message of [messages] for a moment as a pill at the bottom of the screen (the look of the viewer's
 * toast). Put it in the `Box` that fills the screen, above the content; it takes no focus.
 */
@Composable
fun StatusToastHost(messages: Flow<UiText>, modifier: Modifier = Modifier) {
    var toast by remember { mutableStateOf<UiText?>(null) }
    LaunchedEffect(messages) {
        messages.collectLatest {
            toast = it
            delay(TOAST_MS)
            toast = null
        }
    }
    toast?.let { message ->
        Box(modifier = modifier.fillMaxSize().padding(bottom = 36.dp), contentAlignment = Alignment.BottomCenter) {
            Text(
                text = message.resolve(),
                fontSize = 16.sp,
                color = ImmichColors.TextPrimary,
                modifier = Modifier
                    .background(Color(0xE61A2130), RoundedCornerShape(24.dp))
                    .padding(horizontal = 22.dp, vertical = 10.dp),
            )
        }
    }
}
