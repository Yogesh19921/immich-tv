package app.immichtv.ui.search

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.AssetItem
import app.immichtv.core.data.AssetListSnapshot
import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.PlaceItem
import app.immichtv.core.data.search.FilterKind
import app.immichtv.core.data.search.SearchFilters
import app.immichtv.core.data.search.SearchMode
import app.immichtv.core.media.ImageSize
import app.immichtv.core.media.MediaUrls
import app.immichtv.di.AppSettings
import app.immichtv.di.AssetSourceRegistry
import app.immichtv.di.SessionServices
import app.immichtv.ui.common.countLabel
import app.immichtv.ui.components.ContentRow
import app.immichtv.ui.components.ImageCard
import app.immichtv.ui.components.PanelOverlay
import app.immichtv.ui.components.PersonCard
import app.immichtv.ui.components.TopLevelScaffold
import app.immichtv.ui.components.TopTab
import app.immichtv.ui.components.TvTextField
import app.immichtv.ui.components.requestFocusWhenReady
import app.immichtv.ui.photos.AssetGridContent
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Search: free text (smart, file name, description or OCR) plus filters, and a photo grid of the results.
 *
 * From the top: the text field and Search button, the modes the text can be matched in, and a chip per filter (each opens a
 * side panel; a set filter shows its selection and a clear button). Below is the result grid, or, before anything was
 * searched, the recent searches and an explore block of people and places that start a search when picked.
 *
 * Focus starts in the text field (Select opens the on-screen keyboard); when a search delivers results it moves to the first
 * photo, and Up from the first row leads back to the chips. Back closes an open panel first and then leaves the screen.
 */
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    services: SessionServices,
    registry: AssetSourceRegistry,
    settings: AppSettings,
    columns: Int,
    onTab: (TopTab) -> Unit,
    onSettings: () -> Unit,
    onOpenViewer: (sourceKey: String, index: Int) -> Unit,
) {
    val mode by viewModel.mode.collectAsStateWithLifecycle()
    val modes by viewModel.modes.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val panel by viewModel.panel.collectAsStateWithLifecycle()
    val explore by viewModel.explore.collectAsStateWithLifecycle()
    val recents by settings.recentSearches.collectAsStateWithLifecycle()

    // While a filter panel is open the grid keeps showing what it showed: a search finishing in the meantime would pull
    // focus to its first photo, behind the panel.
    var shown by remember { mutableStateOf(results) }
    LaunchedEffect(results, panel) { if (panel == null) shown = results }

    val fieldFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (results == null) fieldFocus.requestFocusWhenReady() }

    val chipFocus = remember { FilterKind.entries.associateWith { FocusRequester() } }
    val lastPanel = remember { arrayOfNulls<FilterKind>(1) }
    panel?.let { lastPanel[0] = it }

    val source = shown
    val snapshot by (source?.snapshot ?: NoResultsFlow).collectAsStateWithLifecycle()
    val countText = if (snapshot.total > 0) countLabel(R.plurals.immich_items_count, snapshot.total, snapshot.hasMore) else null

    Box(modifier = Modifier.fillMaxSize()) {
        TopLevelScaffold(selected = null, onTab = onTab, onSearch = {}, onSettings = onSettings, trailingText = countText) {
            SearchHeader(
                query = viewModel.query,
                onQueryChange = viewModel::setQuery,
                onSubmit = { viewModel.submit() },
                mode = mode,
                modes = modes,
                onMode = viewModel::setMode,
                filters = filters,
                onOpenFilter = viewModel::openPanel,
                onClearFilter = viewModel::clearFilter,
                onClearFilters = viewModel::clearAllFilters,
                fieldFocus = fieldFocus,
                chipFocus = chipFocus,
            )
            if (source != null) {
                key(source.key) {
                    AssetGridContent(
                        source = source,
                        media = services.media,
                        registry = registry,
                        columns = columns,
                        onOpenViewer = onOpenViewer,
                        onRetry = viewModel::retry,
                        emptyText = stringResource(R.string.immich_search_no_result),
                        services = services,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                IdleContent(
                    recents = recents,
                    explore = explore,
                    media = services.media,
                    showHint = mode == SearchMode.SMART,
                    onRecent = { viewModel.submit(it) },
                    onClearRecents = settings::clearRecentSearches,
                    onPerson = viewModel::searchPerson,
                    onPlace = viewModel::searchPlace,
                )
            }
        }
        PanelOverlay(
            visible = panel != null,
            onDismiss = viewModel::closePanel,
            returnFocusTo = lastPanel[0]?.let { chipFocus.getValue(it) },
        ) {
            FilterPanel(kind = panel ?: lastPanel[0] ?: FilterKind.PEOPLE, viewModel = viewModel, media = services.media)
        }
    }
}

@Composable
private fun SearchHeader(
    query: StateFlow<String>,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    mode: SearchMode,
    modes: List<SearchMode>,
    onMode: (SearchMode) -> Unit,
    filters: SearchFilters,
    onOpenFilter: (FilterKind) -> Unit,
    onClearFilter: (FilterKind) -> Unit,
    onClearFilters: () -> Unit,
    fieldFocus: FocusRequester,
    chipFocus: Map<FilterKind, FocusRequester>,
) {
    // Read here, not in the screen: a keystroke then recomposes the header only, not the result grid.
    val text by query.collectAsStateWithLifecycle()
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        TvTextField(
            label = stringResource(R.string.immich_search_your_photos),
            value = text,
            onValueChange = onQueryChange,
            placeholder = modeHint(mode),
            imeAction = ImeAction.Search,
            onImeAction = onSubmit,
            modifier = Modifier.weight(1f).focusRequester(fieldFocus),
        )
        Button(
            onClick = onSubmit,
            colors = ButtonDefaults.colors(
                containerColor = ImmichColors.Primary,
                contentColor = ImmichColors.OnPrimary,
                focusedContainerColor = ImmichColors.TextPrimary,
                focusedContentColor = ImmichColors.OnPrimary,
            ),
            modifier = Modifier.width(130.dp),
        ) { Text(stringResource(R.string.immich_search)) }
    }
    if (modes.size > 1) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            modes.forEach { candidate -> Pill(text = modeLabel(candidate), selected = candidate == mode, onClick = { onMode(candidate) }) }
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterKind.entries.forEach { kind ->
            FilterChip(
                label = filterLabel(kind),
                summary = filterSummary(kind, filters),
                onClick = { onOpenFilter(kind) },
                onClear = { onClearFilter(kind) },
                pillFocus = chipFocus.getValue(kind),
            )
        }
        if (!filters.isEmpty) Pill(text = stringResource(R.string.search_clear_filters), onClick = onClearFilters)
    }
}

