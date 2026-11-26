package app.immichtv.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.selection.SelectionState

/**
 * A dense, caption-less photo grid. [count] is the total number of items (known up front for the
 * timeline); [tileAt] returns null for items that are not loaded yet.
 *
 * To move focus programmatically (jump to a month, restore the position after the viewer closes)
 * set [focusIndex]: the grid scrolls there, focuses the tile and calls [onFocusIndexConsumed].
 * [firstItemFocus], when given, is attached to the first tile so a screen can claim initial focus.
 */
@Composable
fun PhotoGrid(
    count: Int,
    tileAt: (Int) -> TileUi?,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    columns: Int = Dimens.PhotoGridColumns,
    contentPadding: PaddingValues = PaddingValues(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 8.dp),
    firstItemFocus: FocusRequester? = null,
    focusIndex: Int? = null,
    onFocusIndexConsumed: () -> Unit = {},
    onTileFocused: (Int) -> Unit = {},
    onTileClick: (Int) -> Unit = {},
    /** When set, tiles show a check circle in selection mode and holding OK calls this. */
    selection: SelectionState? = null,
    onTileLongPress: ((Int) -> Unit)? = null,
) {
    val targetFocus = remember { FocusRequester() }
    val target = focusIndex?.takeIf { count > 0 }?.coerceIn(0, count - 1)
    LaunchedEffect(target) {
        if (target != null) {
            state.scrollToItem(target)
            // The tile is composed on the next frame(s); retry a few times before giving up.
            repeat(4) {
                withFrameNanos { }
                if (runCatching { targetFocus.requestFocus() }.getOrDefault(false)) {
                    onFocusIndexConsumed()
                    return@LaunchedEffect
                }
            }
            onFocusIndexConsumed()
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = state,
        modifier = modifier,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(Dimens.GridSpacing),
        verticalArrangement = Arrangement.spacedBy(Dimens.GridSpacing),
    ) {
        items(count = count, key = { it }, contentType = { 0 }) { index ->
            val focusModifier = when {
                index == target -> Modifier.focusRequester(targetFocus)
                index == 0 && firstItemFocus != null -> Modifier.focusRequester(firstItemFocus)
                else -> Modifier
            }
            val tile = tileAt(index)
            PhotoTile(
                tile = tile,
                modifier = focusModifier,
                selected = if (selection != null && selection.active && tile != null) selection.isSelected(tile.id) else null,
                onFocused = { onTileFocused(index) },
                onLongPress = onTileLongPress?.let { handler -> { handler(index) } },
                onClick = { onTileClick(index) },
            )
        }
    }
}
