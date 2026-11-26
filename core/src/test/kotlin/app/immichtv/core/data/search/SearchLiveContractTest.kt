package app.immichtv.core.data.search

import app.immichtv.core.api.ImmichApiFactory
import app.immichtv.core.api.generated.LoginCredentialDto
import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.ServerCapabilities
import app.immichtv.core.data.TagItem
import app.immichtv.core.net.apiCall
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Opt-in check that a real Immich server accepts every kind of request the search screen builds. It is skipped unless
 * `IMMICH_URL`, `IMMICH_EMAIL` and `IMMICH_PASSWORD` are set (see `ImmichLiveContractTest`), and read-only: a login, the
 * suggestion lookups and searches.
 *
 * ```
 * IMMICH_URL=https://demo.immich.app IMMICH_EMAIL=demo@immich.app IMMICH_PASSWORD=demo \
 *   ./gradlew :core:testDebugUnitTest --tests '*SearchLiveContractTest*' --console=plain
 * ```
 */
class SearchLiveContractTest {
    private val serverUrl = System.getenv("IMMICH_URL").orEmpty().trim()
    private val email = System.getenv("IMMICH_EMAIL").orEmpty()
    private val password = System.getenv("IMMICH_PASSWORD").orEmpty()

    @Before
    fun requireLiveServer() {
        assumeTrue(
            "Set IMMICH_URL, IMMICH_EMAIL and IMMICH_PASSWORD to run the live search test",
            serverUrl.isNotEmpty() && email.isNotEmpty() && password.isNotEmpty(),
        )
    }

    @Test
    fun theServerAcceptsEverySearchTheScreenCanBuild() = runBlocking {
        val apiBase = serverUrl.trimEnd('/').let { if (it.endsWith("/api")) "$it/" else "$it/api/" }
        val login = ImmichApiFactory.create(apiBase, httpClient(null)).login(LoginCredentialDto(email = email, password = password))
        val api = ImmichApiFactory.create(apiBase, httpClient(login.accessToken))
        val repository = SearchRepository(api)
        val features = api.getServerFeatures()
        val capabilities = ServerCapabilities(smartSearch = features.smartSearch, ocr = features.ocr)
        val failures = mutableListOf<String>()
        val report = mutableListOf<String>()

        suspend fun <T> attempt(name: String, block: suspend () -> T): T? = try {
            block().also { report += "$name: ok" }
        } catch (e: Throwable) {
            failures += "$name: ${e.javaClass.simpleName}: ${e.message?.take(300)}"
            null
        }

        // The pickers' data
        val countries = attempt("countries") { repository.suggestions(Suggestion.Countries) }.orEmpty()
        val country = countries.firstOrNull()
        val states = country?.let { attempt("states of $it") { repository.suggestions(Suggestion.States(it)) } }.orEmpty()
        val state = states.firstOrNull()
        val cities = attempt("cities") { repository.suggestions(Suggestion.Cities(country, state)) }.orEmpty()
        val makes = attempt("camera makes") { repository.suggestions(Suggestion.CameraMakes) }.orEmpty()
        val make = makes.firstOrNull()
        val models = make?.let { attempt("models of $it") { repository.suggestions(Suggestion.CameraModels(it)) } }.orEmpty()
        val people = attempt("people") { apiCall { api.getAllPeople(size = 3) }.people }.orEmpty()
        val tags = attempt("tags") { apiCall { api.getAllTags() } }.orEmpty()
        report += "countries=$countries states=$states cities=${cities.take(3)} makes=$makes models=${models.take(3)} people=${people.size} tags=${tags.size}"

        // One filter at a time, then everything at once, in smart and in metadata mode
        val oneEach = buildList {
            country?.let { add("country" to SearchFilters(location = SearchLocation(country = it, state = state, city = cities.firstOrNull()))) }
            make?.let { add("camera" to SearchFilters(camera = SearchCamera(make = it, model = models.firstOrNull()))) }
            if (people.isNotEmpty()) add("people" to SearchFilters(people = people.take(1).map { PersonItem(it.id, it.name) }))
            if (tags.isNotEmpty()) add("tags" to SearchFilters(tags = tags.take(1).map { TagItem(it.id, it.name, it.value) }))
            add("year" to SearchFilters(date = SearchDate(2024)))
            add("month" to SearchFilters(date = SearchDate(2024, 6)))
            add("videos" to SearchFilters(mediaType = SearchMediaType.VIDEOS))
            add("photos" to SearchFilters(mediaType = SearchMediaType.PHOTOS))
            add("rating" to SearchFilters(rating = 4))
            add("favorites" to SearchFilters(favoritesOnly = true))
            add("not in album" to SearchFilters(notInAnyAlbum = true))
            add("archive included" to SearchFilters(archive = ArchiveScope.INCLUDE))
            add("archive only" to SearchFilters(archive = ArchiveScope.ONLY))
        }
        val everything = oneEach.map { it.second }.fold(SearchFilters()) { acc, f ->
            acc.copy(
                people = acc.people.ifEmpty { f.people },
                location = if (acc.location.isEmpty) f.location else acc.location,
                camera = if (acc.camera.isEmpty) f.camera else acc.camera,
                date = acc.date ?: f.date,
                tags = acc.tags.ifEmpty { f.tags },
                rating = acc.rating ?: f.rating,
                favoritesOnly = acc.favoritesOnly || f.favoritesOnly,
                notInAnyAlbum = acc.notInAnyAlbum || f.notInAnyAlbum,
            )
        }
        val queries = buildList {
            for ((name, filters) in oneEach + ("everything" to everything)) {
                add("smart + $name" to SearchQuery("beach", SearchMode.SMART, filters))
                add("filename + $name" to SearchQuery("IMG", SearchMode.FILE_NAME, filters))
                add("filters only: $name" to SearchQuery("", SearchMode.SMART, filters))
            }
            add("description" to SearchQuery("the", SearchMode.DESCRIPTION))
            add("ocr" to SearchQuery("a", SearchMode.OCR))
        }
        for ((name, query) in queries) {
            attempt(name) {
                val count = when (val request = query.toRequest(1, 5, capabilities, ZoneId.systemDefault(), "en")) {
                    is SearchRequest.Smart -> apiCall { api.searchSmart(request.dto) }.assets.items.size
                    is SearchRequest.Metadata -> apiCall { api.searchAssets(request.dto) }.assets.items.size
                }
                report += "  $name -> $count"
            }
        }

        println("Live search test:\n" + report.joinToString("\n"))
        assertTrue("The server refused ${failures.size} request(s):\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    private fun httpClient(token: String?): OkHttpClient = OkHttpClient.Builder()
        .callTimeout(90, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder().header("User-Agent", "ImmichTV-contract-test")
            if (token != null) request.header("Authorization", "Bearer $token")
            chain.proceed(request.build())
        }
        .build()
}
