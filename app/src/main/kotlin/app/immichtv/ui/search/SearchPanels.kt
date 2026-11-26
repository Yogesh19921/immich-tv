package app.immichtv.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.TagItem
import app.immichtv.core.data.search.ArchiveScope
import app.immichtv.core.data.search.FilterKind
import app.immichtv.core.data.search.SearchCamera
import app.immichtv.core.data.search.SearchDate
import app.immichtv.core.data.search.SearchFilters
import app.immichtv.core.data.search.SearchLocation
import app.immichtv.core.data.search.SearchMediaType
import app.immichtv.core.data.search.Suggestion
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.common.Load
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.SidePanel
import app.immichtv.ui.components.TvTextField
import app.immichtv.ui.components.rememberInitialFocus
import app.immichtv.ui.components.requestFocusWhenReady
import app.immichtv.ui.theme.ImmichColors
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/** Lists longer than this get a text field that narrows them down. */
private const val FILTER_THRESHOLD = 12

/**
 * The panel of one filter, shown over the search screen. Panels that pick one value apply it and close; the people, tags
 * and display options panels stay open until Done or Back. The search runs when the panel has closed with a different
 * selection (see [SearchViewModel.closePanel]).
 */
@Composable
internal fun FilterPanel(kind: FilterKind, viewModel: SearchViewModel, media: MediaUrls) {
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    fun pick(change: (SearchFilters) -> SearchFilters) {
        viewModel.updateFilters(change)
        viewModel.closePanel()
    }
    SidePanel(filterLabel(kind), modifier = Modifier.focusTrap()) {
        when (kind) {
            FilterKind.PEOPLE -> {
                val people by viewModel.people.collectAsStateWithLifecycle()
                PeopleBody(
                    state = people,
                    selected = filters.people,
                    media = media,
                    onToggle = { person -> viewModel.updateFilters { it.togglePerson(person) } },
                    onRetry = viewModel::loadPeople,
                    onDone = viewModel::closePanel,
                )
            }
            FilterKind.TAGS -> {
                LaunchedEffect(Unit) { viewModel.loadTags() }
                val tags by viewModel.tags.collectAsStateWithLifecycle()
                TagsBody(
                    state = tags,
                    selected = filters.tags,
                    onToggle = { tag -> viewModel.updateFilters { it.toggleTag(tag) } },
                    onRetry = viewModel::loadTags,
                    onDone = viewModel::closePanel,
                )
            }
            FilterKind.LOCATION -> LocationBody(filters.location, viewModel::suggestions) { location -> pick { it.copy(location = location) } }
            FilterKind.CAMERA -> CameraBody(filters.camera, viewModel::suggestions) { camera -> pick { it.copy(camera = camera) } }
            FilterKind.DATE -> DateBody(
                current = filters.date,
                years = remember(viewModel) { viewModel.dateYears() },
                monthsOf = viewModel::monthsOf,
            ) { date -> pick { it.copy(date = date) } }
            FilterKind.MEDIA_TYPE -> ChoiceBody(
                labels = listOf(
                    stringResource(R.string.immich_all),
                    stringResource(R.string.immich_photos),
                    stringResource(R.string.immich_videos),
                ),
                selected = filters.mediaType.ordinal,
            ) { index -> pick { it.copy(mediaType = SearchMediaType.entries[index]) } }
            FilterKind.RATING -> ChoiceBody(
                labels = listOf(stringResource(R.string.immich_all)) + (1..MAX_RATING).map { pluralStringResource(R.plurals.immich_rating_count, it, it) },
                selected = filters.rating ?: 0,
            ) { index -> pick { it.copy(rating = index.takeIf { stars -> stars > 0 }) } }
            FilterKind.DISPLAY -> DisplayBody(filters, onChange = viewModel::updateFilters, onDone = viewModel::closePanel)
        }
    }
}

private const val MAX_RATING = 5

