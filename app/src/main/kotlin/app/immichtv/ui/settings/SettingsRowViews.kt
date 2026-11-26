package app.immichtv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.ui.components.Spinner
import app.immichtv.ui.theme.ImmichColors

private val RowShape = RoundedCornerShape(8.dp)

/** What a row needs from its surroundings: where to send focus, and what its keys do. */
internal class RowCallbacks(
    val requester: FocusRequester,
    /** Right-to-left layout: the category list is on the right, so Right is the way back to it. */
    val rtl: Boolean,
    val onFocused: () -> Unit,
    val onActivate: () -> Unit,
    /**
     * A press towards the category list (-1) or away from it (+1), which is also decrease and increase for a value
     * row; the flag tells the auto-repeat events of a held key from a fresh press. True when the row used the key.
     */
    val onHorizontal: (direction: Int, isRepeat: Boolean) -> Boolean,
)

/** Draws one pane row. */
@Composable
internal fun SettingsRowView(row: SettingsRow, callbacks: RowCallbacks) {
    when (row) {
        is SettingsRow.Header -> HeaderView(row)
        is SettingsRow.Toggle -> ToggleView(row, callbacks)
        is SettingsRow.Choice -> ChoiceView(row, callbacks)
        is SettingsRow.Stepper -> StepperView(row, callbacks)
        is SettingsRow.Info -> InfoView(row, callbacks)
        is SettingsRow.Note -> NoteView(row, callbacks)
        is SettingsRow.Action -> ActionView(row, callbacks)
    }
}

/**
 * The focusable frame of a row: dark card, white outline and a lighter fill while focused (no scale: the rows fill the
 * pane). Select clicks it; a row without [clickable] only takes focus, so the list can scroll to it. Left and Right go
 * to [RowCallbacks.onHorizontal].
 */
@Composable
private fun RowFrame(callbacks: RowCallbacks, clickable: Boolean, content: @Composable RowScope.() -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(if (focused) Color.White.copy(alpha = 0.16f) else ImmichColors.Surface, RowShape)
            .then(if (focused) Modifier.border(2.dp, ImmichColors.FocusOutline, RowShape) else Modifier)
            .focusRequester(callbacks.requester)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) callbacks.onFocused()
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val direction = when (event.key) {
                    Key.DirectionLeft -> if (callbacks.rtl) 1 else -1
                    Key.DirectionRight -> if (callbacks.rtl) -1 else 1
                    else -> return@onKeyEvent false
                }
                callbacks.onHorizontal(direction, event.nativeKeyEvent.repeatCount > 0)
            }
            .then(if (clickable) Modifier.clickable(onClick = callbacks.onActivate) else Modifier.focusable())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}

@Composable
private fun HeaderView(row: SettingsRow.Header) {
    Text(
        row.title.resolve(),
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = ImmichColors.Primary,
        modifier = Modifier.padding(start = 6.dp, top = 16.dp, bottom = 2.dp),
    )
}

