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
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** The reads behind the Partners and Trash screens, driven through the real Retrofit client. */
class ImmichRepositoryLibraryTest {
    private lateinit var server: MockWebServer
    private lateinit var repository: ImmichRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        repository = ImmichRepository(ImmichApiFactory.create(server.url("/api/").toString(), OkHttpClient()))
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun respondJson(body: String, code: Int = 200) {
        server.enqueue(MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build())
    }

    private fun nextRequest(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS)!!

    @Test
    fun partnersAreTheUsersSharingTheirLibraryWithMe() = runTest {
        respondJson(Fixtures.text("partners"))

        val partners = repository.partners()

        val request = nextRequest()
        assertEquals("/api/partners", request.url.encodedPath)
        assertEquals("shared-with", request.url.queryParameter("direction"))
        assertEquals(listOf("Alex" to false, "Bob" to false, "Mich" to true), partners.map { it.name to it.inTimeline })
    }

    @Test
    fun partnersSharedByMeAreTheUsersIShareMyLibraryWith() = runTest {
        respondJson(Fixtures.text("partners"))

        val partners = repository.partnersSharedByMe()

        val request = nextRequest()
        assertEquals("/api/partners", request.url.encodedPath)
        assertEquals("shared-by", request.url.queryParameter("direction"))
        assertEquals(
            PartnerItem(id = "0025cccf-27ca-4973-9be1-ffb549b10441", name = "Alex", email = "alex@immich.app", inTimeline = false),
            partners.first(),
        )
        assertEquals(3, partners.size)
    }

    @Test
    fun partnersSharedByMeTreatAMissingInTimelineAsOff() = runTest {
        respondJson(
            """[{"id":"u1","name":"Sam","email":"sam@immich.app","profileImagePath":"","avatarColor":"gray","profileChangedAt":"2026-01-22T14:51:07.763781+00:00"}]""",
        )

        assertEquals(listOf(PartnerItem("u1", "Sam", "sam@immich.app", inTimeline = false)), repository.partnersSharedByMe())
    }

    @Test
    fun trashDaysIsReadFromTheServerConfig() = runTest {
        respondJson(Fixtures.text("server-config").replace("\"trashDays\": 30", "\"trashDays\": 7"))

        assertEquals(7, repository.trashDays())

        assertEquals("/api/server/config", nextRequest().url.encodedPath)
    }
}
