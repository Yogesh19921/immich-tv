package app.immichtv.ui.albums

import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.actions.AlbumAssetOrder
import app.immichtv.core.data.actions.AlbumRole
import app.immichtv.ui.common.Load
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumOptionsModelTest {
    private val scope = TestScope(UnconfinedTestDispatcher())
    private val gateway = FakeGateway()
    private val changed = mutableListOf<AlbumItem>()
    private var deleted = 0
    private val clock = Clock.fixed(Instant.parse("2026-11-25T10:00:00Z"), ZoneOffset.UTC)

    private fun modelFor(
        album: AlbumItem = anAlbum("alb", name = "Holiday"),
        start: AlbumOptionsPage = AlbumOptionsPage.Menu,
    ): AlbumOptionsModel {
        gateway.albums[album.id] = album
        return AlbumOptionsModel(scope, gateway, album, start, onChanged = { changed += it }, onDeleted = { deleted++ }, clock = clock)
    }

    private val AlbumOptionsModel.page get() = state.value.page

    // ---- Changes to the album --------------------------------------------------------------

    @Test
    fun renamingAsksTheServerTellsOthersAndShowsWhatTheServerSays() {
        val model = modelFor()
        model.open(AlbumOptionsPage.Rename)

        model.rename("  Summer 2026 ")

        assertEquals(listOf("rename(alb|Summer 2026)", "album(alb)"), gateway.calls)
        assertEquals(1, gateway.notified)
        assertEquals("Summer 2026", model.state.value.album.name)
        assertEquals(listOf("Summer 2026"), changed.map { it.name })
        assertEquals("the panel returns to the menu", AlbumOptionsPage.Menu, model.page)
        assertFalse(model.state.value.busy)
    }

    @Test
    fun aBlankNameIsRefusedAndAnUnchangedNameJustGoesBack() {
        val model = modelFor()
        model.open(AlbumOptionsPage.Rename)

        model.rename("   ")
        assertEquals(AlbumOptionsPage.Rename, model.page)

        model.rename("Holiday")
        assertEquals(AlbumOptionsPage.Menu, model.page)
        assertTrue(gateway.calls.isEmpty())
        assertEquals(0, gateway.notified)
    }

    @Test
    fun aFailedChangeLeavesTheAlbumAndSaysSo() {
        val model = modelFor()
        model.open(AlbumOptionsPage.Rename)
        gateway.failing += "rename"

        model.rename("New")

        assertEquals(AlbumProblem.FAILED, model.state.value.problem)
        assertEquals("Holiday", model.state.value.album.name)
        assertEquals(AlbumOptionsPage.Rename, model.page)
        assertFalse(model.state.value.busy)
        assertEquals(0, gateway.notified)
        assertTrue(changed.isEmpty())
    }

    @Test
    fun whenReadingTheAlbumAgainFailsTheChangeIsPatchedLocally() {
        val model = modelFor()
        gateway.failing += "album"

        model.setDescription("Beach days")

        assertEquals("Beach days", model.state.value.album.description)
        assertEquals(listOf("Beach days"), changed.map { it.description })
        assertNull(model.state.value.problem)
        assertEquals(1, gateway.notified)
    }

    @Test
    fun descriptionCanBeClearedByLeavingItBlank() {
        val model = modelFor(anAlbum("alb", description = "Old"))

        model.setDescription("   ")

        assertEquals(listOf("setDescription(alb|)", "album(alb)"), gateway.calls)
        assertEquals("", model.state.value.album.description)
    }

    @Test
    fun theOrderOfPhotosToggles() {
        val model = modelFor()

        model.toggleOrder()
        assertEquals(AlbumAssetOrder.OLDEST_FIRST, model.state.value.album.order)
        model.toggleOrder()
        assertEquals(AlbumAssetOrder.NEWEST_FIRST, model.state.value.album.order)

        assertEquals(
            listOf("setOrder(alb|OLDEST_FIRST)", "album(alb)", "setOrder(alb|NEWEST_FIRST)", "album(alb)"),
            gateway.calls,
        )
    }

    @Test
    fun commentsAndLikesToggle() {
        val model = modelFor(anAlbum("alb", members = listOf(member(ALEX)), activity = true))

        model.toggleActivity()
        assertFalse(model.state.value.album.isActivityEnabled)
        model.toggleActivity()
        assertTrue(model.state.value.album.isActivityEnabled)

        assertEquals("setActivityEnabled(alb|false)", gateway.calls.first())
    }

    @Test
    fun aChangeCarriesOnWhenThePanelIsClosedMeanwhile() {
        val job = Job()
        val album = anAlbum("alb", name = "Holiday")
        gateway.albums[album.id] = album
        val model = AlbumOptionsModel(CoroutineScope(UnconfinedTestDispatcher() + job), gateway, album, onChanged = { changed += it })
        val held = CompletableDeferred<Unit>().also { gateway.gate = it }

        model.toggleOrder()
        job.cancel() // the user pressed Back: the panel and its scope are gone
        held.complete(Unit)

        assertEquals(1, gateway.notified)
        assertEquals(listOf(AlbumAssetOrder.OLDEST_FIRST), changed.map { it.order })
    }

    @Test
    fun aSecondChangeWhileOneIsRunningIsIgnored() {
        val model = modelFor()
        val held = CompletableDeferred<Unit>().also { gateway.gate = it }

        model.toggleOrder()
        model.toggleActivity()
        assertTrue(model.state.value.busy)
        held.complete(Unit)

        assertEquals(1, gateway.calls.count { it.startsWith("set") })
    }

    // ---- People ----------------------------------------------------------------------------

    @Test
    fun theSharePickerOffersEveryoneExceptTheOwnerAndTheMembers() {
        val model = modelFor(anAlbum("alb", members = listOf(member(ALEX, "Alex"))))

        model.loadCandidates()

        assertEquals(listOf(SAM), (model.state.value.candidates as Load.Loaded).value.map { it.id })
    }

    @Test
    fun usersAreOnlyFetchedOnce() {
        val model = modelFor()

        model.loadCandidates()
        model.loadCandidates()

        assertEquals(1, gateway.calls.count { it == "users" })
        assertEquals(listOf(ALEX, SAM), (model.state.value.candidates as Load.Loaded).value.map { it.id })
    }

    @Test
    fun aFailedUserListCanBeRetried() {
        val model = modelFor()
        gateway.failing += "users"
        model.loadCandidates()
        assertEquals(Load.Failed, model.state.value.candidates)

        gateway.failing.clear()
        model.loadCandidates()

        assertTrue(model.state.value.candidates is Load.Loaded)
    }

    @Test
    fun addingSomebodyUsesTheChosenRoleAndReturnsToThePeopleList() {
        val model = modelFor()
        model.open(AlbumOptionsPage.People)
        model.open(AlbumOptionsPage.AddPeople)
        model.toggleNewMemberRole()

        model.addMember(user(ALEX, "Alex"))

        assertEquals("addMembers(alb|$ALEX|EDITOR)", gateway.calls.first())
        assertEquals(listOf(AlbumRole.EDITOR), model.state.value.album.members.map { it.role })
        assertTrue(model.state.value.album.shared)
        assertEquals(AlbumOptionsPage.People, model.page)
        assertEquals(1, gateway.notified)
    }

    @Test
    fun membersCanBeRemovedAndTheirRoleChanged() {
        val model = modelFor(anAlbum("alb", members = listOf(member(ALEX, "Alex"), member(SAM, "Sam"))))
        model.open(AlbumOptionsPage.People)
        model.open(AlbumOptionsPage.Person(ALEX))

        model.setMemberRole(ALEX, AlbumRole.EDITOR)
        assertEquals(AlbumOptionsPage.People, model.page)
        assertEquals(AlbumRole.EDITOR, model.state.value.album.members.first { it.userId == ALEX }.role)

        model.open(AlbumOptionsPage.Person(SAM))
        model.removeMember(SAM)

        assertEquals(listOf(ALEX), model.state.value.album.members.map { it.userId })
        assertEquals(AlbumOptionsPage.People, model.page)
        assertEquals(
            listOf("setMemberRole(alb|$ALEX|EDITOR)", "album(alb)", "removeMember(alb|$SAM)", "album(alb)"),
            gateway.calls,
        )
    }

    // ---- Shared link -----------------------------------------------------------------------

    @Test
    fun expiryCyclesThroughEveryChoiceAndBackToNever() {
        val model = modelFor()
        val seen = mutableListOf(model.state.value.link.expiry)

        repeat(LinkExpiry.entries.size) {
            model.cycleExpiry()
            seen += model.state.value.link.expiry
        }

        assertEquals(LinkExpiry.entries + LinkExpiry.NEVER, seen)
    }

    @Test
    fun aLinkWithoutMetadataCannotAllowDownloadsEither() {
        val model = modelFor()

        model.toggleShowMetadata()
        assertEquals(LinkDraft(LinkExpiry.NEVER, allowDownload = false, showMetadata = false), model.state.value.link)

        model.toggleAllowDownload()
        assertEquals(LinkDraft(LinkExpiry.NEVER, allowDownload = true, showMetadata = true), model.state.value.link)

        model.toggleAllowDownload()
        assertEquals(LinkDraft(LinkExpiry.NEVER, allowDownload = false, showMetadata = true), model.state.value.link)
    }

    @Test
    fun theLinkIsCreatedWithTheChosenExpiryAndPermissionsAndShown() {
        val model = modelFor()
        model.open(AlbumOptionsPage.LinkForm)
        model.cycleExpiry() // one hour
        model.cycleExpiry() // one day
        model.toggleAllowDownload()

        model.createLink()

        assertEquals(
            FakeGateway.LinkRequest("alb", LocalDateTime.of(2026, 11, 26, 10, 0), allowDownload = false, showMetadata = true),
            gateway.lastLinkRequest,
        )
        val ready = model.page as AlbumOptionsPage.LinkReady
        assertEquals("http://server/share/key", ready.link.url)
        assertEquals(1, gateway.notified)
        assertEquals("the album is read again because it is shared now", true, model.state.value.album.shared)
    }

    @Test
    fun aLinkThatNeverExpiresHasNoExpiryDate() {
        val model = modelFor()

        model.createLink()

        assertNull(gateway.lastLinkRequest!!.expiresAt)
    }

    @Test
    fun backFromTheLinkReturnsToTheMenu() {
        val model = modelFor()
        model.open(AlbumOptionsPage.LinkForm)
        model.createLink()

        assertTrue(model.back())

        assertEquals(AlbumOptionsPage.Menu, model.page)
    }

    // ---- Deleting and leaving --------------------------------------------------------------

    @Test
    fun deletingTheAlbumClosesItsScreenAfterTheServerAgreed() {
        val model = modelFor()
        model.open(AlbumOptionsPage.ConfirmDelete)

        model.delete()

        assertEquals(listOf("deleteAlbum(alb)"), gateway.calls)
        assertEquals(1, gateway.notified)
        assertEquals(1, deleted)
    }

    @Test
    fun aFailedDeleteKeepsTheAlbumAndSaysSo() {
        val model = modelFor()
        model.open(AlbumOptionsPage.ConfirmDelete)
        gateway.failing += "deleteAlbum"

        model.delete()

        assertEquals(AlbumProblem.DELETE_FAILED, model.state.value.problem)
        assertEquals(0, deleted)
        assertEquals(0, gateway.notified)
        assertFalse(model.state.value.busy)
    }

    @Test
    fun aMemberLeavesWithTheMeShortcutAndTheScreenCloses() {
        val model = modelFor(anAlbum("alb", owner = ALEX, members = listOf(member(ME, "Me"))))
        assertFalse(model.isOwner)

        model.leave()

        assertEquals(listOf("removeMember(alb|me)"), gateway.calls)
        assertEquals(1, deleted)
        assertEquals(1, gateway.notified)
    }

    // ---- Navigation ------------------------------------------------------------------------

    @Test
    fun backWalksUpThePagesAndRestoresFocusToTheRowThatOpenedThePage() {
        val model = modelFor()

        model.open(AlbumOptionsPage.People, fromKey = "people")
        model.open(AlbumOptionsPage.Person(ALEX), fromKey = "member-$ALEX")
        assertEquals(AlbumOptionsPage.Person(ALEX), model.page)

        assertTrue(model.back())
        assertEquals(AlbumOptionsPage.People, model.page)
        assertEquals("member-$ALEX", model.state.value.restoreFocusKey)

        assertTrue(model.back())
        assertEquals(AlbumOptionsPage.Menu, model.page)
        assertEquals("people", model.state.value.restoreFocusKey)

        assertFalse("nothing is left to go back to: the panel closes", model.back())
    }

    @Test
    fun aPanelOpenedOnTheCommentsLeavesWithOneBack() {
        val model = modelFor(start = AlbumOptionsPage.Comments)

        assertFalse(model.back())
    }

    @Test
    fun backIsHeldWhileADeleteIsRunning() {
        val model = modelFor()
        model.open(AlbumOptionsPage.ConfirmDelete)
        val held = CompletableDeferred<Unit>().also { gateway.gate = it }

        model.delete()
        assertTrue(model.back())
        assertEquals(AlbumOptionsPage.ConfirmDelete, model.page)

        held.complete(Unit)
        assertEquals(1, deleted)
    }

    @Test
    fun onlyTheOwnerCountsAsOwner() {
        assertTrue(modelFor(anAlbum("mine", owner = ME)).isOwner)
        assertFalse(modelFor(anAlbum("theirs", owner = ALEX)).isOwner)
    }
}
