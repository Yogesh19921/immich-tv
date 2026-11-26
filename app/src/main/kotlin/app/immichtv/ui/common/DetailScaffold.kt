package app.immichtv.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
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
                Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 1)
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
            content()
        }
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
