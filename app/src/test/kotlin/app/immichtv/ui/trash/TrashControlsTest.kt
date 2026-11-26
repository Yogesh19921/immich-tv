package app.immichtv.ui.trash

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.immichtv.ui.albums.assertFocusedText
import app.immichtv.ui.albums.back
import app.immichtv.ui.albums.leaveTouchMode
import app.immichtv.ui.albums.press
import app.immichtv.ui.albums.settle
import app.immichtv.ui.common.DetailScaffold
import app.immichtv.ui.sharing.StatusToastHost
import app.immichtv.ui.theme.ImmichTvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Trash screen's header buttons, retention note and confirmations around a stand-in for the photo grid. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class TrashControlsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val events = mutableListOf<String>()

    private val backend = object : TrashBackend {
        override suspend fun trashDays() = 30

        override suspend fun restoreAll(): Int {
            events += "restoreAll"
            return 2
        }

        override suspend fun emptyTrash() {
            events += "emptyTrash"
        }
    }

    @Composable
    private fun Screen(viewModel: TrashViewModel) {
        Box(Modifier.fillMaxSize()) {
            DetailScaffold(title = "Trash", actions = { TrashHeaderActions(viewModel) }) {
                TrashInfoLine(viewModel)
            }
            TrashActionsPanel(viewModel)
            StatusToastHost(viewModel.messages)
        }
    }

    private fun show() {
        rule.leaveTouchMode()
        val model = TrashViewModel(backend, onTrashChanged = { events += "trashChanged" }, onRestored = { events += "restored" })
        rule.setContent { ImmichTvTheme { Screen(model) } }
        rule.settle()
    }

    @Test
    fun theRetentionNoteNamesTheServersDays() {
        show()

        rule.onNodeWithText("Trashed items will be permanently deleted after 30 days").assertExists()
    }

    @Test
    fun restoreAllAsksFirstAndBackReturnsFocusToTheButton() {
        show()
        rule.press("down")
        rule.assertFocusedText("Restore all")

        rule.press("center")
        rule.onNodeWithText("Restore everything in the trash back to your library?").assertExists()
        rule.assertFocusedText("Cancel")
        rule.back()

        rule.onNodeWithText("Restore everything in the trash back to your library?").assertDoesNotExist()
        rule.assertFocusedText("Restore all")
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun confirmingRestoreAllRestoresAndRefreshesTheLibraryAndTheTrash() {
        show()

        rule.press("down center down center")

        assertEquals(listOf("restoreAll", "restored", "trashChanged"), events)
        rule.onNodeWithText("Restored").assertExists()
    }

    @Test
    fun emptyingTheBinShowsTheServersWarningAndOnlyRefreshesTheTrash() {
        show()
        rule.press("down right center")

        rule.onNodeWithText("Are you sure you want to empty the trash?", substring = true).assertExists()
        rule.assertFocusedText("Cancel")
        rule.press("down center")

        assertEquals(listOf("emptyTrash", "trashChanged"), events)
        rule.onNodeWithText("Deleted").assertExists()
    }

    @Test
    fun cancellingEmptyingTheBinDoesNothing() {
        show()
        rule.press("down right center center")

        assertEquals(emptyList<String>(), events)
        rule.assertFocusedText("Empty trash")
    }
}
