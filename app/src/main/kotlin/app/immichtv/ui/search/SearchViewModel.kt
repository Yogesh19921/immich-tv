package app.immichtv.ui.search

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.core.data.AssetSource
import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.PlaceItem
import app.immichtv.core.data.ServerCapabilities
import app.immichtv.core.data.TagItem
import app.immichtv.core.data.search.FilterKind
import app.immichtv.core.data.search.SearchFilters
import app.immichtv.core.data.search.SearchLocation
import app.immichtv.core.data.search.SearchMode
import app.immichtv.core.data.search.SearchQuery
import app.immichtv.core.data.search.SearchRepository
import app.immichtv.core.data.search.Suggestion
import app.immichtv.di.AppSettings
import app.immichtv.di.AssetSourceRegistry
import app.immichtv.di.SessionServices
import app.immichtv.ui.common.Load
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

/** What the search screen shows before anything was searched: the people and places a tap turns into a search. */
@Immutable
data class Explore(val people: List<PersonItem> = emptyList(), val places: List<PlaceItem> = emptyList())

/**
 * The state of the search screen: the text, how it is matched, the filters, and the results of the latest search.
 *
 * - A search runs when the user submits (keyboard action or Search button) and whenever the filters change for good:
 *   a filter panel closes with a different selection, a chip is cleared, or an explore tile is picked. Typing alone
 *   never searches. A search without text and without filters ends in the idle state (no results, the explore block).
 * - Smart (CLIP) search is the default mode when the server has it, otherwise a file name search.
 * - The view model outlives the screen while it is on the back stack, so the text, filters and results are still
 *   there when the viewer closes.
 */