@Composable
private fun RowScope.LabelWithDetail(label: String, detail: String?, labelColor: Color = ImmichColors.TextPrimary, detailColor: Color = ImmichColors.TextSecondary) {
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontSize = 18.sp, lineHeight = 24.sp, color = labelColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (detail != null) {
            Text(detail, fontSize = 13.sp, lineHeight = 18.sp, color = detailColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun dimmed(enabled: Boolean, color: Color): Color = if (enabled) color else color.copy(alpha = 0.45f)

@Composable
private fun ToggleView(row: SettingsRow.Toggle, callbacks: RowCallbacks) {
    RowFrame(callbacks, clickable = true) {
        LabelWithDetail(
            label = row.label.resolve(),
            detail = row.detail?.resolve(),
            labelColor = dimmed(row.enabled, ImmichColors.TextPrimary),
        )
        SwitchGlyph(row.checked, row.enabled)
    }
}

/** A small on/off switch drawn with two boxes: nothing to animate. */
@Composable
private fun SwitchGlyph(checked: Boolean, enabled: Boolean) {
    val track = if (checked) ImmichColors.Primary else ImmichColors.SurfaceVariant
    Box(
        modifier = Modifier
            .size(width = 46.dp, height = 26.dp)
            .background(dimmed(enabled, track), RoundedCornerShape(13.dp))
            .padding(3.dp),
    ) {
        Box(
            modifier = Modifier
                .align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
                .size(20.dp)
                .background(dimmed(enabled, if (checked) ImmichColors.OnPrimary else ImmichColors.TextSecondary), CircleShape),
        )
    }
}

@Composable
private fun ChoiceView(row: SettingsRow.Choice, callbacks: RowCallbacks) {
    RowFrame(callbacks, clickable = true) {
        LabelWithDetail(row.label.resolve(), row.detail?.resolve())
        ValueWithArrows(row.value.resolve(), canDecrease = row.selected > 0, canIncrease = row.selected < row.options.lastIndex)
    }
}

@Composable
private fun StepperView(row: SettingsRow.Stepper, callbacks: RowCallbacks) {
    // Select has nothing to do on a number: only Left and Right change it.
    RowFrame(callbacks, clickable = false) {
        LabelWithDetail(row.label.resolve(), row.detail?.resolve())
        ValueWithArrows(row.value.resolve(), row.canDecrease, row.canIncrease)
    }
}

/** "‹ 8 s ›": the arrows fade out at the ends of the range. */
@Composable
private fun ValueWithArrows(value: String, canDecrease: Boolean, canIncrease: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Arrow("‹", canDecrease)
        Text(
            value,
            fontSize = 18.sp,
            color = ImmichColors.Primary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.widthIn(min = 64.dp),
        )
        Arrow("›", canIncrease)
    }
}

@Composable
private fun Arrow(glyph: String, active: Boolean) {
    Text(glyph, fontSize = 26.sp, color = if (active) ImmichColors.TextPrimary else ImmichColors.TextSecondary.copy(alpha = 0.3f))
}

@Composable
private fun InfoView(row: SettingsRow.Info, callbacks: RowCallbacks) {
    RowFrame(callbacks, clickable = false) {
        Text(
            row.label.resolve(),
            fontSize = 17.sp,
            lineHeight = 23.sp,
            color = ImmichColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.4f),
        )
        Text(
            row.value.resolve(),
            fontSize = 17.sp,
            lineHeight = 23.sp,
            color = ImmichColors.TextSecondary,
            textAlign = TextAlign.End,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.6f),
        )
    }
}

@Composable
private fun NoteView(row: SettingsRow.Note, callbacks: RowCallbacks) {
    RowFrame(callbacks, clickable = false) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(row.text.resolve(), fontSize = 15.sp, lineHeight = 21.sp, color = ImmichColors.TextSecondary)
            if (row.command != null) CommandBox(row.command)
        }
    }
}

/** A command to type on a computer, in the system's monospace font so that characters cannot be mistaken. */
@Composable
private fun CommandBox(command: String) {
    Text(
        command,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontFamily = FontFamily.Monospace,
        color = ImmichColors.TextPrimary,
        modifier = Modifier
            .fillMaxWidth()
            .background(ImmichColors.Background, RoundedCornerShape(6.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
private fun ActionView(row: SettingsRow.Action, callbacks: RowCallbacks) {
    RowFrame(callbacks, clickable = true) {
        LabelWithDetail(
            label = row.label.resolve(),
            detail = row.detail?.resolve(),
            labelColor = dimmed(row.enabled, if (row.destructive) ImmichColors.Error else ImmichColors.TextPrimary),
        )
        when {
            row.busy -> Spinner(size = 22.dp)
            row.value != null -> Text(
                row.value.resolve(),
                fontSize = 17.sp,
                color = ImmichColors.Primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 260.dp),
            )
        }
    }
}
