package app.immichtv.core.data.actions

import app.immichtv.core.api.Fixtures
import app.immichtv.core.api.ImmichApiFactory
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.TagItem
import app.immichtv.core.net.ApiError
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Modifier
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

/**
 * Drives [ImmichActions] against a MockWebServer through the real Retrofit client and checks, for every function,
 * the HTTP method, path, query and JSON body it sends and how it maps the answer.
 */
class ImmichActionsTest {
    private lateinit var server: MockWebServer
    private lateinit var actions: ImmichActions

    // 2026-11-26 00:41:22.123456 UTC, which is 02:41 in the UTC+2 zone the actions are asked to use.
    private val clock = Clock.fixed(Instant.parse("2026-11-26T00:41:22.123456Z"), ZoneOffset.ofHours(2))

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        actions = newActions()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun newActions(currentUserId: String? = null, serverUrl: String = SERVER_URL) =
        ImmichActions(ImmichApiFactory.create(server.url("/api/").toString(), OkHttpClient()), serverUrl, currentUserId, clock)

    // ---- Test helpers ----------------------------------------------------------------------

    private fun respondJson(body: String, code: Int = 200) {
        server.enqueue(MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build())
    }

    private fun respondEmpty(code: Int = 204) {
        server.enqueue(MockResponse.Builder().code(code).build())
    }

    private fun nextRequest(): RecordedRequest =
        server.takeRequest(5, TimeUnit.SECONDS) ?: throw AssertionError("no request arrived")

    /** Checks the next request: [path] is relative to `/api/`, [query] and [body] must match exactly. */
    private fun expectRequest(method: String, path: String, query: Map<String, String> = emptyMap(), body: String? = null) {
        val request = nextRequest()
        val label = "$method $path"
        assertEquals("$label: method", method, request.method)
        assertEquals("$label: path", "/api/$path", request.url.encodedPath)
        assertEquals("$label: query", query, request.url.queryParameterNames.associateWith { request.url.queryParameter(it)!! })
        if (body == null) {
            assertEquals("$label: body size", 0L, request.bodySize)
        } else {
            assertEquals("$label: body", Json.parseToJsonElement(body), Json.parseToJsonElement(request.body!!.utf8()))
        }
    }

    private fun assertSentNothing() = assertEquals("requests sent", 0, server.requestCount)

    private suspend inline fun <reified E : Throwable> failureOf(block: () -> Unit): E {
        try {
            block()
        } catch (e: Throwable) {
            if (e is E) return e
            throw AssertionError("expected ${E::class.simpleName} but got $e", e)
        }
        throw AssertionError("expected ${E::class.simpleName} but nothing was thrown")
    }

    private fun fixtureObject(name: String, index: Int = 0): JsonObject =
        Json.parseToJsonElement(Fixtures.text(name)).jsonArray[index].jsonObject

    private fun sharedLinkJson(vararg changes: Pair<String, JsonElement>): String =
        JsonObject(fixtureObject("shared-links") + changes).toString()

    private fun albumObject(): JsonObject = Json.parseToJsonElement(Fixtures.text("album-info")).jsonObject

    private fun user(id: String, name: String) =
        """{"id":"$id","name":"$name","email":"$name@immich.app","profileImagePath":"","avatarColor":"gray","profileChangedAt":"2026-01-22T14:51:07.763781+00:00"}"""

    // ---- Assets ----------------------------------------------------------------------------

    @Test
    fun setFavoriteSendsTheIdsAndTheFlag() = runTest {
        respondEmpty()
        respondEmpty()

        actions.setFavorite(listOf("a", "b"), favorite = true)
        actions.setFavorite(listOf("a"), favorite = false)

        expectRequest("PUT", "assets", body = """{"ids":["a","b"],"isFavorite":true}""")
        expectRequest("PUT", "assets", body = """{"ids":["a"],"isFavorite":false}""")
    }

    @Test
    fun setArchivedMovesAssetsBetweenArchiveAndTimeline() = runTest {
        respondEmpty()
        respondEmpty()

        actions.setArchived(listOf("a"), archived = true)
        actions.setArchived(listOf("a"), archived = false)

        expectRequest("PUT", "assets", body = """{"ids":["a"],"visibility":"archive"}""")
        expectRequest("PUT", "assets", body = """{"ids":["a"],"visibility":"timeline"}""")
    }

    @Test
    fun setLockedFolderMovesAssetsBetweenLockedFolderAndTimeline() = runTest {
        respondEmpty()
        respondEmpty()

        actions.setLockedFolder(listOf("a", "b"), locked = true)
        actions.setLockedFolder(listOf("a", "b"), locked = false)

        expectRequest("PUT", "assets", body = """{"ids":["a","b"],"visibility":"locked"}""")
        expectRequest("PUT", "assets", body = """{"ids":["a","b"],"visibility":"timeline"}""")
    }

    @Test
    fun setDescriptionUpdatesOneAssetAndEmptyTextClearsIt() = runTest {
        respondJson(Fixtures.text("asset-info"))
        respondJson(Fixtures.text("asset-info"))

        actions.setDescription("asset-1", "Sunset at the lake")
        actions.setDescription("asset-1", "")

        expectRequest("PUT", "assets/asset-1", body = """{"description":"Sunset at the lake"}""")
        expectRequest("PUT", "assets/asset-1", body = """{"description":""}""")
    }

    @Test
    fun trashSendsForceFalseAndDeletePermanentlyForceTrue() = runTest {
        respondEmpty()
        respondEmpty()

        actions.trash(listOf("a", "b"))
        actions.deletePermanently(listOf("c"))

        expectRequest("DELETE", "assets", body = """{"ids":["a","b"],"force":false}""")
        expectRequest("DELETE", "assets", body = """{"ids":["c"],"force":true}""")
    }

