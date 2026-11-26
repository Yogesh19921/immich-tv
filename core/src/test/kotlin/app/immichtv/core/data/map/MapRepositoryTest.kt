package app.immichtv.core.data.map

import app.immichtv.core.api.Fixtures
import app.immichtv.core.api.ImmichApiFactory
import app.immichtv.core.net.ApiError
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class MapRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var repository: MapRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        repository = MapRepository(ImmichApiFactory.create(server.url("/api/").toString(), OkHttpClient()))
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun json(body: String, code: Int = 200) {
        server.enqueue(MockResponse.Builder().code(code).addHeader("Content-Type", "application/json; charset=utf-8").body(body).build())
    }

    private fun takeRequest(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS)!!

    /** The demo server's config with the tile host swapped so a test cannot pass on the built-in defaults. */
    private fun fixture(name: String) = Fixtures.text(name).replace("tiles.immich.cloud", "tiles.example.org")

    private inline fun <reified T : Throwable> failureOf(block: () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw e
        }
        fail("Expected ${T::class.java.simpleName}")
        throw IllegalStateException()
    }

    // ---- style -------------------------------------------------------------------------------------

    @Test
    fun styleUrlsComeFromTheServerConfigAndAreFetchedOnce() = runTest {
        json(fixture("server-config"))

        assertEquals("https://tiles.example.org/v1/style/dark.json", repository.styleUrl())
        assertEquals("https://tiles.example.org/v1/style/light.json", repository.styleUrl(dark = false))
        assertEquals("https://tiles.example.org/v1/style/dark.json", repository.styleUrl(dark = true))

        assertEquals(1, server.requestCount)
        assertEquals("/api/server/config", takeRequest().url.encodedPath)
    }

    @Test
    fun aServerWithoutTheOldConfigEndpointIsAskedForThePublicConfig() = runTest {
        json("{}", code = 404)
        json(fixture("public-config"))

        assertEquals("https://tiles.example.org/v1/style/dark.json", repository.styleUrl())

        assertEquals("/api/server/config", takeRequest().url.encodedPath)
        assertEquals("/api/public/config", takeRequest().url.encodedPath)
    }

    @Test
    fun anUnreadableConfigFallsBackToThePublicConfigToo() = runTest {
        json("""{"unexpected":true}""")
        json(fixture("public-config"))

        assertEquals("https://tiles.example.org/v1/style/light.json", repository.styleUrl(dark = false))
    }

    @Test
    fun blankStyleUrlsFallBackToImmichsOwnTileServer() = runTest {
        json(
            Fixtures.text("server-config")
                .replace("https://tiles.immich.cloud/v1/style/dark.json", "")
                .replace("https://tiles.immich.cloud/v1/style/light.json", "  "),
        )

        assertEquals(MapRepository.DEFAULT_DARK_STYLE, repository.styleUrl())
        assertEquals(MapRepository.DEFAULT_LIGHT_STYLE, repository.styleUrl(dark = false))
    }

    @Test
    fun noConfigAtAllFallsBackToImmichsOwnTileServer() = runTest {
        json("{}", code = 404)
        json("{}", code = 404)

        assertEquals(MapRepository.DEFAULT_DARK_STYLE, repository.styleUrl())
        assertEquals(MapRepository.DEFAULT_LIGHT_STYLE, repository.styleUrl(dark = false))
    }

    @Test
    fun aBrokenServerIsReportedNotHiddenBehindTheDefaults() = runTest {
        json("{}", code = 500)

        val error = failureOf<ApiError.Server> { repository.styleUrl() }

        assertEquals(500, error.code)
    }

    @Test
    fun aFailedLookupIsNotRememberedSoARetryCanSucceed() = runTest {
        json("{}", code = 500)
        json(fixture("server-config"))

        failureOf<ApiError.Server> { repository.styleUrl() }

        assertEquals("https://tiles.example.org/v1/style/dark.json", repository.styleUrl())
    }

    @Test
    fun anUnreachableServerIsReportedAsANetworkError() = runTest {
        val unreachable = MapRepository(ImmichApiFactory.create("http://127.0.0.1:1/api/", OkHttpClient()))

        failureOf<ApiError.Network> { unreachable.styleUrl() }
    }

    // ---- markers and areas -------------------------------------------------------------------------

    @Test
    fun markersAreTheServersMapMarkers() = runTest {
        json(Fixtures.text("map-markers"))

        val markers = repository.markers()

        assertEquals("/api/map/markers", takeRequest().url.encodedPath)
        assertEquals(5, markers.size)
        with(markers.first()) {
            assertEquals("11b84a96-f89e-4059-988f-67cb50a807dd", assetId)
            assertEquals(44.146094, latitude, 0.0)
            assertEquals(9.643879, longitude, 0.0)
            assertEquals("Monterosso al Mare", city)
            assertEquals("Italy", country)
        }
    }

    @Test
    fun assetsInBoundsLoadsMonthsNewestFirstUntilTheLimitIsMet() = runTest {
        json(Fixtures.text("timeline-buckets"))
        json(Fixtures.text("timeline-bucket-plain"))
        json(Fixtures.text("timeline-bucket"))

        val assets = repository.assetsInBounds(bbox = "11.07,49.41,11.11,49.45", limit = 6)

        assertEquals(6, assets.size)
        val requests = List(3) { takeRequest() }
        assertEquals(3, server.requestCount)
        assertEquals(
            listOf("/api/timeline/buckets", "/api/timeline/bucket", "/api/timeline/bucket"),
            requests.map { it.url.encodedPath },
        )
        assertEquals(listOf("2025-04-01", "2025-03-01"), requests.drop(1).map { it.url.queryParameter("timeBucket") })
        requests.forEach { assertEquals("11.07,49.41,11.11,49.45", it.url.queryParameter("bbox")) }
        assertEquals("desc", requests.first().url.queryParameter("order"))
    }

    @Test
    fun assetsInBoundsStopsAfterTheFirstMonthWhenItIsEnough() = runTest {
        json(Fixtures.text("timeline-buckets"))
        json(Fixtures.text("timeline-bucket-plain"))

        val assets = repository.assetsInBounds(bbox = "11.07,49.41,11.11,49.45", limit = 4)

        assertEquals(4, assets.size)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun assetsInBoundsRefusesAMalformedBox() = runTest {
        failureOf<IllegalArgumentException> { repository.assetsInBounds(bbox = "11.07,49.41") }

        assertEquals(0, server.requestCount)
    }

    @Test
    fun anAreaTimelineLoadsItsMonthsFromTheBox() = runTest {
        json(Fixtures.text("timeline-buckets"))
        val source = repository.areaTimeline(key = "map:area", bbox = "170,-20,-170,20", scope = backgroundScope)

        source.refresh()

        val request = takeRequest()
        assertEquals("/api/timeline/buckets", request.url.encodedPath)
        assertEquals("170,-20,-170,20", request.url.queryParameter("bbox"))
        assertEquals("true", request.url.queryParameter("withPartners"))
        assertEquals(163, source.timeline.value.total)
        assertNull(source.timeline.value.error)
    }
}
