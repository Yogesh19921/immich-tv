package app.immichtv.ui.photos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.AssetSource
import app.immichtv.core.data.TimelineState
import app.immichtv.core.media.MediaUrls
import app.immichtv.di.AssetSourceRegistry
import app.immichtv.ui.common.Formatters
import app.immichtv.ui.common.toTile
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.components.PhotoGrid
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map

/**
 * The grid used by every photo list (timeline, album, person, place, search, ...): optional
 * year/month jump chips for timeline sources, the dense tile grid, a date label that follows the
 * focused tile, and loading / error / empty states. Focus is restored to the last viewed item.
 */
@Composable
fun AssetGridContent(
    source: AssetSource,
    media: MediaUrls,
    registry: AssetSourceRegistry,
    columns: Int,
    onOpenViewer: (sourceKey: String, index: Int) -> Unit,
    onRetry: () -> Unit,
    emptyText: String,
    modifier: Modifier = Modifier,
    showDate: Boolean = true,
) {
    val snapshot by source.snapshot.collectAsStateWithLifecycle()
    val timeline = snapshot as? TimelineState
    val gridState = rememberLazyGridState()
    val chips = remember(timeline?.buckets) { timeline?.let { buildYearChips(it.buckets) }.orEmpty() }

    // A fresh arrival starts at the top; coming back from the viewer (the saved flag survives the
    // navigation round trip) puts focus on the photo that was last looked at.
    val resumed = rememberSaveable { mutableStateOf(false) }
    val startIndex = remember(source.key) {
        if (resumed.value) {
            registry.lastIndex(source.key)
        } else {
            registry.setLastIndex(source.key, 0)
            0
        }
    }
    LaunchedEffect(Unit) { resumed.value = true }

    var focusedIndex by remember(source.key) { mutableIntStateOf(startIndex) }
    // Where to put focus: the start position or a chip jump target.
    var focusTarget by remember(source.key) { mutableStateOf<Int?>(startIndex) }

    LaunchedEffect(gridState, source) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo }
            .map { visible -> if (visible.isEmpty()) null else visible.first().index to visible.last().index }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { (first, last) -> source.ensure(first, last) }
    }

    val focusedItem = snapshot.itemAt(focusedIndex)
    val focusedKey = timeline?.bucketAt(focusedIndex)?.key
    val activeYear = focusedKey?.take(4)?.toIntOrNull()
    val activeMonth = focusedKey?.takeIf { it.length >= 7 }?.substring(5, 7)?.toIntOrNull()

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (chips.isNotEmpty() && timeline != null) {
                TimelineChips(
                    chips = chips,
                    activeYear = activeYear,
                    activeMonth = activeMonth,
                    onJump = { bucket -> focusTarget = timeline.startOf(bucket) },
                )
            } else if (timeline != null) {
                Box(Modifier.height(36.dp))
            }

            Box(modifier = Modifier.weight(1f)) {
                when {
                    snapshot.total > 0 -> PhotoGrid(
                        count = snapshot.total,
                        tileAt = { index -> snapshot.itemAt(index)?.toTile(media) },
                        modifier = Modifier.fillMaxSize(),
                        state = gridState,
                        columns = columns,
                        focusIndex = focusTarget,
                        onFocusIndexConsumed = { focusTarget = null },
                        onTileFocused = { index ->
                            focusedIndex = index
                            registry.setLastIndex(source.key, index)
                        },
                        onTileClick = { index -> onOpenViewer(source.key, index) },
                    )
                    snapshot.error != null -> MessageState(
                        message = stringResource(R.string.error_loading),
                        modifier = Modifier.fillMaxSize(),
                        actionLabel = stringResource(R.string.retry),
                        onAction = onRetry,
                    )
                    snapshot.loading -> LoadingState(Modifier.fillMaxSize())
                    else -> MessageState(emptyText, Modifier.fillMaxSize())
                }
            }
        }

        // Date of the focused photo, bottom-left, over a soft scrim.
        val dateText = if (showDate) Formatters.date(focusedItem?.takenAt) else null
        if (dateText != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(56.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))),
            )
            Text(
                text = dateText,
                fontSize = 16.sp,
                color = ImmichColors.TextPrimary,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = Dimens.ScreenPaddingHorizontal, bottom = 10.dp),
            )
        }
    }
}