    @Test
    fun restoreFromTrashPostsTheIds() = runTest {
        respondJson("""{"count":2}""")

        actions.restoreFromTrash(listOf("a", "b"))

        expectRequest("POST", "trash/restore/assets", body = """{"ids":["a","b"]}""")
    }

    @Test
    fun emptyTrashPostsWithoutABody() = runTest {
        respondJson("""{"count":3}""")

        actions.emptyTrash()

        expectRequest("POST", "trash/empty")
    }

    @Test
    fun restoreAllFromTrashPostsWithoutABodyAndReturnsTheCount() = runTest {
        respondJson("""{"count":7}""")

        assertEquals(7, actions.restoreAllFromTrash())

        expectRequest("POST", "trash/restore")
    }

    @Test
    fun bulkAssetActionsSkipEmptyListsAndSendDuplicatesOnce() = runTest {
        actions.setFavorite(emptyList(), true)
        actions.setArchived(emptyList(), true)
        actions.setLockedFolder(emptyList(), true)
        actions.trash(emptyList())
        actions.deletePermanently(emptyList())
        actions.restoreFromTrash(emptyList())
        assertSentNothing()

        respondEmpty()
        actions.setFavorite(listOf("a", "b", "a"), true)
        expectRequest("PUT", "assets", body = """{"ids":["a","b"],"isFavorite":true}""")
    }

    // ---- Albums ----------------------------------------------------------------------------

    @Test
    fun createAlbumSendsNameDescriptionAndAssetsAndMapsTheAlbum() = runTest {
        respondJson(Fixtures.text("album-info"), code = 201)

        val album = actions.createAlbum("Trip", "Summer", listOf("a", "b"))

        expectRequest("POST", "albums", body = """{"albumName":"Trip","description":"Summer","assetIds":["a","b"]}""")
        assertEquals(
            AlbumItem(
                id = "4cc68481-2b52-4458-9aee-d217dce30e21",
                name = "2012'11 - November's Pictures",
                description = "Pictures and videos for the month of November",
                assetCount = 5,
                coverAssetId = "87201cca-52d3-49c8-abd9-bebe5a5ec9f2",
                shared = false,
                startDate = LocalDate.of(2012, 11, 17),
                endDate = LocalDate.of(2012, 11, 23),
                isActivityEnabled = true,
                ownerId = "6bbe2767-7851-461a-aa2d-afbd3460aa85",
                ownerName = "Jane Doe",
                createdAt = LocalDateTime.of(2026, 1, 22, 11, 37, 11, 712_000_000),
                updatedAt = LocalDateTime.of(2026, 1, 22, 11, 37, 11, 712_000_000),
            ),
            album,
        )
    }

    @Test
    fun albumMappingReadsTheOrderOfTheAlbumAndTreatsAnUnknownOrderAsNewestFirst() = runTest {
        val ascending = JsonObject(albumObject() + ("order" to JsonPrimitive("asc"))).toString()
        val unknown = JsonObject(albumObject() + ("order" to JsonPrimitive("sideways"))).toString()
        respondJson("[$ascending,$unknown,${albumObject()}]")

        val albums = actions.albumsContaining("asset")

        assertEquals(
            listOf(AlbumAssetOrder.OLDEST_FIRST, AlbumAssetOrder.NEWEST_FIRST, AlbumAssetOrder.NEWEST_FIRST),
            albums.map { it.order },
        )
    }

    @Test
    fun albumMappingSeparatesTheOwnerFromTheMembersAndKnowsWhoMayAddPhotos() = runTest {
        respondJson(
            """
            [{"albumName":"Shared","albumUsers":[
              {"user":{"id":"owner","email":"o@x","name":"Olga","profileImagePath":"","avatarColor":"blue","profileChangedAt":"2026-01-01T00:00:00Z"},"role":"owner"},
              {"user":{"id":"ed","email":"e@x","name":"Ed","profileImagePath":"","avatarColor":"blue","profileChangedAt":"2026-01-01T00:00:00Z"},"role":"editor"},
              {"user":{"id":"vi","email":"v@x","name":"Vi","profileImagePath":"","avatarColor":"blue","profileChangedAt":"2026-01-01T00:00:00Z"},"role":"viewer"}],
              "assetCount":0,"createdAt":"2026-01-01T00:00:00Z","description":"","hasSharedLink":false,"id":"alb",
              "isActivityEnabled":false,"shared":true,"updatedAt":"2026-01-01T00:00:00Z"}]
            """.trimIndent(),
        )

        val album = actions.albumsContaining("asset").single()

        assertEquals("owner", album.ownerId)
        assertEquals(listOf("ed" to AlbumRole.EDITOR, "vi" to AlbumRole.VIEWER), album.members.map { it.userId to it.role })
        assertEquals(listOf(true, true, false, false), listOf("owner", "ed", "vi", "stranger").map { album.canAddAssets(it) })
    }

    @Test
    fun createAlbumLeavesOutWhatWasNotGiven() = runTest {
        respondJson(Fixtures.text("album-info"), code = 201)

        actions.createAlbum("Trip", description = "  ")

        expectRequest("POST", "albums", body = """{"albumName":"Trip"}""")
    }

    @Test
    fun renameAlbumSendsNameAndOptionalDescription() = runTest {
        respondJson(Fixtures.text("album-info"))
        respondJson(Fixtures.text("album-info"))

        actions.renameAlbum("alb", "New name", "New description")
        actions.renameAlbum("alb", "Only a name")

        expectRequest("PATCH", "albums/alb", body = """{"albumName":"New name","description":"New description"}""")
        expectRequest("PATCH", "albums/alb", body = """{"albumName":"Only a name"}""")
    }