/** Keeps the D-pad inside the panel: a key press at its edge does nothing instead of moving focus to the screen behind it. */
@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.focusTrap(): Modifier = focusProperties { exit = { FocusRequester.Cancel } }.focusGroup()

// ---- Multi-select lists --------------------------------------------------------------------

@Composable
private fun ColumnScope.PeopleBody(
    state: Load<List<PersonItem>>,
    selected: List<PersonItem>,
    media: MediaUrls,
    onToggle: (PersonItem) -> Unit,
    onRetry: () -> Unit,
    onDone: () -> Unit,
) {
    when (state) {
        Load.Loading -> PanelLoading()
        Load.Failed -> PanelFailed(onRetry)
        is Load.Loaded -> {
            val unknown = stringResource(R.string.immich_unknown)
            val selectedIds = remember(selected) { selected.mapTo(HashSet()) { it.id } }
            OptionList(
                items = state.value,
                keyOf = { it.id },
                labelOf = { it.name.ifBlank { unknown } },
                initialKey = selected.firstOrNull()?.id,
                header = { DoneRow(onDone) },
            ) { person, focus ->
                OptionRow(
                    label = person.name.ifBlank { unknown },
                    selected = person.id in selectedIds,
                    onClick = { onToggle(person) },
                    modifier = focus,
                    leading = {
                        AsyncImage(
                            model = media.personThumbnail(person.id),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(34.dp).clip(CircleShape).background(ImmichColors.SurfaceVariant),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.TagsBody(
    state: Load<List<TagItem>>,
    selected: List<TagItem>,
    onToggle: (TagItem) -> Unit,
    onRetry: () -> Unit,
    onDone: () -> Unit,
) {
    when (state) {
        Load.Loading -> PanelLoading()
        Load.Failed -> PanelFailed(onRetry)
        is Load.Loaded -> {
            val selectedIds = remember(selected) { selected.mapTo(HashSet()) { it.id } }
            OptionList(
                items = state.value,
                keyOf = { it.id },
                labelOf = { it.value },
                initialKey = selected.firstOrNull()?.id,
                header = { DoneRow(onDone) },
            ) { tag, focus ->
                OptionRow(
                    label = tag.value,
                    selected = tag.id in selectedIds,
                    onClick = { onToggle(tag) },
                    modifier = focus,
                    leading = { RowIcon(AppIcons.Label) },
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.DisplayBody(filters: SearchFilters, onChange: ((SearchFilters) -> SearchFilters) -> Unit, onDone: () -> Unit) {
    val first = rememberInitialFocus()
    OptionRow(
        label = stringResource(R.string.immich_only_favorites),
        selected = filters.favoritesOnly,
        onClick = { onChange { it.copy(favoritesOnly = !it.favoritesOnly) } },
        modifier = Modifier.focusRequester(first),
    )
    OptionRow(
        label = stringResource(R.string.immich_not_in_any_album),
        selected = filters.notInAnyAlbum,
        onClick = { onChange { it.copy(notInAnyAlbum = !it.notInAnyAlbum) } },
    )
    for (scope in listOf(ArchiveScope.INCLUDE, ArchiveScope.ONLY)) {
        OptionRow(
            label = stringResource(archiveLabel(scope)),
            selected = filters.archive == scope,
            onClick = { onChange { it.copy(archive = if (it.archive == scope) ArchiveScope.EXCLUDE else scope) } },
        )
    }
    DoneRow(onDone)
}

// ---- Pick one value ------------------------------------------------------------------------

@Composable
private fun ColumnScope.ChoiceBody(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    val initial = remember { FocusRequester() }
    LaunchedEffect(Unit) { initial.requestFocusWhenReady() }
    labels.forEachIndexed { index, label ->
        OptionRow(
            label = label,
            selected = index == selected,
            onClick = { onPick(index) },
            modifier = if (index == selected) Modifier.focusRequester(initial) else Modifier,
        )
    }
}

/** What picking the row "everything under the parent" of a drill-down level selects. */
private class WholeParent(val label: String, val selected: Boolean, val onPick: () -> Unit)

/** The way down a drill-down picker: what was picked on each level so far (nothing = the first level). */
internal data class PickerPath(val picks: List<String> = emptyList()) {
    val level: Int get() = picks.size

    fun then(pick: String) = PickerPath(picks + pick)

    fun back() = PickerPath(picks.dropLast(1))
}

/** Country, then state, then city: picking a row goes one level down, and the first row of a level selects the whole parent. */
@Composable
private fun ColumnScope.LocationBody(
    current: SearchLocation,
    suggestions: suspend (Suggestion) -> List<String>,
    onPick: (SearchLocation) -> Unit,
) {
    var path by remember { mutableStateOf(PickerPath()) }
    var attempt by remember { mutableIntStateOf(0) }
    BackHandler(enabled = path.level > 0) { path = path.back() }
    val country = path.picks.getOrNull(0)
    val state = path.picks.getOrNull(1)
    // Photos without a state: the cities of the country are listed right after picking it.
    var withoutStates by remember(country) { mutableStateOf(false) }
    val suggestion = when {
        country == null -> Suggestion.Countries
        state == null && !withoutStates -> Suggestion.States(country)
        else -> Suggestion.Cities(country, state)
    }
    val loaded = rememberSuggestions(suggestion, suggestions, attempt)
    if (suggestion is Suggestion.States && loaded is Load.Loaded && loaded.value.isEmpty()) {
        LaunchedEffect(country) { withoutStates = true }
    }
    if (country != null) Breadcrumb(path.picks.joinToString(" › ") { it.trim() })
    DrillBody(
        load = loaded,
        listKey = suggestion,
        onRetry = { attempt++ },
        whole = country?.let { c ->
            val parent = state ?: c
            WholeParent(parent, selected = current == SearchLocation(country = c, state = state)) { onPick(SearchLocation(country = c, state = state)) }
        },
        selectedValue = when (suggestion) {
            Suggestion.Countries -> current.country
            is Suggestion.States -> current.state.takeIf { current.country == suggestion.country }
            else -> current.city.takeIf { current.country == country }
        },
        chevron = suggestion == Suggestion.Countries || suggestion is Suggestion.States,
    ) { value ->
        when {
            country == null || (state == null && !withoutStates) -> path = path.then(value)
            else -> onPick(SearchLocation(country = country, state = state, city = value))
        }
    }
}

/** Make, then model. */
@Composable
private fun ColumnScope.CameraBody(
    current: SearchCamera,
    suggestions: suspend (Suggestion) -> List<String>,
    onPick: (SearchCamera) -> Unit,
) {
    var path by remember { mutableStateOf(PickerPath()) }
    var attempt by remember { mutableIntStateOf(0) }
    BackHandler(enabled = path.level > 0) { path = path.back() }
    val make = path.picks.firstOrNull()
    val suggestion = if (make == null) Suggestion.CameraMakes else Suggestion.CameraModels(make)
    val load = rememberSuggestions(suggestion, suggestions, attempt)
    if (make != null) Breadcrumb(make.trim())
    DrillBody(
        load = load,
        listKey = suggestion,
        onRetry = { attempt++ },
        whole = make?.let { m -> WholeParent(m, selected = current == SearchCamera(make = m)) { onPick(SearchCamera(make = m)) } },
        selectedValue = if (make == null) current.make else current.model.takeIf { current.make == make },
        chevron = make == null,
    ) { value ->
        if (make == null) path = path.then(value) else onPick(SearchCamera(make = make, model = value))
    }
}

/** Year, then month; the first row of the month list selects the whole year. */
@Composable
private fun ColumnScope.DateBody(
    current: SearchDate?,
    years: List<Int>,
    monthsOf: (year: Int) -> IntRange,
    onPick: (SearchDate) -> Unit,
) {
    var path by remember { mutableStateOf(PickerPath()) }
    BackHandler(enabled = path.level > 0) { path = path.back() }
    val year = path.picks.firstOrNull()?.toIntOrNull()
    val locale = Locale.getDefault()
    if (year != null) Breadcrumb(year.toString())
    DrillBody(
        load = Load.Loaded(if (year == null) years.map { it.toString() } else monthsOf(year).map { it.toString() }),
        listKey = year,
        searchable = false,
        onRetry = {},
        whole = year?.let { y -> WholeParent(y.toString(), selected = current == SearchDate(y)) { onPick(SearchDate(y)) } },
        selectedValue = if (year == null) current?.year?.toString() else current?.takeIf { it.year == year }?.month?.toString(),
        chevron = year == null,
        labelOf = { value ->
            if (year == null) value else Month.of(value.toInt()).getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) }
        },
    ) { value ->
        if (year == null) path = path.then(value) else onPick(SearchDate(year, value.toInt()))
    }
}

@Composable
private fun ColumnScope.DrillBody(
    load: Load<List<String>>,
    listKey: Any?,
    onRetry: () -> Unit,
    whole: WholeParent?,
    selectedValue: String?,
    chevron: Boolean,
    labelOf: (String) -> String = { it.trim() },
    searchable: Boolean = true,
    onPick: (String) -> Unit,
) {
    // Each level is a list of its own: a fresh scroll position, filter text and focus.
    key(listKey) {
        when (load) {
            Load.Loading -> PanelLoading()
            Load.Failed -> PanelFailed(onRetry)
            is Load.Loaded -> {
                val all = stringResource(R.string.immich_all)
                OptionList(
                    items = load.value,
                    keyOf = { it },
                    labelOf = labelOf,
                    initialKey = selectedValue,
                    searchable = searchable,
                    header = whole?.let { w -> { OptionRow(label = w.label.trim(), value = all, selected = w.selected, onClick = w.onPick) } },
                ) { value, focus ->
                    OptionRow(
                        label = labelOf(value),
                        selected = value == selectedValue,
                        chevron = chevron,
                        onClick = { onPick(value) },
                        modifier = focus,
                    )
                }
            }
        }
    }
}

/** The values of [suggestion], loading from scratch whenever the suggestion (or [attempt], after a failure) changes. */
@Composable
private fun rememberSuggestions(
    suggestion: Suggestion,
    loader: suspend (Suggestion) -> List<String>,
    attempt: Int,
): Load<List<String>> {
    var state by remember(suggestion, attempt) { mutableStateOf<Load<List<String>>>(Load.Loading) }
    LaunchedEffect(suggestion, attempt) {
        state = try {
            Load.Loaded(loader(suggestion))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Failed
        }
    }
    return state
}

// ---- Building blocks -----------------------------------------------------------------------

/**
 * A scrolling list of rows with the first (or the selected) one focused. Lists longer than [FILTER_THRESHOLD] get a text
 * field on top that narrows them down ([searchable] = false: not even then); its keyboard action moves focus to the list.
 * [header] sits above the list.
 */
@Composable
private fun <T> ColumnScope.OptionList(
    items: List<T>,
    keyOf: (T) -> String,
    labelOf: (T) -> String,
    initialKey: String?,
    searchable: Boolean = true,
    header: (@Composable () -> Unit)? = null,
    row: @Composable (item: T, focus: Modifier) -> Unit,
) {
    if (items.isEmpty()) {
        PanelEmpty()
        return
    }
    var filter by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val initialFocus = remember { FocusRequester() }
    val startKey = remember { items.firstOrNull { keyOf(it) == initialKey }?.let(keyOf) ?: keyOf(items.first()) }
    LaunchedEffect(Unit) {
        listState.scrollToItem(items.indexOfFirst { keyOf(it) == startKey }.coerceAtLeast(0))
        initialFocus.requestFocusWhenReady()
    }
    val shown = remember(items, filter) {
        val needle = filter.trim()
        if (needle.isEmpty()) items else items.filter { labelOf(it).contains(needle, ignoreCase = true) }
    }

    if (searchable && items.size > FILTER_THRESHOLD) {
        TvTextField(
            label = stringResource(R.string.immich_search),
            value = filter,
            onValueChange = { filter = it },
            imeAction = ImeAction.Done,
            onImeAction = { focusManager.moveFocus(FocusDirection.Down) },
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
    header?.invoke()
    if (shown.isEmpty()) {
        Text(stringResource(R.string.immich_no_results), fontSize = 15.sp, color = ImmichColors.TextSecondary, modifier = Modifier.padding(12.dp))
    } else {
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            items(shown, key = keyOf) { item ->
                row(item, if (keyOf(item) == startKey) Modifier.focusRequester(initialFocus) else Modifier)
            }
        }
    }
}

/**
 * One focusable line of a panel (styled like [app.immichtv.ui.components.PanelRow]). [selected] puts a check mark at the end
 * of a row that can be picked (null: the row is a command or only leads deeper), [chevron] shows that it opens a list.
 */
@Composable
internal fun OptionRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    chevron: Boolean = false,
    value: String? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.Transparent, shape)
            .then(if (focused) Modifier.border(2.dp, ImmichColors.FocusOutline, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading?.invoke()
        Text(
            label,
            fontSize = 17.sp,
            color = ImmichColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (value != null) Text(value, fontSize = 15.sp, color = ImmichColors.Primary, maxLines = 1)
        if (selected != null) {
            Box(Modifier.size(22.dp)) {
                if (selected) RowIcon(AppIcons.Check, Modifier.size(22.dp))
            }
        }
        if (chevron) RowIcon(ChevronRight, Modifier.size(22.dp), ImmichColors.TextSecondary)
    }
}

@Composable
private fun RowIcon(icon: ImageVector, modifier: Modifier = Modifier.size(24.dp), tint: Color = ImmichColors.Primary) {
    Image(imageVector = icon, contentDescription = null, colorFilter = ColorFilter.tint(tint), modifier = modifier)
}

private val ChevronRight: ImageVector by lazy {
    ImageVector.Builder(name = "ChevronRight", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(pathData = PathParser().parsePathString("M10,6L8.59,7.41 13.17,12l-4.58,4.59L10,18l6,-6z").toNodes(), fill = SolidColor(Color.Black))
        .build()
}

@Composable
private fun DoneRow(onDone: () -> Unit) {
    OptionRow(label = stringResource(R.string.immich_done), onClick = onDone, leading = { RowIcon(AppIcons.Check) })
}

@Composable
private fun Breadcrumb(text: String) {
    Text(
        text,
        fontSize = 13.sp,
        color = ImmichColors.TextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 6.dp),
    )
}

/** A panel that is waiting for data keeps focus on itself, so the D-pad cannot wander to the screen behind it. */
@Composable
private fun PanelLoading() {
    val focus = rememberInitialFocus()
    Box(Modifier.fillMaxWidth().heightIn(min = 120.dp).focusRequester(focus).focusable(), contentAlignment = Alignment.Center) { LoadingState() }
}

@Composable
private fun PanelEmpty() {
    val focus = rememberInitialFocus()
    Box(Modifier.fillMaxWidth().padding(12.dp).focusRequester(focus).focusable()) {
        Text(stringResource(R.string.immich_nothing_here_yet), fontSize = 15.sp, color = ImmichColors.TextSecondary)
    }
}

@Composable
private fun PanelFailed(onRetry: () -> Unit) {
    val focus = rememberInitialFocus()
    Text(
        stringResource(R.string.error_loading),
        fontSize = 15.sp,
        color = ImmichColors.TextSecondary,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
    )
    OptionRow(label = stringResource(R.string.retry), onClick = onRetry, modifier = Modifier.focusRequester(focus))
}
