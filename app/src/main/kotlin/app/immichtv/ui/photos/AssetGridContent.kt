package app.immichtv.ui.photos

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.BuildConfig
import app.immichtv.core.data.AssetListSnapshot
import app.immichtv.core.data.AssetSource
import app.immichtv.core.data.TimelineState
import app.immichtv.core.media.MediaUrls
import app.immichtv.di.AssetSourceRegistry
import app.immichtv.di.SessionServices
import app.immichtv.ui.common.Formatters
import app.immichtv.ui.common.toTile
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.components.PhotoGrid
import app.immichtv.ui.selection.SelectionHost
import app.immichtv.ui.selection.SelectionPanel
import app.immichtv.ui.selection.SelectionViewModel
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors
import app.immichtv.ui.viewer.ViewerContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map

/**
 * The grid used by every photo list (timeline, album, person, place, search, ...): optional
 * year/month jump chips for timeline sources, the dense tile grid, a date label that follows the
 * focused tile, and loading / error / empty states. Focus is restored to the last viewed item.
 *
 * Performance: the focused position changes on every D-pad press while the grid itself must not be
 * recomposed for it (that rebuilds every visible tile). So it lives in a [IntState] that only the
 * small leaf composables [ActiveChips] and [FocusedDate] read.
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
    /** Passing the session services turns on multi-select (hold OK or press Menu on a photo) with bulk actions. */
    services: SessionServices? = null,
) {
    val snapshotState = source.snapshot.collectAsStateWithLifecycle()
    val snapshot by snapshotState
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

    val focusedIndex = remember(source.key) { mutableIntStateOf(startIndex) }
    // Where to put focus: the start position or a chip jump target.
    var focusTarget by remember(source.key) { mutableStateOf<Int?>(startIndex) }

    val selectionModel: SelectionViewModel? = if (BuildConfig.MANAGE_ENABLED && services != null) {
        viewModel(
            key = "selection:${source.key}",
            factory = viewModelFactory {
                initializer { SelectionViewModel(services, ViewerContext.fromSourceKey(source.key), source) }
            },
        )
    } else {
        null
    }
    val selection = selectionModel?.selection
    val selecting = selection?.active == true
    val selectionPanel by (selectionModel?.panel ?: remember { MutableStateFlow(SelectionPanel.None) }).collectAsStateWithLifecycle()
    // Back leaves selection mode first (a panel handles its own Back).
    BackHandler(enabled = selecting && selectionPanel == SelectionPanel.None) { selection?.clear() }

    LaunchedEffect(gridState, source) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo }
            .map { visible -> if (visible.isEmpty()) null else visible.first().index to visible.last().index }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { (first, last) -> source.ensure(first, last) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (selectionModel == null) {
                    Modifier
                } else {
                    // Menu starts selection mode on the focused photo, or opens the actions for the picked ones.
                    Modifier.onPreviewKeyEvent { event ->
                        if (event.key != Key.Menu) return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyDown) {
                            if (selectionModel.selection.active) {
                                selectionModel.showPanel(SelectionPanel.Actions)
                            } else {
                                snapshotState.value.itemAt(focusedIndex.intValue)?.let(selectionModel.selection::select)
                            }
                        }
                        true
                    }
                },
            ),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (chips.isNotEmpty() && timeline != null) {
                ActiveChips(
                    chips = chips,
                    timeline = timeline,
                    focusedIndex = focusedIndex,
                    onJump = { bucket -> focusTarget = timeline.startOf(bucket) },
                )
            } else if (timeline != null) {
                Box(Modifier.height(36.dp))
            }

            Box(modifier = Modifier.weight(1f)) {
                when {
                    snapshot.total > 0 -> PhotoGrid(
                        count = snapshot.total,
                        tileAt = { index -> snapshotState.value.itemAt(index)?.toTile(media) },
                        modifier = Modifier.fillMaxSize(),
                        state = gridState,
                        columns = columns,
                        focusIndex = focusTarget,
                        onFocusIndexConsumed = { focusTarget = null },
                        onTileFocused = { index ->
                            focusedIndex.intValue = index
                            registry.setLastIndex(source.key, index)
                        },
                        onTileClick = { index ->
                            if (selectionModel != null && selectionModel.selection.active) {
                                snapshotState.value.itemAt(index)?.let(selectionModel.selection::toggle)
                            } else {
                                onOpenViewer(source.key, index)
                            }
                        },
                        selection = selection,
                        onTileLongPress = selectionModel?.let { model ->
                            { index -> snapshotState.value.itemAt(index)?.let(model.selection::select) }
                        },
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

        if (showDate && !selecting) FocusedDate(snapshotState, focusedIndex, Modifier.align(Alignment.BottomStart))

        if (selectionModel != null) {
            SelectionHost(
                viewModel = selectionModel,
                media = media,
                onPanelClosed = { focusTarget = focusedIndex.intValue },
            )
        }
    }
}

/** The year/month chips with the period of the focused photo highlighted; recomposes only when that period changes. */
@Composable
private fun ActiveChips(
    chips: List<YearChip>,
    timeline: TimelineState,
    focusedIndex: IntState,
    onJump: (bucketIndex: Int) -> Unit,
) {
    val period by remember(timeline) {
        derivedStateOf {
            val key = timeline.bucketAt(focusedIndex.intValue)?.key
            val year = key?.take(4)?.toIntOrNull()
            val month = key?.takeIf { it.length >= 7 }?.substring(5, 7)?.toIntOrNull()
            year to month
        }
    }
    TimelineChips(chips = chips, activeYear = period.first, activeMonth = period.second, onJump = onJump)
}

/** The date of the focused photo, bottom-left over a soft scrim; recomposes only when the date text changes. */
@Composable
private fun FocusedDate(snapshotState: State<AssetListSnapshot>, focusedIndex: IntState, modifier: Modifier = Modifier) {
    val dateText by remember(snapshotState) {
        derivedStateOf { Formatters.date(snapshotState.value.itemAt(focusedIndex.intValue)?.takenAt) }
    }
    val text = dateText ?: return
    Box(modifier = modifier.fillMaxWidth().height(56.dp)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))),
        )
        Text(
            text = text,
            fontSize = 16.sp,
            color = ImmichColors.TextPrimary,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = Dimens.ScreenPaddingHorizontal, bottom = 10.dp),
        )
    }
}