    @Test
    fun deleteAlbumDeletesTheAlbum() = runTest {
        respondEmpty()

        actions.deleteAlbum("alb")

        expectRequest("DELETE", "albums/alb")
    }

    @Test
    fun addToAlbumPutsTheIdsAndCountsTheOutcome() = runTest {
        respondJson(
            """[{"id":"a","success":true},{"id":"b","success":false,"error":"duplicate"},{"id":"c","success":false,"error":"no_permission"}]""",
        )

        val result = actions.addToAlbum("alb", listOf("a", "b", "c"))

        expectRequest("PUT", "albums/alb/assets", body = """{"ids":["a","b","c"]}""")
        assertEquals(BulkResult(succeeded = 1, duplicates = 1, failed = 1), result)
        assertFalse(result.allSucceeded)
    }

    @Test
    fun removeFromAlbumDeletesWithTheIdsInTheBody() = runTest {
        respondJson("""[{"id":"a","success":true},{"id":"b","success":false,"error":"not_found"}]""")

        val result = actions.removeFromAlbum("alb", listOf("a", "b"))

        expectRequest("DELETE", "albums/alb/assets", body = """{"ids":["a","b"]}""")
        assertEquals(BulkResult(succeeded = 1, failed = 1), result)
    }

    @Test
    fun albumBulkActionsSkipEmptyLists() = runTest {
        assertEquals(BulkResult.NONE, actions.addToAlbum("alb", emptyList()))
        assertEquals(BulkResult.NONE, actions.removeFromAlbum("alb", emptyList()))
        actions.addAlbumMembers("alb", emptyList(), AlbumRole.VIEWER)
        assertSentNothing()
    }

    @Test
    fun albumsContainingAsksForAlbumsOfTheAsset() = runTest {
        respondJson(Fixtures.text("albums"))

        val albums = actions.albumsContaining("asset-1")

        expectRequest("GET", "albums", query = mapOf("assetId" to "asset-1"))
        assertEquals(listOf("Holiday", "Birthday", "City"), albums.map { it.name })
        assertEquals(497, albums.first().assetCount)
        assertTrue(albums.last().shared)
    }

    @Test
    fun addAlbumMembersSendsEveryUserWithTheRole() = runTest {
        respondJson(Fixtures.text("album-info"))
        respondJson(Fixtures.text("album-info"))

        actions.addAlbumMembers("alb", listOf("u1", "u2"), AlbumRole.EDITOR)
        actions.addAlbumMembers("alb", listOf("u3"), AlbumRole.VIEWER)

        expectRequest("PUT", "albums/alb/users", body = """{"albumUsers":[{"userId":"u1","role":"editor"},{"userId":"u2","role":"editor"}]}""")
        expectRequest("PUT", "albums/alb/users", body = """{"albumUsers":[{"userId":"u3","role":"viewer"}]}""")
    }

    @Test
    fun removeAlbumMemberDeletesTheMembership() = runTest {
        respondEmpty()
        respondEmpty()

        actions.removeAlbumMember("alb", "u1")
        actions.removeAlbumMember("alb", "me")

        expectRequest("DELETE", "albums/alb/user/u1")
        expectRequest("DELETE", "albums/alb/user/me")
    }

    @Test
    fun setAlbumMemberRoleUpdatesTheRole() = runTest {
        respondEmpty()

        actions.setAlbumMemberRole("alb", "u1", AlbumRole.VIEWER)

        expectRequest("PUT", "albums/alb/user/u1", body = """{"role":"viewer"}""")
    }

    @Test
    fun setAlbumActivityEnabledPatchesTheAlbum() = runTest {
        respondJson(Fixtures.text("album-info"))
        respondJson(Fixtures.text("album-info"))

        actions.setAlbumActivityEnabled("alb", true)
        actions.setAlbumActivityEnabled("alb", false)

        expectRequest("PATCH", "albums/alb", body = """{"isActivityEnabled":true}""")
        expectRequest("PATCH", "albums/alb", body = """{"isActivityEnabled":false}""")
    }

    @Test
    fun albumDescriptionOrderAndCoverEachPatchOnlyTheirOwnField() = runTest {
        repeat(5) { respondJson(Fixtures.text("album-info")) }

        actions.setAlbumDescription("alb", "Summer 2026")
        actions.setAlbumDescription("alb", "")
        actions.setAlbumOrder("alb", AlbumAssetOrder.OLDEST_FIRST)
        actions.setAlbumOrder("alb", AlbumAssetOrder.NEWEST_FIRST)
        actions.setAlbumCover("alb", "asset-9")

        expectRequest("PATCH", "albums/alb", body = """{"description":"Summer 2026"}""")
        expectRequest("PATCH", "albums/alb", body = """{"description":""}""")
        expectRequest("PATCH", "albums/alb", body = """{"order":"asc"}""")
        expectRequest("PATCH", "albums/alb", body = """{"order":"desc"}""")
        expectRequest("PATCH", "albums/alb", body = """{"albumThumbnailAssetId":"asset-9"}""")
    }

    @Test
    fun searchUsersListsTheUsersForTheSharePicker() = runTest {
        respondJson("[${user("u1", "alex")},${user("u2", "bob")}]")

        val users = actions.searchUsers()

        expectRequest("GET", "users")
        assertEquals(listOf(UserItem("u1", "alex", "alex@immich.app"), UserItem("u2", "bob", "bob@immich.app")), users)
    }

    // ---- Comments and likes ----------------------------------------------------------------

    private val activitiesJson = """
        [
          {"id":"c1","createdAt":"2026-11-25T23:28:08.552Z","type":"comment","comment":"Great photo!","assetId":"asset-1","user":${user("u1", "alex")}},
          {"id":"l1","createdAt":"2026-11-25T23:30:00+00:00","type":"like","user":${user("u2", "bob")}},
          {"id":"x1","createdAt":"2026-11-25T23:31:00","type":"wave","user":${user("u2", "bob")}}
        ]
    """.trimIndent()

