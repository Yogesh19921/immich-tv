package app.immichtv.core.api

import app.immichtv.core.api.generated.AssetBulkDeleteDto
import app.immichtv.core.api.generated.AssetOrder
import app.immichtv.core.api.generated.AssetOrderBy
import app.immichtv.core.api.generated.AssetTypeEnum
import app.immichtv.core.api.generated.AssetVisibility
import app.immichtv.core.api.generated.ImmichApi
import app.immichtv.core.api.generated.LoginCredentialDto
import app.immichtv.core.api.generated.MetadataSearchDto
import app.immichtv.core.api.generated.PartnerDirection
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

/** Proves [ImmichApiFactory] sends the URLs, query parameters and bodies the Immich API expects. */
class ImmichApiFactoryTest {
    private lateinit var server: MockWebServer
    private lateinit var api: ImmichApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = ImmichApiFactory.create(server.url("/api/").toString(), OkHttpClient())
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun json(body: String, code: Int = 200) {
        server.enqueue(
            MockResponse.Builder().code(code).addHeader("Content-Type", "application/json; charset=utf-8").body(body).build(),
        )
    }

    private fun noContent() {
        server.enqueue(MockResponse.Builder().code(204).build())
    }

    private fun takeRequest(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS)!!

    private fun RecordedRequest.queryParameters(): Map<String, List<String?>> =
        url.queryParameterNames.associateWith { url.queryParameterValues(it) }

    private fun RecordedRequest.bodyJson(): JsonElement = Json.parseToJsonElement(body!!.utf8())

    // ---- URLs and query parameters ----------------------------------------------------------------

    @Test
    fun getTimeBucketSendsFiltersAsQueryParameters() = runTest {
        json(Fixtures.text("timeline-bucket-plain"))

        val bucket = api.getTimeBucket(
            timeBucket = "2025-04-01",
            visibility = AssetVisibility.TIMELINE,
            order = AssetOrder.DESC,
            orderBy = AssetOrderBy.TAKEN_AT,
            withStacked = true,
            withPartners = true,
            withCoordinates = false,
        )

        val request = takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/timeline/bucket", request.url.encodedPath)
        assertEquals(
            mapOf(
                "timeBucket" to listOf("2025-04-01"),
                "visibility" to listOf("timeline"),
                "order" to listOf("desc"),
                "orderBy" to listOf("takenAt"),
                "withStacked" to listOf("true"),
                "withPartners" to listOf("true"),
                "withCoordinates" to listOf("false"),
            ),
            request.queryParameters(),
        )
        assertEquals(4, bucket.id.size)
        assertEquals(listOf("9c106ab1-b763-4471-8689-bde8b604ee5f", "3"), bucket.stack!![1])
    }

    @Test
    fun getTimeBucketsOmitsUnsetFilters() = runTest {
        json(Fixtures.text("timeline-buckets"))

        val buckets = api.getTimeBuckets()

        val request = takeRequest()
        assertEquals("/api/timeline/buckets", request.url.encodedPath)
        assertNull(request.url.query)
        assertEquals(6, buckets.size)
    }

    @Test
    fun enumParametersUseTheirWireValue() = runTest {
        json(Fixtures.text("partners"))

        val partners = api.getPartners(direction = PartnerDirection.SHARED_BY)

        assertEquals("shared-by", takeRequest().url.queryParameter("direction"))
        assertEquals(3, partners.size)
    }

    @Test
    fun keywordNamedQueryParameterIsRenamedButKeepsItsWireName() = runTest {
        json("[]")

        api.searchMemories(forDate = "2026-11-25", size = 10)

        val request = takeRequest()
        assertEquals("/api/memories", request.url.encodedPath)
        assertEquals("2026-11-25", request.url.queryParameter("for"))
        assertEquals("10", request.url.queryParameter("size"))
    }

    @Test
    fun pathParametersAreSubstitutedAndEncoded() = runTest {
        json(Fixtures.text("album-info"))

        val album = api.getAlbumInfo(id = "4cc68481 2b52", key = "share-key")

        val request = takeRequest()
        assertEquals("/api/albums/4cc68481%202b52", request.url.encodedPath)
        assertEquals("share-key", request.url.queryParameter("key"))
        assertEquals(5, album.assetCount)
    }

