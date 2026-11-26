package app.immichtv.ui.people

import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import app.immichtv.core.data.actions.AssetFace
import app.immichtv.core.data.actions.BoundingBox
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.theme.ImmichTvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The face editor over a photo with the D-pad. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class FaceEditorUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun face(id: String, x: Int, personId: String? = null, name: String? = null) =
        AssetFace(id, personId, name, BoundingBox(x, 300, x + 300, 700), imageWidth = 1440, imageHeight = 960)

    // Left to right: Mia, nobody, Noah.
    private val gateway = FakePeopleGateway(
        people = listOf(person("p2", "Noah"), person("p1", "Mia"), person("p3", "Ava"), person("u")),
        faces = listOf(face("f3", 900, "p2", "Noah"), face("f1", 100, "p1", "Mia"), face("f2", 500)),
    )
    private var closed = 0

    private fun show() {
        rule.leaveTouchMode()
        rule.setContent {
            ImmichTvTheme {
                val viewModel = remember { FaceEditorViewModel("asset-1", gateway) { } }
                FaceEditorContent(viewModel, "asset-1", MediaUrls("http://localhost/api/"), onClose = { closed++ })
            }
        }
        rule.settle()
    }

    private fun assertSelected(position: String) = rule.onNode(hasText("$position / 3", substring = true)).assertExists(rule.dump())

    @Test
    fun opensOnTheFaceFurthestLeftWithItsNameInTheCaption() {
        show()

        assertSelected("1")
        // Once in the frame of the face and once in the caption.
        rule.onAllNodesWithText("Mia").assertCountEquals(2)
        rule.onAllNodesWithText("Noah").assertCountEquals(1)
    }

    @Test
    fun leftAndRightStepThroughTheFacesAndWrapAround() {
        show()

        rule.press("right")
        assertSelected("2")
        rule.press("right right")
        assertSelected("1")
        rule.press("left")
        assertSelected("3")
    }

    @Test
    fun theFacesAreNamedInTheirFramesAndTheCaption() {
        show()

        rule.onAllNodesWithText("Unassigned").assertCountEquals(1)

        rule.press("right")

        rule.onAllNodesWithText("Unassigned").assertCountEquals(2)
    }

    @Test
    fun selectOpensThePanelOfTheFaceAndBackReturnsToTheFaces() {
        show()
        rule.press("right center")

        rule.assertFocusedText("Select person")
        rule.onNodeWithText("Create new person").assertExists()

        rule.back()

        rule.onNodeWithText("Create new person").assertDoesNotExist()
        assertEquals("the editor stays open", 0, closed)
        rule.press("right")
        assertSelected("3")
    }

    @Test
    fun backWithoutAPanelClosesTheEditor() {
        show()

        rule.back()

        assertEquals(1, closed)
    }

    @Test
    fun theFacePanelKeepsTheDpadToItself() {
        show()
        rule.press("center")

        rule.press("left left up up")
        rule.assertFocusedText("Select person")
        rule.press("down*10")
        rule.assertFocusedText("Close")
    }

    @Test
    fun aFaceIsGivenToAnExistingPersonThroughThePicker() {
        show()
        rule.press("right center center")

        // Everybody but hidden people: named ones alphabetically (Ava, Mia, Noah), then unnamed.
        rule.assertFocusedText("Ava")
        rule.press("down center")

        assertEquals("reassign f2 to p1", gateway.calls.last())
        rule.onNodeWithText("Assigned to Mia").assertExists()
        rule.onNodeWithText("Select person").assertDoesNotExist()
        rule.press("right")
        assertSelected("3")
    }

    @Test
    fun theFacesOwnPersonIsNotOfferedInThePicker() {
        show()
        rule.press("center center")

        rule.assertFocusedText("Ava")
        rule.press("down")
        rule.assertFocusedText("Noah")
        rule.press("down")
        rule.assertFocusedText("Unknown")
        rule.press("down*5")
        rule.assertFocusedText("Unknown")
    }

    @Test
    fun aNewPersonIsCreatedWithTheKeyboardFieldAndGetsTheFace() {
        show()
        rule.press("right center down center")

        rule.onNode(hasSetTextAction()).performTextReplacement("Zoe")
        rule.settle()
        rule.press("down center")

        assertEquals(listOf("faces asset-1", "createPerson 'Zoe'", "reassign f2 to new-1"), gateway.calls)
        rule.onNodeWithText("Created Zoe").assertExists()
        rule.onNodeWithText("Create new person").assertDoesNotExist()
    }

    @Test
    fun aRefusedAssignmentIsUndoneWithAMessage() {
        show()
        rule.press("right center center")
        gateway.failing()

        rule.press("down center")

        rule.onNodeWithText("That did not work. Please try again.").assertExists()
        rule.onAllNodesWithText("Unassigned").assertCountEquals(2)
    }
}

/** No faces, and a failure to load them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class FaceEditorStatesUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var closed = 0

    private fun show(gateway: FakePeopleGateway) {
        rule.leaveTouchMode()
        rule.setContent {
            ImmichTvTheme {
                val viewModel = remember { FaceEditorViewModel("asset-1", gateway) { } }
                FaceEditorContent(viewModel, "asset-1", MediaUrls("http://localhost/api/"), onClose = { closed++ })
            }
        }
        rule.settle()
    }

    @Test
    fun aPhotoWithoutFacesSaysSoAndBackCloses() {
        show(FakePeopleGateway())

        rule.onNodeWithText("No faces were found in this photo.").assertExists()
        rule.press("center left right")
        rule.back()

        assertEquals(1, closed)
    }

    @Test
    fun faceThatCannotBeLoadedCanBeRetried() {
        val gateway = FakePeopleGateway(faces = listOf(AssetFace("f", null, null, BoundingBox(10, 10, 100, 100), 1000, 1000))).apply { failing() }
        show(gateway)
        rule.onNodeWithText("Could not load this. Check your connection.").assertExists()
        rule.assertFocusedText("Try again")

        gateway.failing(null)
        rule.press("center")

        rule.onNodeWithText("Could not load this. Check your connection.").assertDoesNotExist()
        rule.onNode(hasText("1 / 1", substring = true)).assertExists()
    }
}