    @Test
    fun activitiesOfAnAssetAreMappedToTheDeviceTimeZone() = runTest {
        respondJson(activitiesJson)

        val items = actions.activities("alb", "asset-1")

        expectRequest("GET", "activities", query = mapOf("albumId" to "alb", "assetId" to "asset-1"))
        assertEquals(
            listOf(
                ActivityItem("c1", ActivityType.COMMENT, "Great photo!", "alex", "u1", LocalDateTime.of(2026, 11, 26, 1, 28, 8, 552_000_000), "asset-1"),
                ActivityItem("l1", ActivityType.LIKE, null, "bob", "u2", LocalDateTime.of(2026, 11, 26, 1, 30, 0), null),
            ),
            items, // the activity of a type this app does not know is left out
        )
    }

    @Test
    fun activitiesOfTheWholeAlbumHaveNoAssetFilter() = runTest {
        respondJson("[]")

        assertEquals(emptyList<ActivityItem>(), actions.activities("alb"))

        expectRequest("GET", "activities", query = mapOf("albumId" to "alb"))
    }

    @Test
    fun addCommentPostsATrimmedCommentOnAPhotoOrOnTheAlbum() = runTest {
        respondJson(commentResponse(), code = 201)
        respondJson(commentResponse(), code = 201)

        actions.addComment("alb", "asset-1", "  Nice shot  ")
        actions.addComment("alb", null, "Lovely album")

        expectRequest("POST", "activities", body = """{"albumId":"alb","assetId":"asset-1","type":"comment","comment":"Nice shot"}""")
        expectRequest("POST", "activities", body = """{"albumId":"alb","type":"comment","comment":"Lovely album"}""")
    }

    @Test
    fun addCommentIgnoresBlankText() = runTest {
        actions.addComment("alb", "asset-1", "   ")

        assertSentNothing()
    }

    private fun commentResponse() =
        """{"id":"c1","createdAt":"2026-11-25T23:28:08.552Z","type":"comment","comment":"Nice shot","assetId":"asset-1","user":${user("u1", "alex")}}"""

    private fun likeResponse() = """{"id":"l1","createdAt":"2026-11-25T23:30:00.000Z","type":"like","user":${user("u1", "alex")}}"""

    /** The answer of `GET /users/me`, for a user with the given id. */
    private fun myUserJson(id: String = "u1") = Fixtures.text("user-me").replace("6bbe2767-7851-461a-aa2d-afbd3460aa85", id)

    @Test
    fun likingCreatesALikeOnThePhotoOrOnTheAlbum() = runTest {
        respondJson(likeResponse(), code = 201)
        respondJson(likeResponse(), code = 200) // the server answers 200 when the like already exists

        actions.setLike("alb", "asset-1", liked = true)
        actions.setLike("alb", null, liked = true)

        expectRequest("POST", "activities", body = """{"albumId":"alb","assetId":"asset-1","type":"like"}""")
        expectRequest("POST", "activities", body = """{"albumId":"alb","type":"like"}""")
    }

    @Test
    fun unlikingDeletesTheLikesOfTheSignedInUser() = runTest {
        respondJson(myUserJson("u1"))
        respondJson("""[${likeResponse()}]""")
        respondEmpty()

        actions.setLike("alb", "asset-1", liked = false)

        expectRequest("GET", "users/me")
        expectRequest(
            "GET",
            "activities",
            query = mapOf("albumId" to "alb", "assetId" to "asset-1", "type" to "like", "userId" to "u1"),
        )
        expectRequest("DELETE", "activities/l1")
    }

    @Test
    fun unlikingWithAKnownUserIdSkipsTheLookup() = runTest {
        val known = newActions(currentUserId = "u7")
        respondJson("[]")

        known.setLike("alb", "asset-1", liked = false)

        expectRequest("GET", "activities", query = mapOf("albumId" to "alb", "assetId" to "asset-1", "type" to "like", "userId" to "u7"))
    }

    @Test
    fun unlikingTheAlbumOnlyLooksAtLikesOnTheAlbumItself() = runTest {
        val known = newActions(currentUserId = "u7")
        respondJson("""[${likeResponse()}]""")
        respondEmpty()

        known.setLike("alb", null, liked = false)

        expectRequest("GET", "activities", query = mapOf("albumId" to "alb", "level" to "album", "type" to "like", "userId" to "u7"))
        expectRequest("DELETE", "activities/l1")
    }

    @Test
    fun theUserIdIsLookedUpOnlyOnce() = runTest {
        respondJson(myUserJson("u1"))
        respondJson("[]")
        respondJson("[]")

        actions.setLike("alb", "a1", liked = false)
        actions.setLike("alb", "a2", liked = false)

        expectRequest("GET", "users/me")
        expectRequest("GET", "activities", query = mapOf("albumId" to "alb", "assetId" to "a1", "type" to "like", "userId" to "u1"))
        expectRequest("GET", "activities", query = mapOf("albumId" to "alb", "assetId" to "a2", "type" to "like", "userId" to "u1"))
    }

    @Test
    fun deleteActivityDeletesOneActivity() = runTest {
        respondEmpty()

        actions.deleteActivity("c1")

        expectRequest("DELETE", "activities/c1")
    }

    // ---- Tags ------------------------------------------------------------------------------

    @Test
    fun createTagPostsTheNameAndReturnsTheTag() = runTest {
        respondJson(fixtureObject("tags").toString(), code = 201)

        val tag = actions.createTag("!unknown")

        expectRequest("POST", "tags", body = """{"name":"!unknown"}""")
        assertEquals(TagItem("a8283d36-9be4-446c-91a4-356d640aeef8", "!unknown", "!unknown"), tag)
    }

