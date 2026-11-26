package app.immichtv.core.net

import app.immichtv.core.session.Session
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class AuthInterceptorTest {
    private lateinit var server: MockWebServer
    private var expired = 0

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        expired = 0
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun session(serverUrl: String) = Session(
        serverUrl = serverUrl,
        apiBaseUrl = "$serverUrl/api/",
        accessToken = "secret-token",
        userId = "u1",
        userEmail = "a@b.c",
        userName = "A",
        isAdmin = false,
    )

    private fun client(session: Session?) = OkHttpClient.Builder()
        .addInterceptor(AuthInterceptor({ session }, "ImmichTV/test", { expired++ }))
        .build()

    @Test
    fun addsBearerTokenAndUserAgentForTheSignedInServer() {
        server.enqueue(MockResponse.Builder().code(200).body("{}").build())
        val base = "http://${server.hostName}:${server.port}"

        client(session(base)).newCall(Request.Builder().url("$base/api/users/me").build()).execute().close()

        val request = server.takeRequest()
        assertEquals("Bearer secret-token", request.headers["Authorization"])
        assertEquals("ImmichTV/test", request.headers["User-Agent"])
    }

    @Test
    fun neverSendsTheTokenToAnotherHost() {
        server.enqueue(MockResponse.Builder().code(200).body("{}").build())
        // Session belongs to a different host than the one being called.
        val other = session("http://immich.invalid:2283")

        client(other).newCall(Request.Builder().url("http://${server.hostName}:${server.port}/tile.png").build()).execute().close()

        assertNull(server.takeRequest().headers["Authorization"])
    }

    @Test
    fun reportsExpiredSessionOnlyWhenTheTokenWasSentAndTheServerRejectsIt() {
        server.enqueue(MockResponse.Builder().code(401).build())
        server.enqueue(MockResponse.Builder().code(401).build())
        server.enqueue(MockResponse.Builder().code(401).build())
        val base = "http://${server.hostName}:${server.port}"

        // Without a session (login attempt with wrong credentials): not an expiry, and nothing to validate.
        client(null).newCall(Request.Builder().url("$base/api/auth/login").build()).execute().close()
        assertEquals(0, expired)
        assertEquals(1, server.requestCount)

        // With a session: the 401 is followed by the check of the token, which is rejected too.
        client(session(base)).newCall(Request.Builder().url("$base/api/users/me").build()).execute().close()
        assertEquals(1, expired)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun keepsTheSessionWhenTheServerStillAcceptsTheToken() {
        server.enqueue(MockResponse.Builder().code(401).body("""{"message":"Elevated permission is required"}""").build())
        server.enqueue(MockResponse.Builder().code(200).body("""{"authStatus":true}""").build())
        val base = "http://${server.hostName}:${server.port}"

        val response = client(session(base)).newCall(Request.Builder().url("$base/api/timeline/buckets").build()).execute()

        // The caller still sees the original refusal, with its body.
        assertEquals(401, response.code)
        assertEquals("""{"message":"Elevated permission is required"}""", response.body.string())
        assertEquals(0, expired)
        server.takeRequest()
        val check = server.takeRequest()
        assertEquals("POST", check.method)
        assertEquals("/api/auth/validateToken", check.url.encodedPath)
        assertEquals("Bearer secret-token", check.headers["Authorization"])
        assertEquals("ImmichTV/test", check.headers["User-Agent"])
    }

    @Test
    fun theTokenCheckFollowsTheApiBaseOfAServerBehindAPathPrefix() {
        server.enqueue(MockResponse.Builder().code(401).build())
        server.enqueue(MockResponse.Builder().code(200).build())
        val base = "http://${server.hostName}:${server.port}"
        val prefixed = session(base).copy(apiBaseUrl = "$base/immich/api/")

        client(prefixed).newCall(Request.Builder().url("$base/immich/api/users/me").build()).execute().close()

        server.takeRequest()
        assertEquals("/immich/api/auth/validateToken", server.takeRequest().url.encodedPath)
    }

    @Test
    fun aRejectedTokenCheckExpiresTheSessionOnceWithoutCheckingAgain() {
        server.enqueue(MockResponse.Builder().code(401).build())
        server.enqueue(MockResponse.Builder().code(401).build())
        val base = "http://${server.hostName}:${server.port}"

        client(session(base)).newCall(Request.Builder().url("$base/api/users/me").build()).execute().close()

        assertEquals(1, expired)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun keepsTheSessionWhenTheTokenCannotBeChecked() {
        server.enqueue(MockResponse.Builder().code(401).build())
        server.enqueue(MockResponse.Builder().code(503).build())
        server.enqueue(MockResponse.Builder().code(401).build())
        server.enqueue(MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build())
        val base = "http://${server.hostName}:${server.port}"
        val noRetry = OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .addInterceptor(AuthInterceptor({ session(base) }, "ImmichTV/test", { expired++ }))
            .build()

        noRetry.newCall(Request.Builder().url("$base/api/users/me").build()).execute().close()
        noRetry.newCall(Request.Builder().url("$base/api/users/me").build()).execute().close()

        assertEquals(0, expired)
    }

    @Test
    fun otherStatusesNeverTriggerTheTokenCheck() {
        server.enqueue(MockResponse.Builder().code(400).build())
        server.enqueue(MockResponse.Builder().code(403).build())
        server.enqueue(MockResponse.Builder().code(500).build())
        val base = "http://${server.hostName}:${server.port}"
        val client = client(session(base))

        repeat(3) { client.newCall(Request.Builder().url("$base/api/users/me").build()).execute().close() }

        assertEquals(0, expired)
        assertEquals(3, server.requestCount)
    }
}
