package app.immichtv.ui.people

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import app.immichtv.core.data.PersonItem
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.common.DetailScaffold
import app.immichtv.ui.components.rememberInitialFocus
import app.immichtv.ui.theme.ImmichTvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** A person's own screen: the header, and the options panel opened from it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class PersonDetailUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val born = LocalDate.of(1990, 5, 17)
    private val merged = mutableListOf<String>()
    private lateinit var gateway: FakePeopleGateway

    private fun show(mia: PersonItem = person("a", "Mia", birthDate = born)) {
        gateway = FakePeopleGateway(listOf(mia, person("b", "Noah")), photoCount = 128)
        rule.leaveTouchMode()
        rule.setContent {
            ImmichTvTheme {
                val viewModel = remember { PersonDetailViewModel("a", gateway) { } }
                PersonDetailContent(
                    viewModel = viewModel,
                    media = MediaUrls("http://localhost/api/"),
                    fallbackTitle = "?",
                    onMerged = { merged += it.id },
                ) { title, subtitle, headerActions ->
                    DetailScaffold(title = title, subtitle = subtitle, actions = headerActions) {
                        // Stands for the photo grid.
                        val focus = rememberInitialFocus()
                        Box(
                            Modifier.size(200.dp).background(Color.DarkGray).focusRequester(focus).semantics(mergeDescendants = true) {}.focusable(),
                        ) { Text("Photos") }
                    }
                }
            }
        }
        rule.settle()
    }

    @Test
    fun theHeaderShowsTheNameTheCountTheBirthdayAndTheAge() {
        show()

        rule.onNodeWithText("Mia").assertExists()
        rule.onNodeWithText("128 items").assertExists()
        rule.onNodeWithText("Born on May 17, 1990").assertExists()
        rule.onNodeWithText("Age ${ageInYears(born, LocalDate.now())}").assertExists()
    }

    @Test
    fun aHiddenPersonIsLabelledInTheHeader() {
        show(person("a", "Mia", hidden = true))

        rule.onNodeWithText("Hidden").assertExists()
    }

    @Test
    fun aPersonWithoutANameIsCalledUnknown() {
        show(person("a"))

        rule.onNodeWithText("Unknown").assertExists()
    }

    @Test
    fun theOptionsButtonIsAboveThePhotosAndItsPanelReturnsFocusToIt() {
        show()
        rule.assertFocusedText("Photos")

        rule.press("up")
        rule.assertFocusedText("Options")

        rule.press("center")
        rule.assertFocusedText("Change name")

        rule.back()

        rule.onNodeWithText("Change name").assertDoesNotExist()
        rule.assertFocusedText("Options")
    }

    @Test
    fun aRenameChangesTheTitleAtOnce() {
        show()
        rule.press("up center center")

        rule.onNode(hasSetTextAction()).performTextReplacement("Maya")
        rule.settle()
        rule.press("down center")

        assertEquals("rename a 'Maya'", gateway.calls.last())
        rule.onNodeWithText("Maya").assertExists()
        rule.onNodeWithText("Mia").assertDoesNotExist()
        rule.assertFocusedText("Options")
    }

    @Test
    fun mergingThePersonIntoAnotherOneReportsTheTargetToLeaveTheScreen() {
        show()

        // Options -> Merge into another person (the fifth row) -> Noah -> confirm.
        rule.press("up center down*4 center center down center")

        assertEquals("merge a into b", gateway.calls.last())
        assertEquals(listOf("b"), merged)
        rule.onNodeWithText("Merge people").assertDoesNotExist()
    }

    @Test
    fun theOptionsOfAPersonWithABirthdayOfferToEditIt() {
        show()
        rule.press("up center")

        rule.onNodeWithText("Edit birthday").assertExists()
    }
}