    @Test
    fun tagAndUntagSendTheIdsAndCountTheOutcome() = runTest {
        respondJson("""[{"id":"a","success":true},{"id":"b","success":false,"error":"duplicate"}]""")
        respondJson("""[{"id":"a","success":true}]""")

        val tagged = actions.tagAssets("tag-1", listOf("a", "b"))
        val untagged = actions.untagAssets("tag-1", listOf("a"))

        expectRequest("PUT", "tags/tag-1/assets", body = """{"ids":["a","b"]}""")
        expectRequest("DELETE", "tags/tag-1/assets", body = """{"ids":["a"]}""")
        assertEquals(BulkResult(succeeded = 1, duplicates = 1), tagged)
        assertEquals(BulkResult(succeeded = 1), untagged)
    }

    @Test
    fun tagActionsSkipEmptyLists() = runTest {
        assertEquals(BulkResult.NONE, actions.tagAssets("tag-1", emptyList()))
        assertEquals(BulkResult.NONE, actions.untagAssets("tag-1", emptyList()))
        assertSentNothing()
    }

    // ---- Stacks ----------------------------------------------------------------------------

    @Test
    fun createStackPostsTheAssetsAndUnstackDeletesTheStack() = runTest {
        respondJson("""{"id":"stack-1","primaryAssetId":"a","assets":[]}""", code = 201)
        respondEmpty()

        actions.createStack(listOf("a", "b", "c"))
        actions.unstack("stack-1")

        expectRequest("POST", "stacks", body = """{"assetIds":["a","b","c"]}""")
        expectRequest("DELETE", "stacks/stack-1")
    }

    @Test
    fun createStackSkipsAnEmptyList() = runTest {
        actions.createStack(emptyList())

        assertSentNothing()
    }

    // ---- Shared links ----------------------------------------------------------------------

    @Test
    fun sharedLinksMapAnIndividualLinkWithoutSlug() = runTest {
        respondJson(Fixtures.text("shared-links"))

        val link = actions.sharedLinks().single()

        expectRequest("GET", "shared-links")
        assertEquals(
            SharedLinkItem(
                id = "99b40031-cbd6-461d-a7b9-71d139784c5c",
                key = "dummy-shared-link-key",
                slug = null,
                url = "https://photos.example.com/share/dummy-shared-link-key",
                type = SharedLinkType.INDIVIDUAL,
                albumName = null,
                assetCount = 1,
                description = null,
                expiresAt = null,
                allowDownload = true,
                showMetadata = true,
                hasPassword = false,
                allowUpload = false,
            ),
            link,
        )
    }

    @Test
    fun sharedLinksMapAnAlbumLinkWithSlugPasswordAndExpiry() = runTest {
        respondJson(
            "[" + sharedLinkJson(
                "type" to JsonPrimitive("ALBUM"),
                "slug" to JsonPrimitive("summer"),
                "password" to JsonPrimitive("s3cret"),
                "description" to JsonPrimitive("Summer 2012"),
                "expiresAt" to JsonPrimitive("2026-12-01T05:30:00.000Z"),
                "assets" to JsonArray(emptyList()),
                "album" to albumObject(),
                "allowDownload" to JsonPrimitive(false),
            ) + "]",
        )

        val link = actions.sharedLinks().single()

        assertEquals(SharedLinkType.ALBUM, link.type)
        assertEquals("summer", link.slug)
        assertEquals("https://photos.example.com/s/summer", link.url)
        assertEquals("dummy-shared-link-key", link.key)
        assertEquals("2012'11 - November's Pictures", link.albumName)
        assertEquals(5, link.assetCount)
        assertEquals("Summer 2012", link.description)
        assertEquals(LocalDateTime.of(2026, 12, 1, 7, 30), link.expiresAt)
        assertFalse(link.allowDownload)
        assertTrue(link.hasPassword)
    }

    @Test
    fun sharedLinksCanBeLimitedToOneAlbumAndTolerateATrailingSlashInTheServerUrl() = runTest {
        val slashed = newActions(serverUrl = "https://photos.example.com/")
        respondJson(Fixtures.text("shared-links"))

        val link = slashed.sharedLinks(albumId = "alb").single()

        expectRequest("GET", "shared-links", query = mapOf("albumId" to "alb"))
        assertEquals("https://photos.example.com/share/dummy-shared-link-key", link.url)
    }

    @Test
    fun createSharedLinkForAnAlbum() = runTest {
        respondJson(sharedLinkJson("type" to JsonPrimitive("ALBUM"), "album" to albumObject()), code = 201)

        val link = actions.createSharedLink(albumId = "alb")

        expectRequest(
            "POST",
            "shared-links",
            body = """{"type":"ALBUM","albumId":"alb","allowDownload":true,"allowUpload":false,"showMetadata":true}""",
        )
        assertEquals(SharedLinkType.ALBUM, link.type)
        assertEquals("https://photos.example.com/share/dummy-shared-link-key", link.url)
    }

    @Test
    fun createSharedLinkForPhotosSendsEveryOption() = runTest {
        respondJson(sharedLinkJson(), code = 201)

        actions.createSharedLink(
            assetIds = listOf("x", "y", "x"),
            description = "For grandma",
            expiresAt = LocalDateTime.of(2026, 12, 1, 7, 30),
            allowDownload = false,
            showMetadata = true,
            password = "s3cret",
            allowUpload = false,
        )

        expectRequest(
            "POST",
            "shared-links",
            body = """
                {"type":"INDIVIDUAL","assetIds":["x","y"],"description":"For grandma","expiresAt":"2026-12-01T05:30:00Z",
                 "allowDownload":false,"allowUpload":false,"showMetadata":true,"password":"s3cret"}
            """.trimIndent(),
        )
    }

