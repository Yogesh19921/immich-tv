package app.immichtv.core.net

import app.immichtv.core.session.Session
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun reportsExpiredSessionOnlyWhenTheTokenWasSent() {
        server.enqueue(MockResponse.Builder().code(401).build())
        server.enqueue(MockResponse.Builder().code(401).build())
        val base = "http://${server.hostName}:${server.port}"

        // Without a session (login attempt with wrong credentials): not an expiry.
        client(null).newCall(Request.Builder().url("$base/api/auth/login").build()).execute().close()
        assertEquals(0, expired)

        client(session(base)).newCall(Request.Builder().url("$base/api/users/me").build()).execute().close()
        assertTrue(expired == 1)
    }
}
