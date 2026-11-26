package app.immichtv.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors

/** Frame for screens that are not in the tab bar (album, person, settings, ...): a title row over the dark gradient. */
@Composable
fun DetailScaffold(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(ImmichColors.BackgroundTop, ImmichColors.Background))),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(top = Dimens.ScreenPaddingVertical)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPaddingHorizontal),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                // The title and count take whatever the actions leave; the title shrinks first.
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (subtitle != null) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = ImmichColors.TextSecondary,
                            modifier = Modifier.padding(bottom = 3.dp),
                            maxLines = 1,
                        )
                    }
                }
                if (actions != null) actions()
            }
            content()
        }
    }
}

/** A pill-shaped action in a screen header, e.g. "Slideshow". */
@Composable
fun HeaderAction(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier = modifier
            .background(if (focused) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.10f), shape)
            .then(if (focused) Modifier.border(2.dp, ImmichColors.FocusOutline, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Image(icon, contentDescription = null, colorFilter = ColorFilter.tint(ImmichColors.Primary), modifier = Modifier.size(20.dp))
        Text(label, fontSize = 15.sp, color = ImmichColors.TextPrimary, maxLines = 1)
    }
}

/** Renders a [Load] state: spinner, error with retry, or the loaded content. */
@Composable
fun <T> LoadContent(
    state: Load<T>,
    onRetry: () -> Unit,
    errorText: String,
    retryText: String,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
    when (state) {
        Load.Loading -> LoadingState(modifier.fillMaxSize())
        Load.Failed -> MessageState(errorText, modifier.fillMaxSize(), actionLabel = retryText, onAction = onRetry)
        is Load.Loaded -> content(state.value)
    }
}