    @Test
    fun updateSharedLinkSendsOnlyTheChangesAndKeepsTheSlug() = runTest {
        respondJson(sharedLinkJson("slug" to JsonPrimitive("keep-me")))
        respondJson(sharedLinkJson("slug" to JsonPrimitive("keep-me"), "description" to JsonPrimitive("New")))

        val link = actions.updateSharedLink("link-1", description = "New", allowDownload = false, allowUpload = true)

        expectRequest("GET", "shared-links/link-1")
        expectRequest(
            "PATCH",
            "shared-links/link-1",
            body = """{"description":"New","allowDownload":false,"allowUpload":true,"slug":"keep-me"}""",
        )
        assertEquals("New", link.description)
        assertEquals("https://photos.example.com/s/keep-me", link.url)
    }

    @Test
    fun updateSharedLinkCanSetANewExpiryAndPassword() = runTest {
        respondJson(sharedLinkJson())
        respondJson(sharedLinkJson())

        actions.updateSharedLink("link-1", expiresAt = LocalDateTime.of(2026, 12, 24, 20, 0), password = "pw", showMetadata = false)

        expectRequest("GET", "shared-links/link-1")
        expectRequest("PATCH", "shared-links/link-1", body = """{"expiresAt":"2026-12-24T18:00:00Z","showMetadata":false,"password":"pw"}""")
    }

    @Test
    fun updateSharedLinkSendsExplicitNullsToRemoveTheExpiryAndThePassword() = runTest {
        respondJson(sharedLinkJson())
        respondJson(sharedLinkJson())

        actions.updateSharedLink("link-1", neverExpires = true, removePassword = true, description = "")

        expectRequest("GET", "shared-links/link-1")
        expectRequest("PATCH", "shared-links/link-1", body = """{"description":"","expiresAt":null,"password":null}""")
    }

    @Test
    fun deleteSharedLinkDeletesTheLink() = runTest {
        respondEmpty()

        actions.deleteSharedLink("link-1")

        expectRequest("DELETE", "shared-links/link-1")
    }

    // ---- Partners --------------------------------------------------------------------------

    @Test
    fun partnerActionsHitThePartnerRoutes() = runTest {
        respondJson(fixtureObject("partners").toString(), code = 201)
        respondEmpty()
        respondJson(fixtureObject("partners", 2).toString())

        actions.addPartner("u9")
        actions.removePartner("u9")
        actions.setPartnerInTimeline("u9", inTimeline = true)

        expectRequest("POST", "partners", body = """{"sharedWithId":"u9"}""")
        expectRequest("DELETE", "partners/u9")
        expectRequest("PUT", "partners/u9", body = """{"inTimeline":true}""")
    }

    // ---- People ----------------------------------------------------------------------------

    @Test
    fun personEditsSendOnlyTheChangedProperty() = runTest {
        repeat(5) { respondJson(Fixtures.text("person")) }

        actions.renamePerson("p1", "Alice")
        actions.renamePerson("p1", "")
        actions.setPersonHidden("p1", hidden = true)
        actions.setPersonFavorite("p1", favorite = false)
        actions.setPersonBirthDate("p1", LocalDate.of(1990, 5, 17))

        expectRequest("PUT", "people/p1", body = """{"name":"Alice"}""")
        expectRequest("PUT", "people/p1", body = """{"name":""}""")
        expectRequest("PUT", "people/p1", body = """{"isHidden":true}""")
        expectRequest("PUT", "people/p1", body = """{"isFavorite":false}""")
        expectRequest("PUT", "people/p1", body = """{"birthDate":"1990-05-17"}""")
    }

    @Test
    fun clearingTheBirthDateSendsAnExplicitNull() = runTest {
        respondJson(Fixtures.text("person"))

        actions.setPersonBirthDate("p1", null)

        expectRequest("PUT", "people/p1", body = """{"birthDate":null}""")
    }

    @Test
    fun mergePeopleListsTheTargetFirstAndCountsTheMergedSources() = runTest {
        respondJson(
            """[{"id":"t","success":true},{"id":"s1","success":true},{"id":"s2","success":false,"error":"no_permission"}]""",
        )

        val result = actions.mergePeople("t", listOf("s1", "t", "s2", "s1"))

        expectRequest("POST", "people/merge", body = """{"ids":["t","s1","s2"]}""")
        assertEquals(BulkResult(succeeded = 1, failed = 1), result)
    }

    @Test
    fun mergePeopleFallsBackToTheOlderRouteOnServersWithoutTheNewOne() = runTest {
        respondJson("""{"message":"Cannot POST /api/people/merge","error":"Not Found","statusCode":404}""", code = 404)
        respondJson("""[{"id":"s1","success":true},{"id":"s2","success":true}]""")

        val result = actions.mergePeople("t", listOf("s1", "s2"))

        expectRequest("POST", "people/merge", body = """{"ids":["t","s1","s2"]}""")
        expectRequest("POST", "people/t/merge", body = """{"ids":["s1","s2"]}""")
        assertEquals(BulkResult(succeeded = 2), result)
    }

    @Test
    fun mergePeopleDoesNotRetryOtherFailures() = runTest {
        respondJson("""{"message":"At least two people are required for merging","statusCode":400}""", code = 400)

        failureOf<ApiError.Unknown> { actions.mergePeople("t", listOf("s1")) }

        assertEquals(1, server.requestCount)
    }

    @Test
    fun mergePeopleHasNothingToDoWithoutOtherPeople() = runTest {
        assertEquals(BulkResult.NONE, actions.mergePeople("t", emptyList()))
        assertEquals(BulkResult.NONE, actions.mergePeople("t", listOf("t")))
        assertSentNothing()
    }

