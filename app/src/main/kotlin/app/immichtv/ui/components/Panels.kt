package app.immichtv.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.ui.theme.ImmichColors

/** Width of the panels that slide in from the right (viewer options, album options, ...). */
val SidePanelWidth = 340.dp

/** The dark column that slides in from the right: a title over [content]. */
@Composable
fun SidePanel(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(SidePanelWidth)
            .background(ImmichColors.Surface.copy(alpha = 0.97f))
            .padding(start = 16.dp, end = 12.dp, top = 24.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title,
            fontSize = 21.sp,
            fontWeight = FontWeight.SemiBold,
            color = ImmichColors.TextPrimary,
            modifier = Modifier.padding(start = 6.dp, bottom = 4.dp),
        )
        content()
    }
}

/** One focusable line of a panel: optional icon, label and a small detail underneath. */
@Composable
fun PanelRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    detail: String? = null,
    destructive: Boolean = false,
    /** Shown at the right edge, e.g. "On" / "Off" or the current value of a setting. */
    value: String? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.Transparent, shape)
            .then(if (focused) Modifier.border(2.dp, ImmichColors.FocusOutline, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (icon != null) {
            Image(
                imageVector = icon,
                contentDescription = null,
                colorFilter = ColorFilter.tint(if (destructive) ImmichColors.Error else ImmichColors.Primary),
                modifier = Modifier.size(24.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label,
                fontSize = 17.sp,
                color = if (destructive) ImmichColors.Error else ImmichColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail != null) Text(detail, fontSize = 12.sp, color = ImmichColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (value != null) Text(value, fontSize = 15.sp, color = ImmichColors.Primary, maxLines = 1)
    }
}

/** An entry of an options panel. */
data class PanelAction(val icon: ImageVector, val label: String, val destructive: Boolean = false, val onClick: () -> Unit)

/** An options panel: a list of actions, the first one focused. The list scrolls when it is taller than the screen. */
@Composable
fun ActionListPanel(title: String, actions: List<PanelAction>) {
    val firstFocus = rememberInitialFocus()
    SidePanel(title) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(actions) { index, action ->
                PanelRow(
                    label = action.label,
                    icon = action.icon,
                    destructive = action.destructive,
                    onClick = action.onClick,
                    modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                )
            }
        }
    }
}

/** "Are you sure?" with the safe choice (cancel) focused. */
@Composable
fun ConfirmPanel(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    confirmIcon: ImageVector = AppIcons.Delete,
    destructive: Boolean = true,
) {
    val cancelFocus = rememberInitialFocus()
    SidePanel(title) {
        Text(message, fontSize = 15.sp, color = ImmichColors.TextSecondary, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
        PanelRow(stringResource(R.string.immich_cancel), onClick = onCancel, icon = AppIcons.Close, modifier = Modifier.focusRequester(cancelFocus))
        PanelRow(confirmLabel, onClick = onConfirm, icon = confirmIcon, destructive = destructive)
    }
}

/**
 * Shows [content] (normally a [SidePanel]) over the screen, sliding in from the right with a dimmed backdrop, while
 * [visible]. Back calls [onDismiss]. When the panel goes away, focus returns to [returnFocusTo] (the control that opened
 * it) so the user lands where they were.
 *
 * Put it as the last child of a `Box` that fills the screen. [content] keeps its own focus: use
 * [rememberInitialFocus] on its first row.
 */
@Composable
fun PanelOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    returnFocusTo: FocusRequester? = null,
    content: @Composable () -> Unit,
) {
    BackHandler(enabled = visible, onBack = onDismiss)

    var wasVisible by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (wasVisible && !visible) returnFocusTo?.requestFocusWhenReady()
        wasVisible = visible
    }
    // The panel being animated out keeps the content it had, so remember what to draw while it leaves.
    var lastContent by remember { mutableStateOf<(@Composable () -> Unit)?>(null) }
    if (visible) lastContent = content

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(visible = visible, enter = fadeIn(tween(160)), exit = fadeOut(tween(120))) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
        }
        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(tween(180)) { it / 2 } + fadeIn(tween(180)),
            exit = slideOutHorizontally(tween(140)) { it / 2 } + fadeOut(tween(140)),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            lastContent?.invoke()
        }
    }
}
