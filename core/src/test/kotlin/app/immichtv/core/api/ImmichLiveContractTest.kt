package app.immichtv.core.api

import app.immichtv.core.api.generated.AssetVisibility
import app.immichtv.core.api.generated.LoginCredentialDto
import app.immichtv.core.api.generated.MetadataSearchDto
import app.immichtv.core.api.generated.PartnerDirection
import app.immichtv.core.api.generated.RandomSearchDto
import app.immichtv.core.api.generated.SmartSearchDto
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * Opt-in contract test against a real Immich server, to detect API drift early. It is skipped unless
 * `IMMICH_URL`, `IMMICH_EMAIL` and `IMMICH_PASSWORD` are set:
 *
 * ```
 * IMMICH_URL=https://demo.immich.app IMMICH_EMAIL=demo@immich.app IMMICH_PASSWORD=demo \
 *   ./gradlew :core:testDebugUnitTest --tests '*ImmichLiveContractTest*' --console=plain
 * ```
 *
 * `IMMICH_URL` is the server address; a trailing `/api` is accepted too. The test is strictly read-only: it logs
 * in, then issues GET requests plus `POST /auth/validateToken` and the search POSTs (metadata, smart, random).
 * Every operation is attempted even if an earlier one failed, and all failures are reported together.
 *
 * Besides "does it deserialize", a response also counts as drift when a value only decodes thanks to the enum
 * fallback, that is, the server sent an enum value this client does not know (it became `UNKNOWN`).
 */
class ImmichLiveContractTest {
    private val serverUrl = System.getenv("IMMICH_URL").orEmpty().trim()
    private val email = System.getenv("IMMICH_EMAIL").orEmpty()
    private val password = System.getenv("IMMICH_PASSWORD").orEmpty()

    private val failures = mutableListOf<String>()
    private val succeeded = mutableListOf<String>()

    @Before
    fun requireLiveServer() {
        assumeTrue(
            "Set IMMICH_URL, IMMICH_EMAIL and IMMICH_PASSWORD to run the live contract test",
            serverUrl.isNotEmpty() && email.isNotEmpty() && password.isNotEmpty(),
        )
    }

    @Test
    fun readOnlyOperationsDeserialize() = runBlocking {
        val apiBase = serverUrl.trimEnd('/').let { if (it.endsWith("/api")) "$it/" else "$it/api/" }
        val login = ImmichApiFactory.create(apiBase, httpClient(token = null))
            .login(LoginCredentialDto(email = email, password = password))
        val api = ImmichApiFactory.create(apiBase, httpClient(token = login.accessToken))

        // Server and configuration
        probe("validateAccessToken") { api.validateAccessToken() }
        val version = probe("getServerVersion") { api.getServerVersion() }
        if (version != null && version.major != 3) {
            failures += "getServerVersion: server is v${version.major}.${version.minor}.${version.patch}, this client targets v3.x"
        }
        val features = probe("getServerFeatures") { api.getServerFeatures() }
        probe("getServerConfig") { api.getServerConfig() }
        probe("getPublicConfig") { api.getPublicConfig() }
        probe("getUserConfig") { api.getUserConfig() }

        // Current user
        probe("getMyUser") { api.getMyUser() }
        probe("getMyPreferences") { api.getMyPreferences() }

        // Timeline
        val buckets = probe("getTimeBuckets") {
            api.getTimeBuckets(visibility = AssetVisibility.TIMELINE, withStacked = true, withPartners = true)
        }
        buckets?.firstOrNull()?.let { bucket ->
            probe("getTimeBucket") {
                api.getTimeBucket(
                    timeBucket = bucket.timeBucket,
                    visibility = AssetVisibility.TIMELINE,
                    withStacked = true,
                    withPartners = true,
                    withCoordinates = true,
                )
            }
        }

        // Search
        val found = probe("searchAssets") { api.searchAssets(MetadataSearchDto(size = 3, withExif = true, withPeople = true)) }
        if (features?.smartSearch == true) {
            probe("searchSmart") { api.searchSmart(SmartSearchDto(query = "beach", size = 3)) }
        }
        probe("searchRandom") { api.searchRandom(RandomSearchDto(size = 3)) }
        probe("getExploreData") { api.getExploreData() }
        probe("getAssetsByCity") { api.getAssetsByCity() }
        probe("getMapMarkers") { api.getMapMarkers() }
        found?.assets?.items?.firstOrNull()?.let { asset -> probe("getAssetInfo") { api.getAssetInfo(asset.id) } }

        // Library
        val albums = probe("getAllAlbums") { api.getAllAlbums() }
        albums?.firstOrNull()?.let { album -> probe("getAlbumInfo") { api.getAlbumInfo(album.id) } }
        val people = probe("getAllPeople") { api.getAllPeople(size = 10) }
        people?.people?.firstOrNull()?.let { person -> probe("getPerson") { api.getPerson(person.id) } }
        probe("searchMemories") { api.searchMemories() }
        probe("searchStacks") { api.searchStacks() }
        probe("getAllTags") { api.getAllTags() }
        probe("getUniqueOriginalPaths") { api.getUniqueOriginalPaths() }

        // Sharing
        probe("getAllSharedLinks") { api.getAllSharedLinks() }
        probe("getPartners") { api.getPartners(PartnerDirection.SHARED_BY) }

        println("Live contract test: ${succeeded.size} operations deserialized: ${succeeded.joinToString()}")
        assertTrue(
            "API drift against $apiBase (${failures.size} problem(s)):\n" + failures.joinToString("\n"),
            failures.isEmpty(),
        )
    }

    private suspend inline fun <reified T : Any> probe(name: String, call: () -> T): T? {
        val value = try {
            call()
        } catch (e: Throwable) {
            failures += "$name failed: ${e.javaClass.simpleName}: ${e.message?.take(600)}"
            return null
        }
        if (DriftAudit.hasCoercedEnum(value)) {
            failures += "$name returned a value this client maps to UNKNOWN (new enum value on the server?)"
        } else {
            succeeded += name
        }
        return value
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
