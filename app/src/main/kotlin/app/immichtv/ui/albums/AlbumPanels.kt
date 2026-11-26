package app.immichtv.ui.albums

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.ui.components.SidePanel
import app.immichtv.ui.components.requestFocusWhenReady
import app.immichtv.ui.theme.ImmichColors

/**
 * Keeps D-pad focus inside a panel: a move that would leave it is cancelled, so the screen behind the panel can
 * never be reached. Programmatic requests (a panel handing focus back when it closes) still pass.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.containFocus(): Modifier = this
    .focusProperties {
        onExit = {
            if (requestedFocusDirection != FocusDirection.Enter && requestedFocusDirection != FocusDirection.Exit) cancelFocusChange()
        }
    }
    .focusGroup()

/** A [SidePanel] that keeps focus inside. */
@Composable
internal fun AlbumPanel(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    SidePanel(title, modifier = modifier.containFocus(), content = content)
}

/** A line of small print under a panel's title or between its rows. */
@Composable
internal fun PanelNote(text: String, modifier: Modifier = Modifier, isError: Boolean = false, maxLines: Int = Int.MAX_VALUE) {
    Text(
        text,
        fontSize = 14.sp,
        color = if (isError) ImmichColors.Error else ImmichColors.TextSecondary,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * Decides which row of a freshly shown page takes focus: the one called [restoreKey] (the row the user came from, when
 * they come back), otherwise [defaultKey]. Put [modifier] on every row that can take it.
 */
@Stable
class PageFocus internal constructor(private val target: String) {
    private val requester = FocusRequester()

    fun modifier(key: String): Modifier = if (key == target) Modifier.focusRequester(requester) else Modifier

    internal suspend fun request() {
        requester.requestFocusWhenReady()
    }
}

@Composable
internal fun rememberPageFocus(restoreKey: String?, defaultKey: String, keys: Collection<String>): PageFocus {
    val focus = remember { PageFocus(if (restoreKey != null && restoreKey in keys) restoreKey else defaultKey) }
    LaunchedEffect(focus) { focus.request() }
    return focus
}