    @Test
    fun baseUrlWithoutTrailingSlashIsNormalized() = runTest {
        val noSlash = server.url("/api").toString()
        assertTrue(!noSlash.endsWith("/"))
        val normalized = ImmichApiFactory.create(noSlash, OkHttpClient())
        json("""{"res":"pong"}""")

        assertEquals("pong", normalized.pingServer().res)

        assertEquals("/api/server/ping", takeRequest().url.encodedPath)
    }

    // ---- request bodies -----------------------------------------------------------------------------

    @Test
    fun searchAssetsPostsOnlyTheFieldsThatWereSet() = runTest {
        json(Fixtures.text("search-metadata"))

        val result = api.searchAssets(
            MetadataSearchDto(
                size = 3,
                withExif = true,
                type = AssetTypeEnum.IMAGE,
                visibility = AssetVisibility.TIMELINE,
                personIds = listOf("p-1", "p-2"),
                takenAfter = "2024-01-01T00:00:00.000Z",
            ),
        )

        val request = takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/search/metadata", request.url.encodedPath)
        assertEquals("application/json; charset=UTF-8", request.headers["Content-Type"])
        assertEquals(
            Json.parseToJsonElement(
                """{"personIds":["p-1","p-2"],"size":3,"takenAfter":"2024-01-01T00:00:00.000Z",""" +
                    """"type":"IMAGE","visibility":"timeline","withExif":true}""",
            ),
            request.bodyJson(),
        )
        assertEquals(3, result.assets.items.size)
        assertEquals("Canon", result.assets.items.first().exifInfo!!.make)
    }

    @Test
    fun loginPostsCredentialsAndParsesTheToken() = runTest {
        json(Fixtures.text("auth-login"), code = 201)

        val login = api.login(LoginCredentialDto(email = "demo@immich.app", password = "demo"))

        val request = takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/auth/login", request.url.encodedPath)
        assertEquals(Json.parseToJsonElement("""{"email":"demo@immich.app","password":"demo"}"""), request.bodyJson())
        assertEquals("dummy-access-token", login.accessToken)
    }

    @Test
    fun deleteCanCarryAJsonBody() = runTest {
        noContent()

        api.deleteAssets(AssetBulkDeleteDto(ids = listOf("a", "b"), force = true))

        val request = takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/api/assets", request.url.encodedPath)
        assertEquals(Json.parseToJsonElement("""{"ids":["a","b"],"force":true}"""), request.bodyJson())
    }

    // ---- responses ------------------------------------------------------------------------------------

    @Test
    fun noContentResponsesReturnUnit() = runTest {
        noContent()
        noContent()

        assertEquals(Unit, api.deleteAlbum("album-1"))
        assertEquals(Unit, api.lockAuthSession())

        val delete = takeRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("/api/albums/album-1", delete.url.encodedPath)
        val lock = takeRequest()
        assertEquals("POST", lock.method)
        assertEquals("/api/auth/session/lock", lock.url.encodedPath)
    }

    @Test
    fun httpErrorsSurfaceAsHttpException() = runTest {
        json("""{"message":"Invalid user token","error":"Unauthorized","statusCode":401}""", code = 401)

        try {
            api.getMyUser()
            fail("expected HttpException")
        } catch (e: HttpException) {
            assertEquals(401, e.code())
            assertTrue(e.response()!!.errorBody()!!.string().contains("Invalid user token"))
        }
    }

    // ---- transport ----------------------------------------------------------------------------------------

    @Test
    fun usesTheSuppliedClientAndAddsNoAuthOfItsOwn() = runTest {
        json("""{"res":"pong"}""")
        json("""{"res":"pong"}""")

        api.pingServer()
        assertNull(takeRequest().headers["Authorization"])

        val authenticated = ImmichApiFactory.create(
            server.url("/api/").toString(),
            OkHttpClient.Builder().addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer test-token").build())
            }.build(),
        )
        authenticated.pingServer()
        assertEquals("Bearer test-token", takeRequest().headers["Authorization"])
    }

    // ---- the generated interface as a whole -----------------------------------------------------------------

    @Test
    fun everyGeneratedOperationIsAValidRetrofitServiceMethod() {
        // Retrofit only checks a method (annotations, parameter and return types, converters) on its first call,
        // so a bad signature would otherwise crash at runtime. Eager validation checks all of them at once.
        val retrofit = Retrofit.Builder()
            .baseUrl("http://localhost/api/")
            .addConverterFactory(ImmichJson.asConverterFactory("application/json; charset=UTF-8".toMediaType()))
            .validateEagerly(true)
            .build()

        retrofit.create(ImmichApi::class.java)
    }
}
