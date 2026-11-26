package app.immichtv.core.data.search

import app.immichtv.core.api.Fixtures
import app.immichtv.core.api.ImmichApiFactory
import app.immichtv.core.data.PagedAssetSource
import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.ServerCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

/** Drives [SearchRepository] against a MockWebServer through the real Retrofit client. */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var repository: SearchRepository
    private val capabilities = ServerCapabilities(smartSearch = true, ocr = true)

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        repository = SearchRepository(ImmichApiFactory.create(server.url("/api/").toString(), OkHttpClient()))
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun respondJson(body: String, code: Int = 200) {
        server.enqueue(MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build())
    }

    private fun nextRequest(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS) ?: throw AssertionError("no request arrived")

    private fun bodyOf(request: RecordedRequest): JsonObject = Json.parseToJsonElement(request.body!!.utf8()) as JsonObject

    private val firstPage get() = Fixtures.text("search-smart")
    private val lastPage get() = firstPage.replace("\"nextPage\": \"2\"", "\"nextPage\": null")

    private fun TestScope.search(query: SearchQuery, pageSize: Int = 100): PagedAssetSource =
        repository.search("search:test", query, capabilities, this, pageSize = pageSize, zone = ZoneOffset.UTC, language = "en")

    @Test
    fun smartSearchPostsTheTextAndFiltersAndMapsTheAssets() = runTest {
        respondJson(firstPage)
        val query = SearchQuery(
            text = "sunset",
            filters = SearchFilters(people = listOf(PersonItem("p-1", "Mia")), date = SearchDate(2024)),
        )
        val source = search(query)

        source.refresh()

        val request = nextRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/search/smart", request.url.encodedPath)
        assertEquals(
            buildJsonObject {
                put("query", "sunset")
                put("language", "en")
                put("takenAfter", "2024-01-01T00:00:00Z")
                put("takenBefore", "2024-12-31T23:59:59.999Z")
                put("visibility", "timeline")
                putJsonArray("personIds") { add(JsonPrimitive("p-1")) }
                put("page", 1)
                put("size", 100)
                put("withExif", true)
            },
            bodyOf(request),
        )
        val snapshot = source.snapshot.value
        assertEquals(3, snapshot.total)
        assertEquals("690098d9-a6ce-449d-bbf2-62dd0575a007", snapshot.itemAt(0)?.id)
        assertTrue("the server announced another page", snapshot.hasMore)
        assertFalse(snapshot.loading)
        assertNull(snapshot.error)
    }

    @Test
    fun metadataSearchPostsTheFieldOfTheModeAndFollowsTheNextPage() = runTest {
        respondJson(firstPage)
        respondJson(lastPage)
        val source = search(SearchQuery(text = "IMG_01", mode = SearchMode.FILE_NAME), pageSize = 3)

        source.refresh()
        source.ensure(from = 0, to = 3)
        advanceUntilIdle()
        val snapshot = withContext(Dispatchers.Default) { withTimeout(5_000) { source.snapshot.first { it.total == 6 } } }

        val first = nextRequest()
        val second = nextRequest()
        assertEquals("/api/search/metadata", first.url.encodedPath)
        assertEquals(
            buildJsonObject {
                put("originalFileName", "IMG_01")
                put("order", "desc")
                put("visibility", "timeline")
                put("page", 1)
                put("size", 3)
                put("withExif", true)
            },
            bodyOf(first),
        )
        assertEquals(JsonPrimitive(2), bodyOf(second)["page"])
        assertEquals("both pages are in the list", 6, snapshot.total)
        assertFalse("the last page had no nextPage", snapshot.hasMore)
    }

    @Test
    fun includingTheArchiveSendsNoVisibilityAndDropsWhatTheServerAddsToIt() = runTest {
        // Without a visibility the server answers with everything but the locked folder (live photo motion parts
        // are "hidden"), and with the locked folder too while its PIN is unlocked.
        respondJson(
            firstPage
                .replaceFirst("\"visibility\": \"timeline\"", "\"visibility\": \"hidden\"")
                .replaceFirst("\"visibility\": \"timeline\"", "\"visibility\": \"locked\""),
        )
        val source = search(SearchQuery(text = "sunset", filters = SearchFilters(archive = ArchiveScope.INCLUDE)))

        source.refresh()

        assertNull("no visibility in the request", bodyOf(nextRequest())["visibility"])
        val snapshot = source.snapshot.value
        assertEquals(listOf("5741d2e2-54b6-4858-b4cb-e2b40b5ac455"), (0 until snapshot.total).map { snapshot.itemAt(it)?.id })
        assertTrue("the answer still announces the next page", snapshot.hasMore)
    }

    @Test
    fun aFailedSearchIsReportedOnTheSourceInsteadOfThrown() = runTest {
        respondJson("{\"message\":\"ML down\"}", code = 500)
        val source = search(SearchQuery(text = "x"))

        source.refresh()

        assertNotNull(source.snapshot.value.error)
        assertEquals(0, source.snapshot.value.total)
        assertFalse(source.snapshot.value.loading)
    }

    @Test
    fun suggestionsAskForTheRightTypeAndParentsAndDropBlanks() = runTest {
        respondJson("[\"France\",\"\",\"Germany\",\"France\"]")
        respondJson("[\"Berlin\"]")
        respondJson("[\"Berlin\"]")
        respondJson("[\"Apple\",\"Google\"]")
        respondJson("[\"Pixel 4a\"]")

        assertEquals(listOf("France", "Germany"), repository.suggestions(Suggestion.Countries))
        repository.suggestions(Suggestion.States("Germany"))
        repository.suggestions(Suggestion.Cities(country = "Germany", state = null))
        repository.suggestions(Suggestion.CameraMakes)
        repository.suggestions(Suggestion.CameraModels("Google"))

        fun query(request: RecordedRequest) =
            request.url.queryParameterNames.associateWith { request.url.queryParameter(it) }
        val requests = List(5) { nextRequest() }
        assertTrue(requests.all { it.method == "GET" && it.url.encodedPath == "/api/search/suggestions" })
        assertEquals(mapOf("type" to "country"), query(requests[0]))
        assertEquals(mapOf("type" to "state", "country" to "Germany"), query(requests[1]))
        assertEquals(mapOf("type" to "city", "country" to "Germany"), query(requests[2]))
        assertEquals(mapOf("type" to "camera-make"), query(requests[3]))
        assertEquals(mapOf("type" to "camera-model", "make" to "Google"), query(requests[4]))
    }
}
