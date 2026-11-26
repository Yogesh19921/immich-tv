package app.immichtv.ui.places

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.immichtv.R
import app.immichtv.core.data.PlaceItem
import app.immichtv.core.media.ImageSize
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.common.Load
import app.immichtv.ui.common.LoadContent
import app.immichtv.ui.common.countLabel
import app.immichtv.ui.components.FocusGrid
import app.immichtv.ui.components.ImageCard
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.components.TopLevelScaffold
import app.immichtv.ui.components.TopTab
import app.immichtv.ui.theme.Dimens

/** The Places tab: one card per city with a representative photo. */
@Composable
fun PlacesScreen(
    state: Load<List<PlaceItem>>,
    media: MediaUrls,
    onRetry: () -> Unit,
    onTab: (TopTab) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onOpenPlace: (PlaceItem) -> Unit,
) {
    val places = (state as? Load.Loaded)?.value
    TopLevelScaffold(
        selected = TopTab.Places,
        onTab = onTab,
        onSearch = onSearch,
        onSettings = onSettings,
        trailingText = places?.takeIf { it.isNotEmpty() }?.let { countLabel(R.plurals.immich_places_count, it.size) },
    ) {
        LoadContent(state, onRetry, stringResource(R.string.error_loading), stringResource(R.string.retry)) { list ->
            if (list.isEmpty()) {
                MessageState(stringResource(R.string.immich_no_places), Modifier)
            } else {
                FocusGrid(
                    items = list,
                    keyOf = { it.city },
                    columns = 5,
                    contentPadding = PaddingValues(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 10.dp),
                ) { place, focus ->
                    ImageCard(
                        imageUrl = media.thumbnail(place.cover.id, ImageSize.THUMBNAIL),
                        thumbHash = place.cover.thumbHash,
                        width = 164.dp,
                        aspect = Dimens.PhotoTileAspect,
                        caption = place.city,
                        subCaption = place.country,
                        modifier = focus,
                        onClick = { onOpenPlace(place) },
                    )
                }
            }
        }
    }
}
