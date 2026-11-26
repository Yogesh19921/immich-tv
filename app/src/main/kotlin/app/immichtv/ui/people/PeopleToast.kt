package app.immichtv.ui.people

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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

/** The message to show as a toast: each message from [messages] stays for a moment, a newer one replaces it. */
@Composable
fun rememberToast(messages: Flow<UiText>): State<UiText?> {
    val toast = remember { mutableStateOf<UiText?>(null) }
    LaunchedEffect(messages) {
        messages.collectLatest {
            toast.value = it
            delay(TOAST_MS)
            toast.value = null
        }
    }
    return toast
}

/** A short message in a rounded pill, like the viewer's. Place it at the bottom center of a full-screen `Box`. */
@Composable
fun PeopleToast(message: UiText?, modifier: Modifier = Modifier) {
    if (message == null) return
    Box(modifier = modifier) {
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
