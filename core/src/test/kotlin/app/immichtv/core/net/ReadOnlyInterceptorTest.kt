package app.immichtv.core.net

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ReadOnlyInterceptorTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private val client = OkHttpClient.Builder().addInterceptor(ReadOnlyInterceptor()).build()

    private fun url(path: String) = "http://${server.hostName}:${server.port}$path"

    @Test
    fun readsAndTheSessionAndSearchPostsAreAllowed() {
        assertTrue(ReadOnlyInterceptor.isAllowed("GET", "/api/assets/1/thumbnail"))
        assertTrue(ReadOnlyInterceptor.isAllowed("HEAD", "/api/assets/1/original"))
        assertTrue(ReadOnlyInterceptor.isAllowed("POST", "/api/search/metadata"))
        assertTrue(ReadOnlyInterceptor.isAllowed("POST", "/api/search/smart"))
        assertTrue(ReadOnlyInterceptor.isAllowed("POST", "/api/search/random"))
        assertTrue(ReadOnlyInterceptor.isAllowed("POST", "/api/auth/login"))
        assertTrue(ReadOnlyInterceptor.isAllowed("POST", "/api/auth/logout"))
        assertTrue(ReadOnlyInterceptor.isAllowed("POST", "/api/auth/validateToken"))
        assertTrue(ReadOnlyInterceptor.isAllowed("POST", "/api/auth/session/unlock"))
        assertTrue(ReadOnlyInterceptor.isAllowed("POST", "/api/auth/session/lock"))
    }

    @Test
    fun aProxyPrefixInFrontOfTheApiDoesNotChangeTheRules() {
        assertTrue(ReadOnlyInterceptor.isAllowed("POST", "/photos/api/search/smart"))
        assertFalse(ReadOnlyInterceptor.isAllowed("PUT", "/photos/api/assets"))
    }

    @Test
    fun everythingThatChangesSomethingIsRefused() {
        assertFalse(ReadOnlyInterceptor.isAllowed("PUT", "/api/assets"))
        assertFalse(ReadOnlyInterceptor.isAllowed("PATCH", "/api/albums/1"))
        assertFalse(ReadOnlyInterceptor.isAllowed("DELETE", "/api/assets"))
        assertFalse(ReadOnlyInterceptor.isAllowed("POST", "/api/assets"))
        assertFalse(ReadOnlyInterceptor.isAllowed("POST", "/api/albums"))
        assertFalse(ReadOnlyInterceptor.isAllowed("POST", "/api/shared-links"))
        assertFalse(ReadOnlyInterceptor.isAllowed("POST", "/api/people/merge"))
        assertFalse(ReadOnlyInterceptor.isAllowed("POST", "/api/auth/pin-code"))
        assertFalse(ReadOnlyInterceptor.isAllowed("POST", "/api/trash/empty"))
        // Only the search routes, not anything that merely starts with the word.
        assertFalse(ReadOnlyInterceptor.isAllowed("POST", "/api/searchable"))
    }

    @Test
    fun aRefusedRequestNeverReachesTheServer() {
        val body = "{}".toRequestBody()

        try {
            client.newCall(Request.Builder().url(url("/api/assets")).put(body).build()).execute()
            fail("the PUT should have been refused")
        } catch (e: ReadOnlyViolation) {
            assertTrue(e.message!!.contains("PUT /api/assets"))
        }

        assertEquals(0, server.requestCount)
    }

    @Test
    fun anAllowedRequestIsSent() {
        server.enqueue(MockResponse.Builder().code(200).body("{}").build())

        client.newCall(Request.Builder().url(url("/api/search/metadata")).post("{}".toRequestBody()).build()).execute().close()

        assertEquals("/api/search/metadata", server.takeRequest().url.encodedPath)
    }
}
