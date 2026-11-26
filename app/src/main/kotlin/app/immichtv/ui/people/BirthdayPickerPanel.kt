package app.immichtv.ui.people

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.ui.common.Formatters
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.SidePanel
import app.immichtv.ui.components.rememberInitialFocus
import app.immichtv.ui.theme.ImmichColors
import java.time.LocalDate

/**
 * A birthday picker for the D-pad: three columns (day, month, year) showing the value above and below the current one.
 * Up and Down change the focused column (holding Down on the year speeds up), Left and Right move between the columns and
 * the buttons on the right; OK on a column saves. Back cancels (the caller handles it).
 *
 * @param initial the birthday so far, or null to start [BirthdayPickerState.DEFAULT_AGE_YEARS] years ago
 * @param onSave the date shown
 * @param onClear removes the birthday; the button only shows while [initial] is set
 */
@Composable
fun BirthdayPickerPanel(
    initial: LocalDate?,
    onSave: (LocalDate) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
) {
    var picker by remember { mutableStateOf(BirthdayPickerState.of(initial, today)) }
    val firstFocus = rememberInitialFocus()
    // Right from the year goes to Save, not to whichever button is nearer.
    val saveFocus = remember { FocusRequester() }
    SidePanel(stringResource(R.string.people_birthday), modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 6.dp)) {
            DateColumn(
                label = stringResource(R.string.people_day),
                field = DateField.DAY,
                picker = picker,
                width = 56.dp,
                text = { it.toString() },
                onStep = { picker = picker.step(DateField.DAY, it) },
                onConfirm = { onSave(picker.date) },
                modifier = Modifier.focusRequester(firstFocus),
            )
            DateColumn(
                label = stringResource(R.string.people_month),
                field = DateField.MONTH,
                picker = picker,
                width = 72.dp,
                text = { Formatters.monthShort(it) },
                onStep = { picker = picker.step(DateField.MONTH, it) },
                onConfirm = { onSave(picker.date) },
            )
            DateColumn(
                label = stringResource(R.string.people_year),
                field = DateField.YEAR,
                picker = picker,
                width = 76.dp,
                text = { it.toString() },
                onStep = { picker = picker.step(DateField.YEAR, it) },
                onConfirm = { onSave(picker.date) },
                modifier = Modifier.focusProperties { right = saveFocus },
                accelerate = true,
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PickerButton(AppIcons.Check, stringResource(R.string.immich_save), Modifier.focusRequester(saveFocus)) { onSave(picker.date) }
                if (initial != null) PickerButton(AppIcons.Close, stringResource(R.string.immich_remove), onClick = onClear)
            }
        }
        Text(
            stringResource(R.string.people_birthday_hint),
            fontSize = 12.sp,
            color = ImmichColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        )
    }
}

/** One column of the picker: the focused column changes with Up and Down, wherever the other columns are. */
@Composable
private fun DateColumn(
    label: String,
    field: DateField,
    picker: BirthdayPickerState,
    width: Dp,
    text: (Int) -> String,
    onStep: (Int) -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    accelerate: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .width(width)
            .onKeyEvent { event ->
                val key = event.key
                when {
                    key == Key.DirectionUp || key == Key.DirectionDown -> {
                        if (event.type == KeyEventType.KeyDown) {
                            val direction = if (key == Key.DirectionUp) -1 else 1
                            onStep(direction * holdSpeed(event.nativeKeyEvent.repeatCount, accelerate))
                        }
                        true
                    }
                    key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter -> {
                        if (event.type == KeyEventType.KeyUp) onConfirm()
                        true
                    }
                    else -> false
                }
            }
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .background(if (focused) Color.White.copy(alpha = 0.12f) else Color.Transparent, shape)
            .then(if (focused) Modifier.border(2.dp, ImmichColors.FocusOutline, shape) else Modifier)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, fontSize = 12.sp, color = if (focused) ImmichColors.Primary else ImmichColors.TextSecondary)
        PickerValue(picker.valueAt(field, -1)?.let(text), current = false)
        PickerValue(text(picker.value(field)), current = true)
        PickerValue(picker.valueAt(field, 1)?.let(text), current = false)
    }
}

/** How many places a key held for [repeatCount] repeats moves a column: faster the longer it is held, when allowed. */
private fun holdSpeed(repeatCount: Int, accelerate: Boolean): Int =
    if (accelerate) 1 + (repeatCount / REPEATS_PER_SPEED_UP).coerceAtMost(MAX_SPEED_UP) else 1

private const val REPEATS_PER_SPEED_UP = 8
private const val MAX_SPEED_UP = 3

@Composable
private fun PickerValue(value: String?, current: Boolean) {
    Text(
        text = value.orEmpty(),
        fontSize = if (current) 22.sp else 15.sp,
        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
        color = if (current) ImmichColors.TextPrimary else ImmichColors.TextSecondary.copy(alpha = 0.7f),
        textAlign = TextAlign.Center,
        maxLines = 1,
        modifier = Modifier.height(32.dp).padding(top = 4.dp),
    )
}

@Composable
private fun PickerButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .width(60.dp)
            .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f), shape)
            .then(if (focused) Modifier.border(2.dp, ImmichColors.FocusOutline, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Image(icon, contentDescription = null, colorFilter = ColorFilter.tint(ImmichColors.Primary), modifier = Modifier.size(24.dp))
        Text(label, fontSize = 11.sp, color = ImmichColors.TextPrimary, maxLines = 1)
    }
}
