package app.immichtv.core.data

import app.immichtv.core.api.Fixtures
import app.immichtv.core.api.ImmichApiFactory
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** [ImmichTimelineBackend] puts the filter on the wire; here the map's `bbox` in particular. */
class ImmichTimelineBackendTest {
    private lateinit var server: MockWebServer
    private lateinit var backend: ImmichTimelineBackend

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        backend = ImmichTimelineBackend(ImmichApiFactory.create(server.url("/api/").toString(), OkHttpClient()))
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun json(body: String) {
        server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", "application/json; charset=utf-8").body(body).build())
    }

    private fun takeRequest(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS)!!

    @Test
    fun theBboxIsSentToBothTimelineEndpoints() = runTest {
        json(Fixtures.text("timeline-buckets"))
        json(Fixtures.text("timeline-bucket-plain"))
        val filter = TimelineFilter(bbox = "-0.5,51.2,0.4,51.7", withStacked = true)

        val buckets = backend.buckets(filter)
        val assets = backend.bucket(filter, "2025-04-01")

        val bucketsRequest = takeRequest()
        val bucketRequest = takeRequest()
        assertEquals("/api/timeline/buckets", bucketsRequest.url.encodedPath)
        assertEquals("-0.5,51.2,0.4,51.7", bucketsRequest.url.queryParameter("bbox"))
        assertEquals("/api/timeline/bucket", bucketRequest.url.encodedPath)
        assertEquals("-0.5,51.2,0.4,51.7", bucketRequest.url.queryParameter("bbox"))
        assertEquals("2025-04-01", bucketRequest.url.queryParameter("timeBucket"))
        assertEquals("true", bucketRequest.url.queryParameter("withStacked"))
        assertEquals(6, buckets.size)
        assertEquals(4, assets.size)
    }

    @Test
    fun withoutABboxNoBboxIsSent() = runTest {
        json(Fixtures.text("timeline-buckets"))
        json(Fixtures.text("timeline-bucket-plain"))
        val filter = TimelineFilter()

        backend.buckets(filter)
        backend.bucket(filter, "2025-04-01")

        listOf(takeRequest(), takeRequest()).forEach { request ->
            assertFalse(request.url.toString(), "bbox" in request.url.queryParameterNames)
            assertEquals("timeline", request.url.queryParameter("visibility"))
        }
    }
}