    @Test
    fun facesOfAnAssetAreMappedWithTheirPeople() = runTest {
        val person = Json.parseToJsonElement(Fixtures.text("person")).jsonObject
        val unnamed = JsonObject(person + ("name" to JsonPrimitive("")))
        respondJson(
            """
            [
              {"id":"f1","imageWidth":1000,"imageHeight":800,"boundingBoxX1":100,"boundingBoxY1":120,"boundingBoxX2":300,"boundingBoxY2":360,
               "sourceType":"machine-learning","person":$person},
              {"id":"f2","imageWidth":1000,"imageHeight":800,"boundingBoxX1":0,"boundingBoxY1":10,"boundingBoxX2":50,"boundingBoxY2":90},
              {"id":"f3","imageWidth":1000,"imageHeight":800,"boundingBoxX1":5,"boundingBoxY1":6,"boundingBoxX2":7,"boundingBoxY2":8,"person":$unnamed}
            ]
            """.trimIndent(),
        )

        val faces = actions.facesOfAsset("asset-1")

        expectRequest("GET", "faces", query = mapOf("id" to "asset-1"))
        assertEquals(
            listOf(
                AssetFace("f1", "a109aeb4-8dc0-4366-9276-a5c5a9303560", "The 11x Developer", BoundingBox(100, 120, 300, 360), 1000, 800),
                AssetFace("f2", null, null, BoundingBox(0, 10, 50, 90), 1000, 800),
                AssetFace("f3", "a109aeb4-8dc0-4366-9276-a5c5a9303560", null, BoundingBox(5, 6, 7, 8), 1000, 800),
            ),
            faces,
        )
    }

    @Test
    fun reassignFacePutsTheFaceUnderTheNewPerson() = runTest {
        respondJson(Fixtures.text("person"))

        actions.reassignFace(faceId = "face-1", personId = "person-9")

        // The route takes the person in the path and the face in the body.
        expectRequest("PUT", "faces/person-9", body = """{"id":"face-1"}""")
    }

    @Test
    fun createPersonSendsTheTrimmedNameAndMapsTheNewPerson() = runTest {
        val born = JsonObject(
            Json.parseToJsonElement(Fixtures.text("person")).jsonObject + ("birthDate" to JsonPrimitive("1990-05-17")),
        )
        respondJson(born.toString(), code = 201)

        val person = actions.createPerson("  Mia ")

        expectRequest("POST", "people", body = """{"name":"Mia"}""")
        assertEquals(
            PersonItem("a109aeb4-8dc0-4366-9276-a5c5a9303560", "The 11x Developer", birthDate = LocalDate.of(1990, 5, 17)),
            person,
        )
    }

    @Test
    fun setPersonFeaturePhotoNamesTheAssetWhoseFaceBecomesThePicture() = runTest {
        respondJson(Fixtures.text("person"))

        actions.setPersonFeaturePhoto(personId = "p1", assetId = "asset-9")

        expectRequest("PUT", "people/p1", body = """{"featureFaceAssetId":"asset-9"}""")
    }

    // ---- Memories --------------------------------------------------------------------------

    @Test
    fun markMemorySeenSendsTheCurrentInstant() = runTest {
        respondJson(fixtureObject("memories").toString())

        actions.markMemorySeen("m1")

        expectRequest("PUT", "memories/m1", body = """{"seenAt":"2026-11-26T00:41:22.123Z"}""")
    }

    @Test
    fun deleteMemoryDeletesTheMemory() = runTest {
        respondEmpty()

        actions.deleteMemory("m1")

        expectRequest("DELETE", "memories/m1")
    }

    // ---- Locked folder ---------------------------------------------------------------------

    @Test
    fun authStatusReportsPinAndElevation() = runTest {
        respondJson("""{"isElevated":true,"password":true,"pinCode":true,"pinExpiresAt":"2026-11-26T00:56:00.000Z"}""")
        respondJson("""{"isElevated":false,"password":true,"pinCode":false}""")

        assertEquals(AuthState(hasPin = true, isElevated = true), actions.authStatus())
        assertEquals(AuthState(hasPin = false, isElevated = false), actions.authStatus())

        expectRequest("GET", "auth/status")
        expectRequest("GET", "auth/status")
    }

    @Test
    fun unlockWithPinSendsThePin() = runTest {
        respondEmpty()

        assertTrue(actions.unlockWithPin("1234"))

        expectRequest("POST", "auth/session/unlock", body = """{"pinCode":"1234"}""")
    }

    @Test
    fun unlockWithPinReturnsFalseWhenTheServerRefusesThePin() = runTest {
        respondJson("""{"message":"Wrong PIN code","error":"Bad Request","statusCode":400}""", code = 400)

        assertFalse(actions.unlockWithPin("0000"))
    }

    @Test
    fun unlockWithPinStillThrowsForOtherFailures() = runTest {
        respondJson("{}", code = 401)
        respondJson("{}", code = 500)

        failureOf<ApiError.Unauthorized> { actions.unlockWithPin("1234") }
        assertEquals(500, failureOf<ApiError.Server> { actions.unlockWithPin("1234") }.code)
    }

    @Test
    fun lockClosesTheLockedFolder() = runTest {
        respondEmpty()

        actions.lock()

        expectRequest("POST", "auth/session/lock")
    }

    @Test
    fun setupPinCodeSendsThePin() = runTest {
        respondEmpty(code = 201)

        actions.setupPinCode("123456")

        expectRequest("POST", "auth/pin-code", body = """{"pinCode":"123456"}""")
    }

    // ---- Failures --------------------------------------------------------------------------

