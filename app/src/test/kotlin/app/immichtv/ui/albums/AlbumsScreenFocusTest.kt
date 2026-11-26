package app.immichtv.ui.albums

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.media.MediaUrls
import app.immichtv.slideshow.FakeSharedPreferences
import app.immichtv.ui.common.Load
import app.immichtv.ui.components.PanelRow
import app.immichtv.ui.components.rememberInitialFocus
import app.immichtv.ui.theme.ImmichTvTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class AlbumsScreenFocusTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val preferences = AlbumListPreferences(FakeSharedPreferences())
    private val opened = mutableListOf<String>()

    // Newest photo first (the default sort): Charlie, Bravo, Alpha, Theirs; by name: Alpha, Bravo, Charlie, Theirs.
    private val albums = listOf(
        anAlbum("a", "Alpha", end = LocalDate.of(2023, 1, 1), count = 3),
        anAlbum("b", "Bravo", end = LocalDate.of(2024, 1, 1), count = 2),
        anAlbum("c", "Charlie", end = LocalDate.of(2025, 1, 1), count = 1),
        anAlbum("t", "Theirs", owner = ALEX, end = LocalDate.of(2022, 1, 1), count = 9),
    )

    private fun show(list: List<AlbumItem> = albums) {
        rule.leaveTouchMode()
        rule.setContent {
            ImmichTvTheme {
                AlbumsContent(
                    state = Load.Loaded(list),
                    media = MediaUrls("http://localhost/api/"),
                    userId = ME,
                    onRetry = {},
                    onTab = {},
                    onSearch = {},
                    onSettings = {},
                    onOpenAlbum = { opened += it.id },
                    preferences = preferences,
                    createPanel = { _, onCancel -> PlaceholderCreatePanel(onCancel) },
                    onAlbumCreated = {},
                )
            }
        }
        rule.settle()
    }

    private fun left(name: String) = rule.onNodeWithContentDescription(name).getBoundsInRoot().left

    // From the first card: Up to Create album, then right along All, My albums, Shared with me to the sort button.
    private val toSortButton = "up right*4"

    @Test
    fun opensWithFocusOnTheFirstAlbumNotOnTheControls() {
        show()

        rule.assertFocusedDescription("Charlie")
    }

    @Test
    fun upFromTheFirstRowReachesTheControlsAndDownComesBack() {
        show()

        rule.press("up")
        rule.assertFocusedText("Create album")

        rule.press("down")
        rule.assertFocusedDescription("Charlie")
    }

    @Test
    fun selectingASortReordersTheGridAndFocusReturnsToTheSortButton() {
        show()
        rule.press(toSortButton)
        rule.assertFocusedText("Most recent photo")

        rule.press("center")
        rule.onNodeWithText("Sort albums by...").assertExists()
        rule.assertFocusedText("Most recent photo")

        rule.press("down*3 center")

        assertEquals(AlbumSort(AlbumSortKey.NAME), preferences.sort.value)
        rule.onNodeWithText("Sort albums by...").assertDoesNotExist()
        rule.assertFocusedText("Title")
        assertTrue(left("Alpha") < left("Bravo"))
        assertTrue(left("Bravo") < left("Charlie"))
        assertTrue(left("Charlie") < left("Theirs"))
    }

    @Test
    fun theSortPanelKeepsFocusInsideAndBackClosesIt() {
        show()
        rule.press("$toSortButton center")

        rule.press("up left right")
        rule.assertFocusedText("Most recent photo")
        rule.press("down*10 right left")
        rule.assertFocusedText("↓ Descending")

        rule.back()

        rule.onNodeWithText("Sort albums by...").assertDoesNotExist()
        rule.assertFocusedText("Most recent photo")
        assertEquals(AlbumSort(), preferences.sort.value)
    }

    @Test
    fun reversingTheOrderKeepsThePanelOpen() {
        show()
        rule.press("$toSortButton center down*5")

        rule.press("center")

        rule.assertFocusedText("↑ Ascending")
        assertEquals(AlbumSort(AlbumSortKey.RECENT_PHOTO, descending = false), preferences.sort.value)
    }

    @Test
    fun theFilterChipsNarrowTheGridWithoutTakingFocusAway() {
        show()
        rule.press("up right*2 center")
        rule.assertFocusedText("My albums")

        assertEquals(AlbumFilter.OWNED, preferences.filter.value)
        rule.onNodeWithContentDescription("Theirs").assertDoesNotExist()
        rule.onNodeWithContentDescription("Charlie").assertExists()

        rule.press("right center")
        rule.assertFocusedText("Shared with me")
        rule.onNodeWithContentDescription("Theirs").assertExists()
        rule.onNodeWithContentDescription("Charlie").assertDoesNotExist()
    }

    @Test
    fun aFilterWithNoAlbumsSaysSoAndKeepsFocusOnTheChip() {
        show(albums.filter { it.ownerId == ME })
        rule.press("up right*3 center")

        rule.onNodeWithText("It looks like you do not have any albums yet.").assertDoesNotExist()
        rule.onNodeWithText("No albums found").assertExists()
        rule.assertFocusedText("Shared with me")

        rule.press("left*2 center")

        rule.assertFocusedText("All")
        rule.onNodeWithContentDescription("Charlie").assertExists()
    }

    @Test
    fun anEmptyLibraryFocusesTheCreateButton() {
        show(emptyList())

        rule.assertFocusedText("Create album")
    }

    @Test
    fun theCreateButtonOpensThePanelAndCancelReturnsFocusToIt() {
        show()
        rule.press("up center")
        rule.assertFocusedText("Placeholder cancel")

        rule.press("center")

        rule.onNodeWithText("Placeholder cancel").assertDoesNotExist()
        rule.assertFocusedText("Create album")
    }

    @Test
    fun selectingAnAlbumOpensIt() {
        show()

        rule.press("right center")

        assertEquals(listOf("b"), opened)
    }
}

@Composable
private fun PlaceholderCreatePanel(onCancel: () -> Unit) {
    val focus = rememberInitialFocus()
    AlbumPanel("Placeholder") {
        PanelRow("Placeholder cancel", onClick = onCancel, modifier = Modifier.fillMaxWidth().focusRequester(focus))
    }
}
