package app.immichtv.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import app.immichtv.ui.theme.Dimens

/**
 * A dense, caption-less photo grid. [count] is the total number of items (known up front for the
 * timeline); [tileAt] returns null for items that are not loaded yet. [firstItemFocus], when given,
 * is attached to the first tile so a screen can claim initial focus.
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
    onTileFocused: (Int) -> Unit = {},
    onTileClick: (Int) -> Unit = {},
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = state,
        modifier = modifier,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(Dimens.GridSpacing),
        verticalArrangement = Arrangement.spacedBy(Dimens.GridSpacing),
    ) {
        items(count = count, key = { it }, contentType = { 0 }) { index ->
            PhotoTile(
                tile = tileAt(index),
                modifier = if (index == 0 && firstItemFocus != null) Modifier.focusRequester(firstItemFocus) else Modifier,
                onFocused = { onTileFocused(index) },
                onClick = { onTileClick(index) },
            )
        }
    }
}
