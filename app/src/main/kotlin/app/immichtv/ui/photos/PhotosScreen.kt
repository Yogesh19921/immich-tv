package app.immichtv.ui.photos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.immichtv.R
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
import java.text.NumberFormat

/**
 * The full timeline: a dense 8-column grid of every photo and video, a year/month jump bar and a
 * date label that follows the focused tile (the Amazon Photos "Your Photos" layout).
 */
@Composable
fun PhotosScreen(
    viewModel: PhotosViewModel,
    registry: AssetSourceRegistry,
    onOpenViewer: (sourceKey: String, index: Int) -> Unit,
) {
    val source = viewModel.source
    val state by source.timeline.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()
    val chips = remember(state.buckets) { buildYearChips(state.buckets) }
    val media = viewModel.client.media

    var focusedIndex by remember { mutableIntStateOf(registry.lastIndex(PhotosViewModel.KEY)) }
    // Where to put focus: the last position (restored after the viewer closes) or a chip jump target.
    var focusTarget by remember { mutableStateOf<Int?>(registry.lastIndex(PhotosViewModel.KEY)) }

    LaunchedEffect(gridState, source) {
        androidx.compose.runtime.snapshotFlow { gridState.layoutInfo.visibleItemsInfo }
            .map { visible -> if (visible.isEmpty()) null else visible.first().index to visible.last().index }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { (first, last) -> source.ensure(first, last) }
    }

    val focusedItem = state.itemAt(focusedIndex)
    val focusedKey = state.bucketAt(focusedIndex)?.key
    val activeYear = focusedKey?.take(4)?.toIntOrNull()
    val activeMonth = focusedKey?.takeIf { it.length >= 7 }?.substring(5, 7)?.toIntOrNull()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(ImmichColors.BackgroundTop, ImmichColors.Background))),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(top = Dimens.ScreenPaddingVertical)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPaddingHorizontal),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(stringResource(R.string.photos_title), style = MaterialTheme.typography.headlineMedium)
                if (state.total > 0) {
                    Text(
                        text = stringResource(R.string.items_count, NumberFormat.getInstance().format(state.total)),
                        style = MaterialTheme.typography.titleMedium,
                        color = ImmichColors.TextSecondary,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
            }
            if (chips.isNotEmpty()) {
                TimelineChips(
                    chips = chips,
                    activeYear = activeYear,
                    activeMonth = activeMonth,
                    onJump = { bucket -> focusTarget = state.startOf(bucket) },
                    modifier = Modifier.padding(top = 4.dp),
                )
            } else {
                Box(Modifier.height(36.dp))
            }

            Box(modifier = Modifier.weight(1f)) {
                when {
                    state.total > 0 -> PhotoGrid(
                        count = state.total,
                        tileAt = { index -> state.itemAt(index)?.toTile(media) },
                        modifier = Modifier.fillMaxSize(),
                        state = gridState,
                        focusIndex = focusTarget,
                        onFocusIndexConsumed = { focusTarget = null },
                        onTileFocused = { index ->
                            focusedIndex = index
                            registry.setLastIndex(PhotosViewModel.KEY, index)
                        },
                        onTileClick = { index -> onOpenViewer(PhotosViewModel.KEY, index) },
                    )
                    state.error != null -> MessageState(
                        message = stringResource(R.string.error_loading),
                        modifier = Modifier.fillMaxSize(),
                        actionLabel = stringResource(R.string.retry),
                        onAction = viewModel::refresh,
                    )
                    state.loading -> LoadingState(Modifier.fillMaxSize())
                    else -> MessageState(stringResource(R.string.photos_empty), Modifier.fillMaxSize())
                }
            }
        }

        // Date of the focused photo, bottom-left, over a soft scrim.
        val dateText = Formatters.date(focusedItem?.takenAt)
        if (dateText != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))),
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
