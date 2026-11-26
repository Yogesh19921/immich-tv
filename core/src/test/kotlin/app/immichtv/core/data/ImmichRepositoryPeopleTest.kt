package app.immichtv.core.data

import app.immichtv.core.api.ImmichApiFactory
import app.immichtv.core.net.ApiError
import kotlinx.coroutines.test.runTest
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
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** The people reads of [ImmichRepository], driven through the real Retrofit client against a MockWebServer. */
class ImmichRepositoryPeopleTest {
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

    private fun nextRequest(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS) ?: throw AssertionError("no request arrived")

    private fun person(id: String, name: String = "", hidden: Boolean = false, favorite: Boolean? = null, birthDate: String? = null) =
        buildString {
            append("{\"id\":\"$id\",\"name\":\"$name\",\"thumbnailPath\":\"\",\"isHidden\":$hidden")
            if (favorite != null) append(",\"isFavorite\":$favorite")
            if (birthDate != null) append(",\"birthDate\":\"$birthDate\"")
            append("}")
        }

    private fun page(vararg people: String, hasNext: Boolean?): String = buildString {
        append("{\"people\":[${people.joinToString(",")}],\"total\":${people.size},\"hidden\":0")
        if (hasNext != null) append(",\"hasNextPage\":$hasNext")
        append("}")
    }

    @Test
    fun peopleAreMappedWithFavoriteHiddenAndBirthDate() = runTest {
        respondJson(
            page(
                person("p1", "Mia", favorite = true, birthDate = "2020-02-29"),
                person("p2", hidden = true, birthDate = "1990-05-17T00:00:00.000Z"),
                person("p3", "Ava", birthDate = "not a date"),
                hasNext = false,
            ),
        )

        val people = repository.people().people

        assertEquals(
            listOf(
                PersonItem("p1", "Mia", isFavorite = true, birthDate = LocalDate.of(2020, 2, 29)),
                PersonItem("p2", "", isHidden = true, birthDate = LocalDate.of(1990, 5, 17)),
                PersonItem("p3", "Ava", birthDate = null),
            ),
            people,
        )
    }

    @Test
    fun allPeopleReadsEveryPageIncludingHiddenOnes() = runTest {
        respondJson(page(person("p1", "Mia"), person("p2"), hasNext = true))
        respondJson(page(person("p3", "Noah"), hasNext = false))

        val people = repository.allPeople(pageSize = 2)

        assertEquals(listOf("p1", "p2", "p3"), people.map { it.id })
        val first = nextRequest()
        assertEquals("/api/people", first.url.encodedPath)
        assertEquals("1", first.url.queryParameter("page"))
        assertEquals("2", first.url.queryParameter("size"))
        assertEquals("true", first.url.queryParameter("withHidden"))
        assertEquals("2", nextRequest().url.queryParameter("page"))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun allPeopleStopsAtTheLimit() = runTest {
        respondJson(page(person("p1"), person("p2"), hasNext = true))
        respondJson(page(person("p3"), person("p4"), hasNext = true))

        val people = repository.allPeople(pageSize = 2, limit = 3)

        assertEquals(listOf("p1", "p2", "p3"), people.map { it.id })
        assertEquals("a third page would only be thrown away", 2, server.requestCount)
    }

    @Test
    fun allPeopleOnAServerWithoutPagingIsOnePage() = runTest {
        respondJson(page(person("p1"), person("p2"), hasNext = null))

        assertEquals(listOf("p1", "p2"), repository.allPeople().map { it.id })
        assertEquals(1, server.requestCount)
    }

    @Test
    fun allPeopleDoesNotLoopOnAnEmptyPageThatClaimsThereIsMore() = runTest {
        respondJson(page(hasNext = true))

        assertTrue(repository.allPeople().isEmpty())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun allPeopleCanLeaveHiddenOnesOut() = runTest {
        respondJson(page(person("p1"), hasNext = false))

        repository.allPeople(withHidden = false)

        assertEquals("false", nextRequest().url.queryParameter("withHidden"))
    }

    @Test
    fun personPhotoCountComesFromThePersonStatistics() = runTest {
        respondJson("""{"assets":128}""")

        assertEquals(128, repository.personPhotoCount("p1"))

        val request = nextRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/people/p1/statistics", request.url.encodedPath)
    }

    @Test
    fun aServerErrorSurfacesAsAnApiError() = runTest {
        respondJson("""{"message":"boom"}""", code = 500)

        try {
            repository.allPeople()
            fail("expected an ApiError")
        } catch (e: ApiError.Server) {
            assertEquals(500, e.code)
        }
    }
}