/** Before anything was searched: the recent searches, then the people and places that start a search when picked. */
@Composable
private fun IdleContent(
    recents: List<String>,
    explore: Explore,
    media: MediaUrls,
    showHint: Boolean,
    onRecent: (String) -> Unit,
    onClearRecents: () -> Unit,
    onPerson: (PersonItem) -> Unit,
    onPlace: (PlaceItem) -> Unit,
) {
    val unknown = stringResource(R.string.immich_unknown)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (recents.isNotEmpty()) {
            item(key = "recents") {
                ContentRow(title = stringResource(R.string.immich_recent_searches)) {
                    items(recents, key = { "recent:$it" }) { text -> Pill(text = text, onClick = { onRecent(text) }) }
                    item(key = "clear") { Pill(text = stringResource(R.string.immich_clear_all_recent_searches), onClick = onClearRecents) }
                }
            }
        }
        if (explore.people.isNotEmpty()) {
            item(key = "people") {
                ContentRow(title = stringResource(R.string.immich_people)) {
                    items(explore.people, key = { it.id }) { person ->
                        PersonCard(
                            faceUrl = media.personThumbnail(person.id),
                            name = person.name.ifBlank { unknown },
                            size = 72.dp,
                            onClick = { onPerson(person) },
                        )
                    }
                }
            }
        }
        if (explore.places.isNotEmpty()) {
            item(key = "places") {
                ContentRow(title = stringResource(R.string.immich_places)) {
                    itemsIndexed(explore.places, key = { index, place -> "$index|${place.city}|${place.country}" }) { _, place ->
                        ImageCard(
                            imageUrl = media.thumbnail(place.cover.id, ImageSize.THUMBNAIL),
                            thumbHash = place.cover.thumbHash,
                            width = 150.dp,
                            aspect = Dimens.PhotoTileAspect,
                            caption = place.city,
                            subCaption = place.country,
                            onClick = { onPlace(place) },
                        )
                    }
                }
            }
        }
        if (showHint && recents.isEmpty() && explore.people.isEmpty() && explore.places.isEmpty()) {
            item(key = "hint") {
                Text(
                    stringResource(R.string.immich_search_by_context_example),
                    fontSize = 15.sp,
                    color = ImmichColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPaddingHorizontal),
                )
            }
        }
    }
}

private object NoResults : AssetListSnapshot {
    override val total: Int = 0
    override val loading: Boolean = false
    override val error: String? = null
    override fun itemAt(index: Int): AssetItem? = null
}

private val NoResultsFlow: StateFlow<AssetListSnapshot> = MutableStateFlow(NoResults)
