package app.immichtv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.AlbumItem
import app.immichtv.ui.common.Load
import app.immichtv.ui.common.countLabel
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.ConfirmPanel
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.PanelRow
import app.immichtv.ui.components.SidePanel
import app.immichtv.ui.components.rememberInitialFocus
import app.immichtv.ui.theme.ImmichColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Width of the licenses panel: the text needs more room than the 340 dp of the option lists. */
private val WidePanelWidth = 600.dp

/**
 * Stops D-pad presses in [directions] from leaving the focus group these properties belong to. Only presses are
 * stopped: `FocusRequester.requestFocus()` asks with the direction Enter and still gets out, which the screen needs to
 * hand focus from the categories to the pane and the other way round, and to return it when a panel closes.
 */
internal fun FocusProperties.stopDpadExit(up: Boolean = false, down: Boolean = false, left: Boolean = false, right: Boolean = false) {
    onExit = {
        val stop = when (requestedFocusDirection) {
            FocusDirection.Up -> up
            FocusDirection.Down -> down
            FocusDirection.Left -> left
            FocusDirection.Right -> right
            else -> false
        }
        if (stop) cancelFocusChange()
    }
}

/**
 * Keeps D-pad focus inside a panel. The settings underneath stay composed (and focusable) behind the dimmed backdrop,
 * and a Left press in a right-hand panel would otherwise hop onto them.
 */
@Composable
internal fun FocusTrap(content: @Composable () -> Unit) {
    Box(modifier = Modifier.focusProperties { stopDpadExit(up = true, down = true, left = true, right = true) }.focusGroup()) {
        content()
    }
}

/** The options of a choice row, the current one ticked and focused. */
@Composable
internal fun ChoicePanel(row: SettingsRow.Choice, onPick: (Int) -> Unit) {
    val current = rememberInitialFocus()
    SidePanel(row.label.resolve()) {
        row.options.forEachIndexed { index, option ->
            val isCurrent = index == row.selected
            PanelRow(
                label = option.resolve(),
                icon = if (isCurrent) AppIcons.Check else SettingsIcons.Blank,
                onClick = { onPick(index) },
                modifier = if (isCurrent) Modifier.focusRequester(current) else Modifier,
            )
        }
    }
}

/** The albums the screensaver can play, the current one ticked and focused. */
@Composable
internal fun AlbumPanel(
    albums: Load<List<AlbumItem>>,
    selectedId: String?,
    onPick: (AlbumItem) -> Unit,
    onRetry: () -> Unit,
) {
    SidePanel(stringResource(R.string.immich_select_album)) {
        when (albums) {
            Load.Loading -> FocusHolder { LoadingState() }
            Load.Failed -> FailedAlbums(onRetry)
            is Load.Loaded -> if (albums.value.isEmpty()) {
                FocusHolder {
                    Text(stringResource(R.string.immich_no_albums_found), fontSize = 16.sp, color = ImmichColors.TextSecondary)
                }
            } else {
                AlbumList(albums.value, selectedId, onPick)
            }
        }
    }
}

@Composable
private fun AlbumList(albums: List<AlbumItem>, selectedId: String?, onPick: (AlbumItem) -> Unit) {
    val selectedIndex = albums.indexOfFirst { it.id == selectedId }
    val focusIndex = selectedIndex.coerceAtLeast(0)
    // The row to focus must be composed, so start the list a little above it.
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (focusIndex - 2).coerceAtLeast(0))
    val initial = rememberInitialFocus()
    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxSize()) {
        itemsIndexed(albums, key = { _, album -> album.id }) { index, album ->
            PanelRow(
                label = album.name.ifBlank { stringResource(R.string.immich_unnamed_album) },
                detail = countLabel(R.plurals.immich_items_count, album.assetCount),
                icon = if (album.id == selectedId) AppIcons.Check else SettingsIcons.Blank,
                onClick = { onPick(album) },
                modifier = if (index == focusIndex) Modifier.focusRequester(initial) else Modifier,
            )
        }
    }
}

@Composable
private fun FailedAlbums(onRetry: () -> Unit) {
    val retry = rememberInitialFocus()
    Text(
        stringResource(R.string.immich_error_loading_albums),
        fontSize = 15.sp,
        color = ImmichColors.TextSecondary,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
    )
    PanelRow(
        label = stringResource(R.string.immich_retry),
        icon = AppIcons.Restore,
        onClick = onRetry,
        modifier = Modifier.focusRequester(retry),
    )
}

/** Holds focus while a panel has nothing to select yet, so that it does not slip away behind the panel. */
@Composable
private fun FocusHolder(content: @Composable () -> Unit) {
    val focus = rememberInitialFocus()
    Box(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp).focusRequester(focus).focusable(),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** "Are you sure?" for signing out, then a spinner until the session is gone. */
@Composable
internal fun SignOutPanel(signingOut: Boolean, onConfirm: () -> Unit, onCancel: () -> Unit) {
    if (signingOut) {
        SidePanel(stringResource(R.string.immich_sign_out)) { FocusHolder { LoadingState() } }
    } else {
        ConfirmPanel(
            title = stringResource(R.string.immich_sign_out),
            message = stringResource(R.string.immich_app_bar_signout_dialog_content),
            confirmLabel = stringResource(R.string.immich_sign_out),
            onConfirm = onConfirm,
            onCancel = onCancel,
            confirmIcon = SettingsIcons.Logout,
        )
    }
}

/** The open-source notices (`res/raw/notice.txt`) as a list of paragraphs; the D-pad steps through them to scroll. */
@Composable
internal fun LicensesPanel() {
    val resources = LocalResources.current
    val entries by produceState<List<NoticeEntry>?>(initialValue = null) {
        value = withContext(Dispatchers.IO) {
            runCatching { NoticeParser.parse(resources.openRawResource(R.raw.notice).bufferedReader().use { it.readText() }) }
                .getOrDefault(emptyList())
        }
    }
    WidePanel(stringResource(R.string.immich_licenses)) {
        when (val loaded = entries) {
            null -> FocusHolder { LoadingState() }
            else -> if (loaded.isEmpty()) {
                FocusHolder {
                    Text(stringResource(R.string.settings_licenses_unavailable), fontSize = 16.sp, color = ImmichColors.TextSecondary)
                }
            } else {
                val first = rememberInitialFocus()
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(loaded) { index, entry ->
                        NoticeView(entry, if (index == 0) Modifier.focusRequester(first) else Modifier)
                    }
                }
            }
        }
    }
}

@Composable
private fun WidePanel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(WidePanelWidth)
            .background(ImmichColors.Surface.copy(alpha = 0.97f))
            .padding(start = 20.dp, end = 14.dp, top = 24.dp, bottom = 16.dp),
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

/** A paragraph under its heading; only the paragraph takes focus. */
@Composable
private fun NoticeView(entry: NoticeEntry, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Column(modifier = Modifier.fillMaxWidth()) {
        entry.heading?.let {
            Text(
                it,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = ImmichColors.Primary,
                modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 4.dp),
            )
        }
        Text(
            entry.text,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            color = ImmichColors.TextPrimary,
            modifier = modifier
                .fillMaxWidth()
                .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.Transparent, shape)
                .then(if (focused) Modifier.border(2.dp, ImmichColors.FocusOutline, shape) else Modifier)
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}
