package app.immichtv.ui.sharing

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.immichtv.ui.albums.assertFocusedText
import app.immichtv.ui.albums.back
import app.immichtv.ui.albums.leaveTouchMode
import app.immichtv.ui.albums.press
import app.immichtv.ui.albums.settle
import app.immichtv.ui.theme.ImmichTvTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

/** The shared links screen with the real view model and a fake server: focus, panels and what each key does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class SharedLinksScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val now = LocalDateTime.of(2026, 11, 25, 12, 0)
    private val clock = Clock.fixed(Instant.parse("2026-11-25T12:00:00Z"), ZoneOffset.UTC)

    private val holiday = aSharedLink("a", albumName = "Holiday")
    private val photos = aSharedLink("b")
    private val city = aSharedLink("c", albumName = "City", expiresAt = now.minusDays(2), allowDownload = false, showMetadata = false)

    private fun show(backend: FakeLinksBackend) {
        rule.leaveTouchMode()
        val model = SharedLinksViewModel(backend, clock)
        rule.setContent { ImmichTvTheme { SharedLinksScreen(model) } }
        rule.settle()
    }

    @Test
    fun opensOnTheFirstLinkAndDownWalksTheList() {
        show(FakeLinksBackend(listOf(holiday, photos, city)))

        rule.assertFocusedText("Holiday")
        rule.press("down")
        rule.assertFocusedText("3 assets")
        rule.press("down")
        rule.assertFocusedText("City")
        rule.onNodeWithText("Expired").assertExists()
    }

    @Test
    fun noLinksShowTheEmptyMessage() {
        show(FakeLinksBackend(emptyList()))

        rule.onNodeWithText("You don't have any shared links").assertExists()
    }

    @Test
    fun selectOpensTheOptionsWithFocusOnTheFirstRowAndBackGivesFocusBackToTheCard() {
        show(FakeLinksBackend(listOf(holiday, photos, city)))

        rule.press("down center")
        rule.assertFocusedText("View QR code")
        rule.onNodeWithText("Allow downloads").assertExists()

        rule.back()

        rule.onNodeWithText("View QR code").assertDoesNotExist()
        rule.assertFocusedText("3 assets")
    }

    @Test
    fun theQrCodePanelHasACloseButtonAndGoesBackToTheOptions() {
        show(FakeLinksBackend(listOf(holiday)))
        rule.press("center center")

        rule.onNodeWithText("QR code").assertExists()
        rule.assertFocusedText("Close")

        rule.press("center")

        rule.onNodeWithText("QR code").assertDoesNotExist()
        rule.assertFocusedText("View QR code")
    }

    @Test
    fun selectOnTheSwitchesChangesThemAndKeepsFocusOnTheRow() {
        val backend = FakeLinksBackend(listOf(holiday))
        show(backend)

        rule.press("center down")
        rule.assertFocusedText("Enabled")
        rule.press("center")

        rule.assertFocusedText("Disabled")
        assertFalse(backend.links.single().allowDownload)

        rule.press("down center")

        // Hiding the metadata took the downloads with it, so both rows read Disabled now.
        assertFalse(backend.links.single().showMetadata)
        rule.assertFocusedText("Show metadata")
    }

    @Test
    fun anExpiryIsChosenFromTheListAndTheOptionsComeBackOnTheExpiryRow() {
        val backend = FakeLinksBackend(listOf(holiday))
        show(backend)
        rule.press("center down*3")
        rule.assertFocusedText("Expiration")
        rule.onNodeWithText("Never").assertExists()

        rule.press("center")
        rule.assertFocusedText("Never")
        rule.onNodeWithText("Expire after").assertExists()
        rule.press("down*2 center")

        assertEquals(listOf("a" to now.plusDays(7)), backend.expiries)
        rule.assertFocusedText("Expiration")
        rule.onNodeWithText("Dec 2, 2026").assertExists()
    }

    @Test
    fun deletingAsksFirstThenRemovesTheLinkAndFocusMovesToItsNeighbour() {
        val backend = FakeLinksBackend(listOf(holiday, photos, city))
        show(backend)
        rule.press("down center down*4 center")

        rule.onNodeWithText("Are you sure you want to delete this shared link?").assertExists()
        rule.assertFocusedText("Cancel")
        assertEquals(emptyList<String>(), backend.deleted)

        rule.press("down center")

        assertEquals(listOf("b"), backend.deleted)
        rule.onNodeWithText("3 assets").assertDoesNotExist()
        rule.assertFocusedText("City")
    }

    @Test
    fun cancellingTheDeleteKeepsTheLink() {
        val backend = FakeLinksBackend(listOf(holiday))
        show(backend)
        rule.press("center down*4 center")

        rule.press("center")

        assertEquals(emptyList<String>(), backend.deleted)
        rule.assertFocusedText("Delete")
    }
}
