package app.immichtv.ui.people

import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.theme.ImmichTvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The "Name people" flow with the D-pad. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class NamePeopleUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val gateway = FakePeopleGateway(listOf(person("a"), person("b", "Mia"), person("c"), person("d")))
    private var closed = 0
    private var notified = 0

    private fun show() {
        rule.leaveTouchMode()
        rule.setContent {
            ImmichTvTheme {
                val viewModel = remember { NamePeopleViewModel(gateway) { notified++ } }
                NamePeopleContent(viewModel, MediaUrls("http://localhost/api/"), onClose = { closed++ })
            }
        }
        rule.settle()
    }

    private fun assertNameFieldFocused() {
        rule.onNode(hasSetTextAction() and isFocused()).assertExists("the name field has no focus\n${rule.dump()}")
    }

    @Test
    fun opensWithFocusOnTheNameFieldOfTheFirstPerson() {
        show()

        assertNameFieldFocused()
        rule.onNodeWithText("1 of 3").assertExists()
        rule.onNodeWithText("Who is this?").assertExists()
    }

    @Test
    fun aTypedNameIsSavedByNextAndTheFieldIsReadyForTheNextPerson() {
        show()
        rule.onNode(hasSetTextAction()).performTextReplacement("Noah")
        rule.settle()

        rule.press("down center")

        assertEquals("rename a 'Noah'", gateway.calls.last())
        rule.onNodeWithText("2 of 3").assertExists()
        assertNameFieldFocused()

        // The field starts empty for the next person: Next with nothing typed only moves on.
        rule.press("down center")

        assertEquals(listOf("allPeople", "rename a 'Noah'"), gateway.calls)
        rule.onNodeWithText("3 of 3").assertExists()
    }

    @Test
    fun skipMovesOnWithoutSavingAndPreviousComesBack() {
        show()
        rule.onNodeWithText("Previous").assertDoesNotExist()

        rule.press("down down center")

        assertEquals(listOf("allPeople"), gateway.calls)
        rule.onNodeWithText("2 of 3").assertExists()
        rule.onNodeWithText("Previous").assertExists()

        rule.press("down*3 center")

        rule.onNodeWithText("1 of 3").assertExists()
    }

    @Test
    fun goingBackShowsTheNameThatWasTyped() {
        show()
        rule.onNode(hasSetTextAction()).performTextReplacement("Noah")
        rule.settle()
        rule.press("down center")

        rule.press("down down down center")

        rule.onNodeWithText("Noah").assertExists()
        rule.onNodeWithText("1 of 3").assertExists()
    }

    @Test
    fun whenEverybodyWasPassedTheFlowSaysSoAndDoneLeaves() {
        show()
        rule.onNode(hasSetTextAction()).performTextReplacement("Noah")
        rule.settle()
        rule.press("down center")
        rule.press("down down center")
        rule.press("down down center")

        rule.onNodeWithText("That was everybody.").assertExists()
        rule.onNodeWithText("1 person named").assertExists()
        rule.assertFocusedText("Done")

        rule.press("center")

        assertEquals(1, closed)
        assertEquals("other screens are told once, when the flow is left", 1, notified)
    }

    @Test
    fun theDoneButtonInTheHeaderLeavesAtAnyTime() {
        show()

        rule.press("up")
        rule.assertFocusedText("Done")
        rule.press("center")

        assertEquals(1, closed)
        assertEquals(0, notified)
    }

    @Test
    fun aFailedSaveStaysOnThePerson() {
        show()
        gateway.failing()
        rule.onNode(hasSetTextAction()).performTextReplacement("Noah")
        rule.settle()

        rule.press("down center")

        rule.onNodeWithText("1 of 3").assertExists()
        rule.onNodeWithText("That did not work. Please try again.").assertExists()
    }
}
