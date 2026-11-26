package app.immichtv.core.net

import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ServerDiscoveryTest {
    private lateinit var server: MockWebServer
    private val discovery = ServerDiscovery(OkHttpClient())

    @Before
    fun setUp() {
        server = MockWebServer()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun serve(wellKnown: String?, pingPath: String = "/api/server/ping", pong: Boolean = true) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path == "/.well-known/immich" && wellKnown != null -> MockResponse.Builder().code(200).body(wellKnown).build()
                    path == pingPath && pong -> MockResponse.Builder().code(200).body("""{"res":"pong"}""").build()
                    else -> MockResponse.Builder().code(404).body("""{"message":"Not Found"}""").build()
                }
            }
        }
        server.start()
    }

    @Test
    fun resolvesAddressWithoutSchemeUsingWellKnown() = runBlocking {
        serve(wellKnown = """{"api":{"endpoint":"/api"}}""")

        val resolved = discovery.resolve("localhost:${server.port}")

        assertEquals("http://localhost:${server.port}", resolved.baseUrl)
        assertEquals("http://localhost:${server.port}/api/", resolved.apiBaseUrl)
    }

    @Test
    fun fallsBackToApiWhenWellKnownIsMissing() = runBlocking {
        serve(wellKnown = null)

        val resolved = discovery.resolve("http://localhost:${server.port}/")

        assertEquals("http://localhost:${server.port}/api/", resolved.apiBaseUrl)
    }

    @Test
    fun stripsTrailingApiAndHonoursCustomEndpoint() = runBlocking {
        serve(wellKnown = """{"api":{"endpoint":"/custom/api"}}""", pingPath = "/custom/api/server/ping")

        val resolved = discovery.resolve("http://localhost:${server.port}/api")

        assertEquals("http://localhost:${server.port}", resolved.baseUrl)
        assertEquals("http://localhost:${server.port}/custom/api/", resolved.apiBaseUrl)
    }

    @Test
    fun reportsNotImmichWhenPingFails() = runBlocking {
        serve(wellKnown = null, pong = false)

        try {
            discovery.resolve("http://localhost:${server.port}")
            fail("expected a ServerConnectionException")
        } catch (e: ServerConnectionException) {
            assertEquals(ServerConnectionException.Reason.NOT_IMMICH, e.reason)
        }
    }

    @Test
    fun reportsUnreachableForClosedPort() = runBlocking {
        serve(wellKnown = null)
        val port = server.port
        server.close()

        try {
            discovery.resolve("http://localhost:$port")
            fail("expected a ServerConnectionException")
        } catch (e: ServerConnectionException) {
            assertEquals(ServerConnectionException.Reason.UNREACHABLE, e.reason)
        }
    }

    @Test
    fun candidateOrderPrefersHttpOnLanAndHttpsOtherwise() {
        fun order(input: String) = ServerDiscovery.candidateBaseUrls(input).map { it.scheme }

        assertEquals(listOf("http", "https"), order("192.168.1.5:2283"))
        assertEquals(listOf("http", "https"), order("immich.local"))
        assertEquals(listOf("https", "http"), order("photos.example.com"))
        assertEquals(listOf("https"), order("https://photos.example.com/"))
        assertEquals(listOf("http"), order("http://nas:2283"))
        assertTrue(ServerDiscovery.candidateBaseUrls("   ").isEmpty())
    }
}
