package app.immichtv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.immichtv.ui.theme.ImmichColors

/**
 * A single-line text field for the 10-foot UI: a label above, a large field below with a clear
 * focus outline. Moving onto the field with the D-pad does NOT open the Fire TV on-screen keyboard
 * (it would swallow the D-pad keys); pressing Select on the focused field does.
 */
@Composable
fun TvTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
    onImeAction: () -> Unit = {},
    enabled: Boolean = true,
) {
    val state = rememberTextFieldState(value)
    var focused by remember { mutableStateOf(false) }
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    // While the field has focus it is the source of truth: a value coming back from the caller may be a
    // stale echo of an earlier keystroke and must not overwrite what was typed since. Programmatic
    // changes (e.g. filling in the demo account) arrive while the field is not being edited.
    LaunchedEffect(value, focused) {
        if (!focused && state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { text -> currentOnValueChange(text) }
    }

    val keyboard = LocalSoftwareKeyboardController.current
    val shape = RoundedCornerShape(6.dp)
    val textStyle = TextStyle(color = ImmichColors.TextPrimary, fontSize = 18.sp)
    val keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction, showKeyboardOnFocus = false)
    val fieldModifier = Modifier
        .fillMaxWidth()
        .onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyUp && (event.key == Key.DirectionCenter || event.key == Key.Enter)) {
                keyboard?.show()
                true
            } else {
                false
            }
        }
    val decorator = fieldDecorator(value = value, placeholder = placeholder, focused = focused, shape = shape)

    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (focused) ImmichColors.Primary else ImmichColors.TextSecondary,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        if (isPassword) {
            BasicSecureTextField(
                state = state,
                enabled = enabled,
                textStyle = textStyle,
                cursorBrush = SolidColor(ImmichColors.Primary),
                keyboardOptions = keyboardOptions,
                onKeyboardAction = KeyboardActionHandler { onImeAction() },
                modifier = fieldModifier,
                decorator = decorator,
            )
        } else {
            BasicTextField(
                state = state,
                enabled = enabled,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = textStyle,
                cursorBrush = SolidColor(ImmichColors.Primary),
                keyboardOptions = keyboardOptions,
                onKeyboardAction = KeyboardActionHandler { onImeAction() },
                modifier = fieldModifier,
                decorator = decorator,
            )
        }
    }
}

@Composable
private fun fieldDecorator(
    value: String,
    placeholder: String,
    focused: Boolean,
    shape: androidx.compose.ui.graphics.Shape,
): androidx.compose.foundation.text.input.TextFieldDecorator =
    androidx.compose.foundation.text.input.TextFieldDecorator { inner ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .background(if (focused) ImmichColors.SurfaceVariant else ImmichColors.Surface, shape)
                .border(if (focused) 2.dp else 1.dp, if (focused) ImmichColors.FocusOutline else Color.White.copy(alpha = 0.18f), shape)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty() && placeholder.isNotEmpty()) {
                Text(placeholder, color = ImmichColors.TextSecondary.copy(alpha = 0.7f), fontSize = 18.sp)
            }
            inner()
        }
    }
