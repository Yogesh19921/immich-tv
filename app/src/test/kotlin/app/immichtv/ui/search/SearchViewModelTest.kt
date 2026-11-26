package app.immichtv.ui.search

import app.immichtv.core.data.AssetItem
import app.immichtv.core.data.AssetListSnapshot
import app.immichtv.core.data.AssetSource
import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.PlaceItem
import app.immichtv.core.data.ServerCapabilities
import app.immichtv.core.data.TagItem
import app.immichtv.core.data.search.FilterKind
import app.immichtv.core.data.search.SearchFilters
import app.immichtv.core.data.search.SearchLocation
import app.immichtv.core.data.search.SearchMediaType
import app.immichtv.core.data.search.SearchMode
import app.immichtv.core.data.search.SearchQuery
import app.immichtv.core.data.search.Suggestion
import app.immichtv.di.AssetSourceRegistry
import app.immichtv.ui.common.Load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    private class FakeSource(override val key: String) : AssetSource {
        var refreshes = 0
        private val state = MutableStateFlow<AssetListSnapshot>(
            object : AssetListSnapshot {
                override val total = 0
                override val loading = true
                override val error: String? = null
                override fun itemAt(index: Int): AssetItem? = null
            },
        )
        override val snapshot: StateFlow<AssetListSnapshot> get() = state
        override fun ensure(from: Int, to: Int) = Unit
        override suspend fun refresh() {
            refreshes++
        }
        override fun patch(ids: Set<String>, transform: (AssetItem) -> AssetItem) = Unit
        override fun remove(ids: Set<String>) = Unit
    }

    private class FakeBackend : SearchBackend {
        class Search(val key: String, val query: SearchQuery, val source: FakeSource, val scope: CoroutineScope)

        val searches = mutableListOf<Search>()
        var people: suspend () -> List<PersonItem> = { emptyList() }
        var tags: suspend () -> List<TagItem> = { emptyList() }
        var places: suspend () -> List<PlaceItem> = { emptyList() }
        var oldestYear: Int? = null
        val suggestionCalls = mutableListOf<Suggestion>()
        var suggestionFailure: Exception? = null

        override fun search(key: String, query: SearchQuery, capabilities: ServerCapabilities, scope: CoroutineScope): AssetSource {
            val source = FakeSource(key)
            searches += Search(key, query, source, scope)
            return source
        }

        override suspend fun people() = people.invoke()
        override suspend fun tags() = tags.invoke()
        override suspend fun places() = places.invoke()
        override suspend fun suggestions(suggestion: Suggestion): List<String> {
            suggestionCalls += suggestion
            suggestionFailure?.let { throw it }
            return listOf("value of $suggestion")
        }
        override fun oldestPhotoYear() = oldestYear
    }

    private val backend = FakeBackend()
    private val capabilities = MutableStateFlow(ServerCapabilities(smartSearch = true, ocr = true))
    private val registry = AssetSourceRegistry()
    private val recent = mutableListOf<String>()
    private val clock = Clock.fixed(Instant.parse("2026-11-25T12:00:00Z"), ZoneOffset.UTC)

    private val mia = PersonItem("p-mia", "Mia")
    private val noah = PersonItem("p-noah", "Noah")
    private val unnamed = PersonItem("p-x", "")

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel() = SearchViewModel(backend, capabilities, registry, { recent += it }, clock)

    // ---- Searching -------------------------------------------------------------------------

    @Test
    fun typingNeverSearchesButSubmittingDoes() = runTest {
        val vm = viewModel()

        vm.setQuery("beach")
        assertTrue(backend.searches.isEmpty())
        assertNull(vm.results.value)

        vm.submit()

        val search = backend.searches.single()
        assertEquals(SearchQuery("beach", SearchMode.SMART, SearchFilters()), search.query)
        assertSame("the grid shows the new source", search.source, vm.results.value)
        assertSame("the viewer can open it", search.source, registry.get(search.key))
        assertEquals("the first page is requested", 1, search.source.refreshes)
        assertEquals(listOf("beach"), recent)
    }

    @Test
    fun submittedTextIsTrimmedAndFilterOnlySearchesAreNotRemembered() = runTest {
        val vm = viewModel()

        vm.submit("  sunset  ")
        vm.searchPerson(mia)

        assertEquals("sunset", backend.searches[0].query.text)
        assertEquals("", backend.searches[1].query.text)
        assertEquals(listOf("sunset"), recent)
    }

    @Test
    fun aSearchWithNothingToLookForReturnsToIdle() = runTest {
        val vm = viewModel()
        vm.submit("cat")
        val first = backend.searches.single()

        vm.submit("   ")

        assertNull(vm.results.value)
        assertEquals("no request for an empty search", 1, backend.searches.size)
        assertFalse("the old search stops", first.scope.isActive)
    }

    @Test
    fun everySearchGetsItsOwnKeyAndStopsTheOldOne() = runTest {
        val vm = viewModel()

        vm.submit("a")
        vm.submit("b")

        val (first, second) = backend.searches
        assertNotEquals(first.key, second.key)
        assertFalse(first.scope.isActive)
        assertTrue(second.scope.isActive)
        assertSame(second.source, vm.results.value)
    }

    @Test
    fun retryRefreshesTheCurrentSearch() = runTest {
        val vm = viewModel()
        vm.submit("a")
        val source = backend.searches.single().source

        vm.retry()

        assertEquals(2, source.refreshes)
    }

    // ---- Modes -----------------------------------------------------------------------------

    @Test
    fun theDefaultModeFollowsTheServerFeaturesEvenWhenTheyArriveLate() = runTest {
        capabilities.value = ServerCapabilities()
        val vm = viewModel()
        assertEquals(SearchMode.FILE_NAME, vm.mode.value)
        assertEquals(listOf(SearchMode.FILE_NAME, SearchMode.DESCRIPTION), vm.modes.value)

        capabilities.value = ServerCapabilities(smartSearch = true, ocr = true)

        assertEquals(SearchMode.SMART, vm.mode.value)
        assertEquals(SearchMode.entries, vm.modes.value)
    }

    @Test
    fun aModeTheUserPickedSticksAndIsUsedForTheSearch() = runTest {
        val vm = viewModel()
        vm.setMode(SearchMode.DESCRIPTION)
        capabilities.value = ServerCapabilities(smartSearch = true, ocr = false)

        vm.submit("holiday")

        assertEquals(SearchMode.DESCRIPTION, vm.mode.value)
        assertEquals(SearchMode.DESCRIPTION, backend.searches.single().query.mode)
    }

    @Test
    fun aPickedModeThatTheServerLacksFallsBackToFileName() = runTest {
        val vm = viewModel()
        vm.setMode(SearchMode.OCR)

        capabilities.value = ServerCapabilities(smartSearch = true, ocr = false)

        assertEquals(SearchMode.FILE_NAME, vm.mode.value)
    }

    @Test
    fun changingTheModeSearchesAgainOnlyWhenATextSearchIsOnScreen() = runTest {
        val vm = viewModel()
        vm.setQuery("cat")
        vm.setMode(SearchMode.FILE_NAME)
        assertTrue("nothing was searched yet", backend.searches.isEmpty())

        vm.submit()
        vm.setMode(SearchMode.DESCRIPTION)
        vm.setMode(SearchMode.DESCRIPTION)

        assertEquals(
            "picking the mode that is already active does nothing",
            listOf(SearchMode.FILE_NAME, SearchMode.DESCRIPTION),
            backend.searches.map { it.query.mode },
        )
    }

    // ---- Filters ---------------------------------------------------------------------------

    @Test
    fun aPanelSearchesWhenItClosesWithADifferentSelection() = runTest {
        val vm = viewModel()
        vm.setQuery("trip")

        vm.openPanel(FilterKind.PEOPLE)
        vm.closePanel()
        assertTrue("peeking at a panel does not search", backend.searches.isEmpty())

        vm.openPanel(FilterKind.PEOPLE)
        vm.updateFilters { it.togglePerson(mia) }
        assertTrue("toggling inside the panel does not search", backend.searches.isEmpty())
        vm.closePanel()

        val search = backend.searches.single()
        assertEquals(SearchFilters(people = listOf(mia)), search.query.filters)
        assertEquals("trip", search.query.text)
        assertNull(vm.panel.value)
    }

    @Test
    fun aPanelThatEndsWhereItStartedDoesNotSearch() = runTest {
        val vm = viewModel()

        vm.openPanel(FilterKind.PEOPLE)
        vm.updateFilters { it.togglePerson(mia) }
        vm.updateFilters { it.togglePerson(mia) }
        vm.closePanel()

        assertTrue(backend.searches.isEmpty())
    }

    @Test
    fun clearingFiltersSearchesAgainOrEndsInIdleWhenNothingIsLeft() = runTest {
        val vm = viewModel()
        vm.updateFilters { it.copy(mediaType = SearchMediaType.VIDEOS, favoritesOnly = true) }
        vm.search()
        assertEquals("", backend.searches.single().query.text)

        vm.clearFilter(FilterKind.MEDIA_TYPE)
        assertEquals(SearchFilters(favoritesOnly = true), backend.searches.last().query.filters)

        vm.clearAllFilters()

        assertNull("nothing to look for: idle", vm.results.value)
        assertEquals(2, backend.searches.size)
    }

    @Test
    fun clearingAllFiltersKeepsTheTextSearch() = runTest {
        val vm = viewModel()
        vm.updateFilters { it.copy(rating = 5) }
        vm.submit("dog")

        vm.clearAllFilters()

        assertEquals(SearchQuery("dog", SearchMode.SMART, SearchFilters()), backend.searches.last().query)
        assertNotNull(vm.results.value)
    }

    @Test
    fun exploreTilesRunAFilterSearchWithoutTheTypedText() = runTest {
        val vm = viewModel()
        vm.setQuery("old text")

        vm.searchPerson(noah)
        val person = backend.searches.last()
        vm.searchPlace(PlaceItem("Paris", "France", AssetItem("cover", isVideo = false)))
        val place = backend.searches.last()

        assertEquals(SearchQuery("", SearchMode.SMART, SearchFilters(people = listOf(noah))), person.query)
        assertEquals(SearchFilters(location = SearchLocation(country = "France", city = "Paris")), place.query.filters)
        assertEquals("", vm.query.value)
        assertEquals("the second tile replaced the first", place.query.filters, vm.filters.value)
    }

    // ---- Pickers and explore ---------------------------------------------------------------

    @Test
    fun peopleAreListedNamedFirstAndTheExploreRowKeepsTwelve() = runTest {
        val named = (1..14).map { PersonItem("n$it", "Person $it") }
        backend.people = { listOf(unnamed) + named }
        val vm = viewModel()

        val picker = (vm.people.value as Load.Loaded).value
        assertEquals(named + unnamed, picker)
        assertEquals(named.take(12), vm.explore.value.people)
    }

    @Test
    fun aFailedPeopleLoadIsRetriedByLoadingAgain() = runTest {
        var attempts = 0
        backend.people = {
            if (attempts++ == 0) throw IOException("offline")
            listOf(mia)
        }
        val vm = viewModel()
        assertTrue(vm.people.value is Load.Failed)

        vm.loadPeople()
        assertEquals(Load.Loaded(listOf(mia)), vm.people.value)
        vm.loadPeople()

        assertEquals("a loaded list is not fetched again", 2, attempts)
    }

    @Test
    fun placesFillTheExploreRowAndAFailureLeavesItEmpty() = runTest {
        val place = PlaceItem("Rome", "Italy", AssetItem("c", isVideo = false))
        backend.places = { listOf(place) }
        assertEquals(listOf(place), viewModel().explore.value.places)

        backend.places = { throw IOException("offline") }
        assertEquals(emptyList<PlaceItem>(), viewModel().explore.value.places)
    }

    @Test
    fun tagsLoadOnDemandSortedByName() = runTest {
        backend.tags = { listOf(TagItem("2", "b", "Zoo"), TagItem("1", "a", "apes")) }
        val vm = viewModel()
        assertTrue("not loaded before the picker needs it", vm.tags.value is Load.Loading)

        vm.loadTags()

        assertEquals(listOf("apes", "Zoo"), (vm.tags.value as Load.Loaded).value.map { it.value })
    }

    @Test
    fun suggestionsAreAskedOnceButFailuresAreNotRemembered() = runTest {
        val vm = viewModel()
        val countries = Suggestion.Countries

        assertEquals(vm.suggestions(countries), vm.suggestions(countries))
        assertEquals(listOf<Suggestion>(countries), backend.suggestionCalls)

        backend.suggestionFailure = IOException("offline")
        try {
            vm.suggestions(Suggestion.States("Italy"))
            throw AssertionError("expected a failure")
        } catch (_: IOException) {
        }
        backend.suggestionFailure = null
        vm.suggestions(Suggestion.States("Italy"))

        assertEquals(3, backend.suggestionCalls.size)
    }

    @Test
    fun theDatePickerReachesBackToTheOldestPhotoAndStopsAtTheCurrentMonth() = runTest {
        val vm = viewModel()
        assertEquals("without a timeline: a default span", (2026 downTo 2011).toList(), vm.dateYears())

        backend.oldestYear = 2023
        assertEquals(listOf(2026, 2025, 2024, 2023), vm.dateYears())
        backend.oldestYear = 2040
        assertEquals("never into the future", listOf(2026), vm.dateYears())

        assertEquals(1..11, vm.monthsOf(2026))
        assertEquals(1..12, vm.monthsOf(2025))
    }
}
