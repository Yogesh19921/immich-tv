package app.immichtv.ui.sharing

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.albums.assertFocusedText
import app.immichtv.ui.albums.back
import app.immichtv.ui.albums.leaveTouchMode
import app.immichtv.ui.albums.press
import app.immichtv.ui.albums.settle
import app.immichtv.ui.theme.ImmichTvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The partners screen with the real view model and a fake server: focus, the picker and the confirmation. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class PartnersScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var timelineChanges = 0

    private fun backend() = FakePartnersBackend(
        sharedWithMe = listOf(aPartner("a", "Alex", inTimeline = true), aPartner("b", "Bea")),
        sharedByMe = listOf(aPartner("s", "Sam")),
        users = listOf(aUser("me", "Jane"), aUser("a", "Alex"), aUser("b", "Bea"), aUser("s", "Sam"), aUser("d", "Dora"), aUser("c", "Carl")),
    )

    private fun show(backend: FakePartnersBackend) {
        rule.leaveTouchMode()
        val model = PartnersViewModel(backend, myUserId = "me", onTimelineChanged = { timelineChanges++ })
        rule.setContent { ImmichTvTheme { PartnersScreen(model, MediaUrls("http://localhost/api/")) } }
        rule.settle()
    }

    @Test
    fun opensOnTheFirstPartnerAndDownWalksBothSections() {
        show(backend())

        rule.assertFocusedText("Photos from Alex")
        rule.press("down")
        rule.assertFocusedText("Photos from Bea")
        rule.press("down")
        rule.assertFocusedText("Add partner")
        rule.press("down")
        rule.assertFocusedText("Shared with Sam")
    }

    @Test
    fun selectSwitchesShowInTimelineAndRefreshesTheTimeline() {
        val backend = backend()
        show(backend)
        rule.assertFocusedText("Enabled")

        rule.press("center")

        rule.assertFocusedText("Disabled")
        assertEquals(listOf("a" to false), backend.timelineRequests)
        assertEquals(1, timelineChanges)
    }

    @Test
    fun theFirstSectionIsExplainedWhenNobodySharesWithTheUser() {
        show(FakePartnersBackend(sharedByMe = listOf(aPartner("s", "Sam"))))

        rule.onNodeWithText("Nobody shares their library with you yet.").assertExists()
        rule.assertFocusedText("Add partner")
    }

    @Test
    fun addingAPartnerPicksFromThePeopleNotSharedWithYet() {
        val backend = backend()
        show(backend)
        rule.press("down*2 center")

        rule.onNodeWithText("Select partner").assertExists()
        rule.assertFocusedText("Alex")
        // Everyone but the user and Sam, who is shared with already: Alex, Bea, Carl and Dora in name order.
        rule.press("down*2")
        rule.assertFocusedText("Carl")

        rule.press("center")

        assertEquals(listOf("c"), backend.added)
        rule.onNodeWithText("Select partner").assertDoesNotExist()
        rule.onNodeWithText("Shared with Carl").assertExists()
        rule.assertFocusedText("Add partner")
    }

    @Test
    fun backClosesThePickerAndFocusReturnsToTheAddRow() {
        show(backend())
        rule.press("down*2 center")

        rule.back()

        rule.onNodeWithText("Select partner").assertDoesNotExist()
        rule.assertFocusedText("Add partner")
    }

    @Test
    fun noOneLeftToAddIsSaidAndTheCloseButtonIsFocused() {
        show(FakePartnersBackend(sharedByMe = listOf(aPartner("s", "Sam")), users = listOf(aUser("me", "Jane"), aUser("s", "Sam"))))
        rule.press("center")

        rule.onNodeWithText("No more users to add").assertExists()
        rule.assertFocusedText("Close")
    }

    @Test
    fun stoppingToShareAsksFirstThenRemovesThePartnerAndFocusGoesToTheAddRow() {
        val backend = backend()
        show(backend)
        rule.press("down*3 center")

        rule.onNodeWithText("Sam will no longer be able to access your photos.").assertExists()
        rule.assertFocusedText("Cancel")
        assertEquals(emptyList<String>(), backend.removed)

        rule.press("down center")

        assertEquals(listOf("s"), backend.removed)
        rule.onNodeWithText("Shared with Sam").assertDoesNotExist()
        rule.onNodeWithText("Your photos are not yet shared with any partner.").assertExists()
        rule.assertFocusedText("Add partner")
    }
}
