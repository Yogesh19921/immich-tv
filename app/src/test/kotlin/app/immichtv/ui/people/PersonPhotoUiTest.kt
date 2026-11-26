package app.immichtv.ui.people

import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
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

/** "Use as person photo" in its side panel. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class PersonPhotoUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun face(id: String, personId: String?, name: String?) =
        AssetFace(id, personId, name, BoundingBox(0, 0, 100, 100), imageWidth = 1000, imageHeight = 1000)

    private var closed = 0

    private fun show(gateway: FakePeopleGateway, preferred: String? = null) {
        rule.leaveTouchMode()
        rule.setContent {
            ImmichTvTheme {
                val viewModel = remember { PersonPhotoViewModel("asset-1", preferred, gateway) { } }
                PersonPhotoContent(viewModel, MediaUrls("http://localhost/api/"), onClose = { closed++ })
            }
        }
        rule.settle()
    }

    @Test
    fun withOnePersonInThePhotoTheirPictureChangesAndThePanelClosesItself() {
        val gateway = FakePeopleGateway(faces = listOf(face("f1", "p1", "Mia")))

        show(gateway)

        assertEquals("featurePhoto p1 asset-1", gateway.calls.last())
        assertEquals(1, closed)
    }

    @Test
    fun withSeveralPeopleTheUserPicksAndTheOutcomeShowsBeforeItCloses() {
        val gateway = FakePeopleGateway(faces = listOf(face("f1", "p1", "Mia"), face("f2", "p2", "Noah")))
        show(gateway)
        rule.onNodeWithText("Whose picture should this photo be?").assertExists()
        rule.assertFocusedText("Mia")
        assertEquals(0, closed)

        rule.press("down")
        rule.assertFocusedText("Noah")
        rule.press("center")

        assertEquals("featurePhoto p2 asset-1", gateway.calls.last())
        assertEquals(1, closed)
    }

    @Test
    fun theViewedPersonIsUsedWithoutAsking() {
        val gateway = FakePeopleGateway(faces = listOf(face("f1", "p1", "Mia"), face("f2", "p2", "Noah")))

        show(gateway, preferred = "p2")

        assertEquals("featurePhoto p2 asset-1", gateway.calls.last())
    }

    @Test
    fun withNobodyInThePhotoThereIsNothingToChoose() {
        show(FakePeopleGateway(faces = listOf(face("f1", null, null))))

        rule.onNodeWithText("Nobody was recognised in this photo.").assertExists()
        assertEquals(0, closed)
    }

    @Test
    fun aRefusedChangeShowsAMessageAndKeepsTheChoice() {
        val gateway = FakePeopleGateway(faces = listOf(face("f1", "p1", "Mia"), face("f2", "p2", "Noah")))
            .apply { failing(prefix = "featurePhoto") }
        show(gateway)

        rule.press("center")

        rule.onNodeWithText("That did not work. Please try again.").assertExists()
        rule.assertFocusedText("Mia")
        assertEquals(0, closed)
    }
}
