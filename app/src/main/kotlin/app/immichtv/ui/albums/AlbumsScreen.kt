package app.immichtv.ui.albums

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.immichtv.R
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.media.ImageSize
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.common.Load
import app.immichtv.ui.common.LoadContent
import app.immichtv.ui.common.countLabel
import app.immichtv.ui.components.AlbumCard
import app.immichtv.ui.components.FocusGrid
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.components.TopLevelScaffold
import app.immichtv.ui.components.TopTab
import app.immichtv.ui.theme.Dimens

/** The Albums tab: a grid of album covers with name and item count. */
@Composable
fun AlbumsScreen(
    state: Load<List<AlbumItem>>,
    media: MediaUrls,
    onRetry: () -> Unit,
    onTab: (TopTab) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
) {
    val albums = (state as? Load.Loaded)?.value
    TopLevelScaffold(
        selected = TopTab.Albums,
        onTab = onTab,
        onSearch = onSearch,
        onSettings = onSettings,
        trailingText = albums?.takeIf { it.isNotEmpty() }?.let { countLabel(R.plurals.immich_albums_count, it.size) },
    ) {
        LoadContent(state, onRetry, stringResource(R.string.error_loading), stringResource(R.string.retry)) { list ->
            if (list.isEmpty()) {
                MessageState(stringResource(R.string.immich_no_albums_yet), Modifier)
            } else {
                FocusGrid(
                    items = list,
                    keyOf = { it.id },
                    columns = 5,
                    verticalSpacing = 12.dp,
                    contentPadding = PaddingValues(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 10.dp),
                ) { album, focus ->
                    AlbumCard(
                        coverUrl = album.coverAssetId?.let { media.thumbnail(it, ImageSize.THUMBNAIL) },
                        name = album.name,
                        countText = countLabel(R.plurals.immich_items_count, album.assetCount),
                        width = 164.dp,
                        modifier = focus,
                        onClick = { onOpenAlbum(album) },
                    )
                }
            }
        }
    }
}