class SearchViewModel internal constructor(
    private val backend: SearchBackend,
    private val capabilities: StateFlow<ServerCapabilities>,
    private val registry: AssetSourceRegistry,
    private val recents: RecentSearches,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {

    /** The constructor the navigation graph uses. */
    constructor(services: SessionServices, registry: AssetSourceRegistry, settings: AppSettings) : this(
        backend = RepositorySearchBackend(
            repository = services.repository,
            search = SearchRepository(services.client.api),
            oldestYear = {
                services.mainTimeline.timeline.value.buckets.mapNotNull { it.key.take(YEAR_DIGITS).toIntOrNull() }.minOrNull()
            },
        ),
        capabilities = services.capabilities,
        registry = registry,
        recents = RecentSearches(settings::addRecentSearch),
    )

    private val _query = MutableStateFlow("")

    /** The text in the search field. */
    val query: StateFlow<String> = _query.asStateFlow()

    private val chosenMode = MutableStateFlow<SearchMode?>(null)

    /** How the text is matched: the mode the user picked, otherwise smart search when the server has it. */
    val mode: StateFlow<SearchMode> = combine(chosenMode, capabilities) { chosen, caps -> chosen.orDefault(caps) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, chosenMode.value.orDefault(capabilities.value))

    /** The modes the server can run, in display order. */
    val modes: StateFlow<List<SearchMode>> = capabilities.map { SearchMode.available(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SearchMode.available(capabilities.value))

    private val _filters = MutableStateFlow(SearchFilters())
    val filters: StateFlow<SearchFilters> = _filters.asStateFlow()

    private val _panel = MutableStateFlow<FilterKind?>(null)

    /** The filter whose panel is open, if any. */
    val panel: StateFlow<FilterKind?> = _panel.asStateFlow()
    private var filtersWhenPanelOpened = SearchFilters()

    private val _results = MutableStateFlow<AssetSource?>(null)

    /** The source of the latest search, or null while idle. */
    val results: StateFlow<AssetSource?> = _results.asStateFlow()

    private var searchScope: CoroutineScope? = null

    private val _people = MutableStateFlow<Load<List<PersonItem>>>(Load.Loading)

    /** Everyone the People filter can pick, named people first. */
    val people: StateFlow<Load<List<PersonItem>>> = _people.asStateFlow()
    private var peopleJob: Job? = null

    private val _tags = MutableStateFlow<Load<List<TagItem>>>(Load.Loading)
    val tags: StateFlow<Load<List<TagItem>>> = _tags.asStateFlow()
    private var tagsJob: Job? = null

    private val _explore = MutableStateFlow(Explore())
    val explore: StateFlow<Explore> = _explore.asStateFlow()

    private val suggestionCache = HashMap<Suggestion, List<String>>()

    init {
        loadPeople()
        viewModelScope.launch {
            val places = attempt { backend.places() }
            if (places is Load.Loaded) _explore.update { it.copy(places = places.value.take(EXPLORE_PLACES)) }
        }
    }

    fun setQuery(value: String) {
        _query.value = value
    }

    /** Picks how the text is matched; with results on screen for a text search they are searched again in the new mode. */
    fun setMode(mode: SearchMode) {
        val before = chosenMode.value.orDefault(capabilities.value)
        chosenMode.value = mode
        if (mode.resolve(capabilities.value) != before && _results.value != null && _query.value.isNotBlank()) search()
    }

    /** Searches for [text] (the keyboard's search action, a recent search) with the current mode and filters. */
    fun submit(text: String = _query.value) {
        _query.value = text.trim()
        search()
    }

    /** Runs the search for the current text, mode and filters; with nothing to look for it returns to the idle state. */
    fun search() {
        val query = SearchQuery(_query.value, chosenMode.value.orDefault(capabilities.value), _filters.value)
        if (query.isEmpty) {
            reset()
            return
        }
        if (query.trimmedText.isNotEmpty()) recents.add(query.trimmedText)
        run(query)
    }

    fun retry() {
        val source = _results.value ?: return
        (searchScope ?: viewModelScope).launch { source.refresh() }
    }

    // ---- Filters ---------------------------------------------------------------------------

    /** Opens the panel of [kind]; the search runs when it closes with a different selection. */
    fun openPanel(kind: FilterKind) {
        filtersWhenPanelOpened = _filters.value
        _panel.value = kind
    }

    fun closePanel() {
        if (_panel.value == null) return
        _panel.value = null
        if (_filters.value != filtersWhenPanelOpened) search()
    }

    /** Changes the filters without searching (the panel that edits them is open). */
    fun updateFilters(transform: (SearchFilters) -> SearchFilters) {
        _filters.update(transform)
    }

    /** Resets one filter and searches again. */
    fun clearFilter(kind: FilterKind) {
        _filters.update { it.cleared(kind) }
        search()
    }

    fun clearAllFilters() {
        _filters.value = SearchFilters()
        search()
    }

    /** The explore tile of a person: everything that person is in, without any other text or filter. */
    fun searchPerson(person: PersonItem) {
        _query.value = ""
        _filters.value = SearchFilters(people = listOf(person))
        search()
    }

    /** The explore tile of a place: everything taken in that city. */
    fun searchPlace(place: PlaceItem) {
        _query.value = ""
        _filters.value = SearchFilters(location = SearchLocation(country = place.country, city = place.city))
        search()
    }

    // ---- Data for the pickers --------------------------------------------------------------

    /** Loads the people (for the picker and the explore row); does nothing while loading or once loaded, retries after a failure. */
    fun loadPeople() {
        if (_people.value is Load.Loaded || peopleJob?.isActive == true) return
        peopleJob = viewModelScope.launch {
            _people.value = Load.Loading
            val result = attempt { backend.people().let { list -> list.filter { it.name.isNotBlank() } + list.filter { it.name.isBlank() } } }
            _people.value = result
            if (result is Load.Loaded) _explore.update { it.copy(people = result.value.take(EXPLORE_PEOPLE)) }
        }
    }

    /** Loads the tags for the Tags picker; same rules as [loadPeople]. */
    fun loadTags() {
        if (_tags.value is Load.Loaded || tagsJob?.isActive == true) return
        tagsJob = viewModelScope.launch {
            _tags.value = Load.Loading
            _tags.value = attempt { backend.tags().sortedBy { it.value.lowercase() } }
        }
    }

    /** The values of [suggestion]; answers are kept, so reopening a picker does not ask the server again. */
    suspend fun suggestions(suggestion: Suggestion): List<String> =
        suggestionCache[suggestion] ?: backend.suggestions(suggestion).also { suggestionCache[suggestion] = it }

    /** The years the date picker offers, newest first: this year back to the oldest photo of the library. */
    fun dateYears(): List<Int> {
        val thisYear = LocalDate.now(clock).year
        val oldest = backend.oldestPhotoYear()?.coerceIn(MIN_YEAR, thisYear) ?: (thisYear - DEFAULT_YEAR_SPAN)
        return (thisYear downTo oldest).toList()
    }

    /** The months of [year] that can hold photos: all twelve, except in the current year. */
    fun monthsOf(year: Int): IntRange {
        val today = LocalDate.now(clock)
        return if (year == today.year) 1..today.monthValue else 1..MONTHS_IN_YEAR
    }

    // ---- Internals -------------------------------------------------------------------------

    private fun run(query: SearchQuery) {
        searchScope?.cancel()
        val parent = viewModelScope.coroutineContext[Job]
        val scope = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(parent))
        searchScope = scope
        val source = backend.search("search:${nextKey.incrementAndGet()}", query, capabilities.value, scope)
        registry.put(source)
        _results.value = source
        scope.launch { source.refresh() }
    }

    private fun reset() {
        searchScope?.cancel()
        searchScope = null
        _results.value = null
    }

    private suspend fun <T> attempt(block: suspend () -> T): Load<T> = try {
        Load.Loaded(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Load.Failed
    }

    private fun SearchMode?.orDefault(capabilities: ServerCapabilities): SearchMode =
        (this ?: SearchMode.default(capabilities)).resolve(capabilities)

    private companion object {
        const val EXPLORE_PEOPLE = 12
        const val EXPLORE_PLACES = 30
        const val DEFAULT_YEAR_SPAN = 15
        const val MIN_YEAR = 1900
        const val MONTHS_IN_YEAR = 12
        const val YEAR_DIGITS = 4
        val nextKey = AtomicInteger()
    }
}
