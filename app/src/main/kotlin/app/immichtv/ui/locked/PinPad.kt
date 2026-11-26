package app.immichtv.ui.locked

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.FocusCard
import app.immichtv.ui.components.Spinner
import app.immichtv.ui.components.rememberInitialFocus
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors

/**
 * A numeric keypad for entering a PIN code with the D-pad: a title with the dots that fill as digits are typed on the
 * left, the keys on the right (1-9, then delete, 0 and the check key that tries the PIN). Focus starts on the 5, the
 * middle of the pad. The number keys of a remote or keyboard type digits as well, and Backspace deletes one.
 *
 * @param length how many digits have been typed.
 * @param error what went wrong with the last entry, shown under the dots; replaced by a spinner while [busy].
 * @param canConfirm whether the check key does anything yet; it stays focusable either way.
 */
@Composable
fun PinPad(
    title: String,
    subtitle: String,
    length: Int,
    error: String?,
    busy: Boolean,
    canConfirm: Boolean,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val startFocus = rememberInitialFocus()
    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = Dimens.ScreenPaddingHorizontal)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val digit = pinDigit(event.key)
                when {
                    digit != null -> {
                        onDigit(digit)
                        true
                    }
                    event.key == Key.Backspace || event.key == Key.Delete -> {
                        onBackspace()
                        true
                    }
                    else -> false
                }
            },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.width(340.dp)) {
            Image(AppIcons.Lock, contentDescription = null, colorFilter = ColorFilter.tint(ImmichColors.Primary), modifier = Modifier.size(40.dp))
            Spacer(Modifier.height(12.dp))
            Text(title, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = ImmichColors.TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, fontSize = 16.sp, color = ImmichColors.TextSecondary, maxLines = 4)
            Spacer(Modifier.height(24.dp))
            PinDots(filled = length)
            Spacer(Modifier.height(14.dp))
            Box(modifier = Modifier.height(24.dp)) {
                when {
                    busy -> Spinner(size = 22.dp)
                    error != null -> Text(error, fontSize = 16.sp, color = ImmichColors.Error, maxLines = 2)
                }
            }
        }
        Spacer(Modifier.width(64.dp))
        Column(verticalArrangement = Arrangement.spacedBy(KEY_GAP)) {
            DIGIT_ROWS.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(KEY_GAP)) {
                    row.forEach { digit ->
                        PadKey(
                            onClick = { onDigit(digit) },
                            modifier = if (digit == '5') Modifier.focusRequester(startFocus) else Modifier,
                        ) { KeyLabel(digit.toString()) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(KEY_GAP)) {
                PadKey(onClick = onBackspace) { KeyIcon(AppIcons.Backspace, ImmichColors.Primary, stringResource(R.string.immich_delete)) }
                PadKey(onClick = { onDigit('0') }) { KeyLabel("0") }
                PadKey(onClick = onConfirm) {
                    KeyIcon(
                        AppIcons.Check,
                        if (canConfirm) ImmichColors.Primary else ImmichColors.TextSecondary.copy(alpha = 0.4f),
                        stringResource(R.string.immich_confirm),
                    )
                }
            }
        }
    }
}

private val KEY_GAP = 8.dp
private val DIGIT_ROWS = listOf(listOf('1', '2', '3'), listOf('4', '5', '6'), listOf('7', '8', '9'))

/** The digit a remote's or keyboard's number key stands for, or null for any other key. */
internal fun pinDigit(key: Key): Char? = when (key) {
    Key.Zero, Key.NumPad0 -> '0'
    Key.One, Key.NumPad1 -> '1'
    Key.Two, Key.NumPad2 -> '2'
    Key.Three, Key.NumPad3 -> '3'
    Key.Four, Key.NumPad4 -> '4'
    Key.Five, Key.NumPad5 -> '5'
    Key.Six, Key.NumPad6 -> '6'
    Key.Seven, Key.NumPad7 -> '7'
    Key.Eight, Key.NumPad8 -> '8'
    Key.Nine, Key.NumPad9 -> '9'
    else -> null
}

/** One dot per digit of a full PIN, filled for the digits typed so far. */
@Composable
private fun PinDots(filled: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        repeat(PinEntry.PIN_LENGTH) { index ->
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .background(if (index < filled) ImmichColors.Primary else Color.White.copy(alpha = 0.22f), CircleShape),
            )
        }
    }
}

@Composable
private fun PadKey(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    FocusCard(onClick = onClick, shape = shape, modifier = modifier.size(width = 80.dp, height = 52.dp)) {
        Box(modifier = Modifier.fillMaxSize().background(ImmichColors.SurfaceVariant, shape), contentAlignment = Alignment.Center, content = content)
    }
}

@Composable
private fun KeyLabel(text: String) {
    Text(text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = ImmichColors.TextPrimary)
}

@Composable
private fun KeyIcon(icon: ImageVector, tint: Color, description: String) {
    Image(icon, contentDescription = description, colorFilter = ColorFilter.tint(tint), modifier = Modifier.size(26.dp))
}
