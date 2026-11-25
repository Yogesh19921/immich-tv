package app.immichtv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

/**
 * Design tokens. The palette follows the official Immich brand (dark primary #ACCBFA) on top of a
 * dark slate surface scale tuned for 10-foot viewing (high contrast, no pure-white backgrounds).
 */
object ImmichColors {
    val Background = Color(0xFF0E121B)
    val BackgroundTop = Color(0xFF222B3A)
    val Surface = Color(0xFF1A2130)
    val SurfaceVariant = Color(0xFF2A3447)
    val Primary = Color(0xFFACCBFA)
    val OnPrimary = Color(0xFF0B1C3D)
    val TextPrimary = Color(0xFFF2F5FA)
    val TextSecondary = Color(0xFFA7B1C2)
    val FocusOutline = Color(0xFFFFFFFF)
    val Error = Color(0xFFFFB4AB)
}

private val ImmichDarkColorScheme = darkColorScheme(
    primary = ImmichColors.Primary,
    onPrimary = ImmichColors.OnPrimary,
    secondary = ImmichColors.TextSecondary,
    onSecondary = ImmichColors.OnPrimary,
    background = ImmichColors.Background,
    onBackground = ImmichColors.TextPrimary,
    surface = ImmichColors.Surface,
    onSurface = ImmichColors.TextPrimary,
    surfaceVariant = ImmichColors.SurfaceVariant,
    onSurfaceVariant = ImmichColors.TextSecondary,
    error = ImmichColors.Error,
    border = ImmichColors.FocusOutline,
)

@Composable
fun ImmichTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ImmichDarkColorScheme) {
        // tv-material's Text falls back to LocalContentColor, which defaults to black outside a Surface.
        CompositionLocalProvider(LocalContentColor provides ImmichColors.TextPrimary, content = content)
    }
}