    @Test
    fun httpStatusesBecomeApiErrors() = runTest {
        respondJson("{}", code = 401)
        respondJson("{}", code = 403)
        respondJson("{}", code = 404)
        respondJson("{}", code = 503)
        respondJson("{}", code = 400)

        failureOf<ApiError.Unauthorized> { actions.deleteAlbum("alb") }
        failureOf<ApiError.Forbidden> { actions.deleteAlbum("alb") }
        failureOf<ApiError.NotFound> { actions.deleteAlbum("alb") }
        assertEquals(503, failureOf<ApiError.Server> { actions.deleteAlbum("alb") }.code)
        failureOf<ApiError.Unknown> { actions.deleteAlbum("alb") }
    }

    @Test
    fun anUnreachableServerBecomesANetworkError() = runTest {
        val gone = MockWebServer()
        gone.start()
        val url = gone.url("/api/").toString()
        gone.close()
        val stranded = ImmichActions(ImmichApiFactory.create(url, OkHttpClient()), SERVER_URL, clock = clock)

        failureOf<ApiError.Network> { stranded.deleteAlbum("alb") }
    }

    @Test
    fun everyPublicFunctionReportsFailuresAsApiErrors() = runTest {
        val calls = listOf(
            call("setFavorite") { setFavorite(listOf("a"), true) },
            call("setArchived") { setArchived(listOf("a"), true) },
            call("setLockedFolder") { setLockedFolder(listOf("a"), true) },
            call("setDescription") { setDescription("a", "text") },
            call("trash") { trash(listOf("a")) },
            call("deletePermanently") { deletePermanently(listOf("a")) },
            call("restoreFromTrash") { restoreFromTrash(listOf("a")) },
            call("emptyTrash") { emptyTrash() },
            call("restoreAllFromTrash") { restoreAllFromTrash() },
            call("createAlbum") { createAlbum("name") },
            call("renameAlbum") { renameAlbum("alb", "name") },
            call("deleteAlbum") { deleteAlbum("alb") },
            call("addToAlbum") { addToAlbum("alb", listOf("a")) },
            call("removeFromAlbum") { removeFromAlbum("alb", listOf("a")) },
            call("albumsContaining") { albumsContaining("a") },
            call("addAlbumMembers") { addAlbumMembers("alb", listOf("u"), AlbumRole.EDITOR) },
            call("removeAlbumMember") { removeAlbumMember("alb", "u") },
            call("setAlbumMemberRole") { setAlbumMemberRole("alb", "u", AlbumRole.VIEWER) },
            call("setAlbumActivityEnabled") { setAlbumActivityEnabled("alb", true) },
            call("setAlbumDescription") { setAlbumDescription("alb", "text") },
            call("setAlbumOrder") { setAlbumOrder("alb", AlbumAssetOrder.OLDEST_FIRST) },
            call("setAlbumCover") { setAlbumCover("alb", "a") },
            call("searchUsers") { searchUsers() },
            call("activities") { activities("alb") },
            call("addComment") { addComment("alb", null, "hi") },
            call("setLike") { setLike("alb", "a", true) },
            call("setLike") { setLike("alb", "a", false) },
            call("deleteActivity") { deleteActivity("c") },
            call("createTag") { createTag("tag") },
            call("tagAssets") { tagAssets("tag", listOf("a")) },
            call("untagAssets") { untagAssets("tag", listOf("a")) },
            call("createStack") { createStack(listOf("a", "b")) },
            call("unstack") { unstack("s") },
            call("sharedLinks") { sharedLinks() },
            call("createSharedLink") { createSharedLink(albumId = "alb") },
            call("updateSharedLink") { updateSharedLink("l", description = "d") },
            call("deleteSharedLink") { deleteSharedLink("l") },
            call("addPartner") { addPartner("u") },
            call("removePartner") { removePartner("u") },
            call("setPartnerInTimeline") { setPartnerInTimeline("u", true) },
            call("renamePerson") { renamePerson("p", "name") },
            call("setPersonHidden") { setPersonHidden("p", true) },
            call("setPersonFavorite") { setPersonFavorite("p", true) },
            call("setPersonBirthDate") { setPersonBirthDate("p", null) },
            call("mergePeople") { mergePeople("t", listOf("s")) },
            call("facesOfAsset") { facesOfAsset("a") },
            call("reassignFace") { reassignFace("f", "p") },
            call("createPerson") { createPerson("name") },
            call("setPersonFeaturePhoto") { setPersonFeaturePhoto("p", "a") },
            call("markMemorySeen") { markMemorySeen("m") },
            call("deleteMemory") { deleteMemory("m") },
            call("authStatus") { authStatus() },
            call("unlockWithPin") { unlockWithPin("1234") },
            call("lock") { lock() },
            call("setupPinCode") { setupPinCode("123456") },
        )
        val declared = ImmichActions::class.java.declaredMethods
            .filter { Modifier.isPublic(it.modifiers) && !it.isSynthetic }
            .map { it.name }
            .toSet()
        assertEquals("a public function is missing from this table", declared, calls.map { it.name }.toSet())

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse.Builder().code(500).body("""{"message":"boom"}""").build()
        }
        for ((index, call) in calls.withIndex()) {
            val before = server.requestCount
            try {
                call.run(actions)
                fail("${call.name} #$index did not throw")
            } catch (e: ApiError.Server) {
                assertEquals("${call.name} #$index", 500, e.code)
            }
            assertTrue("${call.name} #$index sent no request", server.requestCount > before)
        }
    }

    private class Call(val name: String, val run: suspend ImmichActions.() -> Any?)

    private fun call(name: String, run: suspend ImmichActions.() -> Any?) = Call(name, run)

    private companion object {
        const val SERVER_URL = "https://photos.example.com"
    }
}
