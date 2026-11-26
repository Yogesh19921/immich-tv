package app.immichtv.ui.albums

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.tv.material3.Text
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.actions.AlbumAssetOrder
import app.immichtv.core.data.actions.AlbumRole
import app.immichtv.ui.theme.ImmichTvTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class AlbumOptionsPanelFocusTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val gateway = FakeGateway().apply { allUsers += user("kim-id", "Kim") }
    private val changed = mutableListOf<AlbumItem>()
    private var closed = 0
    private var deleted = 0

    private val owned = anAlbum("alb", "Holiday", members = listOf(member(ALEX, "Alex", AlbumRole.EDITOR), member(SAM, "Sam")))
    private val shared = anAlbum("theirs", "Family", owner = ALEX, ownerName = "Alex", members = listOf(member(ME, "Me")))

    private fun show(album: AlbumItem = owned, start: AlbumOptionsPage = AlbumOptionsPage.Menu) {
        gateway.albums[album.id] = album
        rule.leaveTouchMode()
        val model = AlbumOptionsModel(
            TestScope(UnconfinedTestDispatcher()), gateway, album, start, onChanged = { changed += it }, onDeleted = { deleted++ },
        )
        rule.setContent { ImmichTvTheme { AlbumOptionsContent(model, onClose = { closed++ }) { CommentsPlaceholder() } } }
        rule.settle()
    }

    private fun type(field: Int, text: String) {
        rule.onAllNodes(hasSetTextAction())[field].performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        rule.settle()
    }

    // Menu of an owner of a shared album: Comments, Change name, Edit description, Sort order, Comments and likes,
    // Share with people, Create shared link, Delete album.

    @Test
    fun theMenuOpensOnTheFirstOptionAndKeepsFocusInside() {
        show()
        rule.assertFocusedText("Comments")

        rule.press("up left right")
        rule.assertFocusedText("Comments")

        rule.press("down*20 right left")
        rule.assertFocusedText("Delete album")
    }

    @Test
    fun anAlbumNotSharedHasNoCommentsEntry() {
        show(anAlbum("solo", "Solo"))

        rule.assertFocusedText("Change name")
        rule.onNodeWithText("Comments").assertDoesNotExist()
        rule.onNodeWithText("Comments and likes").assertDoesNotExist()
    }

    @Test
    fun theRenamePageOpensOnTheFieldAndBackReturnsToTheRow() {
        show()
        rule.press("down center")
        rule.onAllNodes(hasSetTextAction())[0].assertIsFocused()

        rule.back()

        rule.assertFocusedText("Change name")
        assertEquals(0, closed)
    }

    @Test
    fun savingANewNameReturnsToTheMenuOnTheSameRow() {
        show()
        rule.press("down center")
        type(0, "Summer 2026")

        rule.press("down center")

        assertEquals(listOf("rename(alb|Summer 2026)", "album(alb)"), gateway.calls)
        assertEquals(listOf("Summer 2026"), changed.map { it.name })
        rule.assertFocusedText("Change name")
    }

    @Test
    fun theDescriptionHasItsOwnPage() {
        show()

        rule.press("down*2 center")

        rule.onNodeWithText("Edit description").assertExists()
        rule.onAllNodes(hasSetTextAction())[0].assertIsFocused()
    }

    @Test
    fun theOrderAndTheActivityToggleInPlace() {
        show()
        rule.press("down*3")
        rule.assertFocusedText("Sort order")
        rule.onNodeWithText("Newest first").assertExists()

        rule.press("center")

        rule.onNodeWithText("Oldest first").assertExists()
        rule.assertFocusedText("Sort order")
        assertEquals(AlbumAssetOrder.OLDEST_FIRST, gateway.albums.getValue("alb").order)

        rule.press("down center")

        rule.assertFocusedText("Comments and likes")
        rule.onNodeWithText("Off").assertExists()
        rule.onNodeWithText("Comments").assertDoesNotExist()
    }

    @Test
    fun thePeoplePageListsTheOwnerAndTheMembers() {
        show()
        rule.press("down*5 center")

        rule.assertFocusedText("Add people")
        rule.onNodeWithText("You").assertExists()
        rule.onNodeWithText("Alex").assertExists()
        rule.onNodeWithText("Editor").assertExists()
        rule.onNodeWithText("Sam").assertExists()
    }

    @Test
    fun addingSomebodyPicksTheRoleThenThePersonAndReturnsToTheList() {
        show()
        rule.press("down*5 center center")
        rule.assertFocusedText("Role")
        rule.onNodeWithText("Viewer").assertExists()

        rule.press("center")
        rule.onNodeWithText("Editor", substring = false).assertExists()
        rule.press("down")
        rule.assertFocusedText("Kim")
        rule.press("center")

        assertEquals("addMembers(alb|kim-id|EDITOR)", gateway.calls.first { it.startsWith("addMembers") })
        rule.assertFocusedText("Add people")
        rule.onNodeWithText("Kim").assertExists()
    }

    @Test
    fun aMemberPageChangesTheRoleAndReturnsToTheMembersRow() {
        show()
        rule.press("down*5 center down*2 center")
        rule.assertFocusedText("Editor")

        rule.press("down center")

        assertEquals("setMemberRole(alb|$ALEX|VIEWER)", gateway.calls.first { it.startsWith("setMemberRole") })
        rule.assertFocusedText("Alex")
    }

    @Test
    fun removingAMemberGoesBackToTheList() {
        show()
        rule.press("down*5 center down*3 center")
        rule.assertFocusedText("Viewer")

        rule.press("down*2 center")

        assertEquals("removeMember(alb|$SAM)", gateway.calls.first { it.startsWith("removeMember") })
        rule.onNodeWithText("Sam").assertDoesNotExist()
    }

    @Test
    fun theLinkIsCreatedFromTheFormAndShownInLargeType() {
        show()
        rule.press("down*6 center")
        rule.assertFocusedText("Create link")

        rule.press("up center")
        rule.assertFocusedText("Show metadata")
        rule.press("down center")

        rule.onNodeWithText("http://server/share/key").assertExists()
        rule.assertFocusedText("Done")
        assertTrue(gateway.lastLinkRequest != null)

        rule.press("center")
        rule.assertFocusedText("Create shared link")
    }

    @Test
    fun deletingAsksFirstAndTheQuestionTrapsFocus() {
        show()
        rule.press("down*7 center")
        rule.assertFocusedText("Cancel")

        rule.press("up left right")
        rule.assertFocusedText("Cancel")
        rule.press("down*3")
        rule.assertFocusedText("Delete")

        rule.press("up center")

        rule.assertFocusedText("Delete album")
        assertTrue(gateway.calls.none { it.startsWith("deleteAlbum") })
        assertEquals(0, deleted)

        rule.press("center down center")

        assertEquals(listOf("deleteAlbum(alb)"), gateway.calls)
        assertEquals(1, deleted)
    }

    @Test
    fun aMemberSeesWhoSharedItAndCanLeave() {
        show(shared)
        rule.assertFocusedText("Comments")
        rule.onNodeWithText("Change name").assertDoesNotExist()

        rule.press("down center")
        rule.onNodeWithText("Alex").assertExists()
        rule.onNodeWithText("Owner").assertExists()
        rule.back()

        rule.press("down*2 center")
        rule.assertFocusedText("Cancel")
        rule.press("down center")

        assertEquals(listOf("removeMember(theirs|me)"), gateway.calls)
        assertEquals(1, deleted)
    }

    @Test
    fun backClosesThePanelOnlyFromTheMenu() {
        show()
        rule.press("down center")

        rule.back()
        assertEquals(0, closed)

        rule.back()
        assertEquals(1, closed)
    }

    @Test
    fun aPanelStartedOnTheCommentsLeavesWithOneBack() {
        show(start = AlbumOptionsPage.Comments)
        rule.onNodeWithText("comments page").assertExists()

        rule.back()

        assertEquals(1, closed)
    }
}

@Composable
private fun CommentsPlaceholder() {
    Text("comments page")
}
