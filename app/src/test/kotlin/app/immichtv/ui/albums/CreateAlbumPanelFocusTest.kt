package app.immichtv.ui.albums

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import app.immichtv.core.data.AlbumItem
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
class CreateAlbumPanelFocusTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val gateway = FakeGateway()
    private val created = mutableListOf<AlbumItem>()
    private var cancelled = 0

    private fun show() {
        rule.leaveTouchMode()
        val model = CreateAlbumModel(TestScope(UnconfinedTestDispatcher()), gateway) { created += it }
        rule.setContent { ImmichTvTheme { CreateAlbumContent(model) { cancelled++ } } }
        rule.settle()
    }

    private fun type(field: Int, text: String) {
        rule.onAllNodes(hasSetTextAction())[field].performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        rule.settle()
    }

    @Test
    fun opensOnTheNameFieldAndDownWalksToTheButtons() {
        show()
        rule.onAllNodes(hasSetTextAction())[0].assertIsFocused()

        rule.press("down")
        rule.onAllNodes(hasSetTextAction())[1].assertIsFocused()

        rule.press("down")
        rule.assertFocusedText("Create album")

        rule.press("down")
        rule.assertFocusedText("Cancel")

        rule.press("down right left")
        rule.assertFocusedText("Cancel")
    }

    @Test
    fun createSendsTheTypedNameAndDescription() {
        show()
        type(0, "Summer 2026")
        type(1, "Beach days")

        rule.press("down*2 center")

        assertEquals(listOf("createAlbum(Summer 2026|Beach days)"), gateway.calls)
        assertEquals(listOf("Summer 2026"), created.map { it.name })
        assertEquals(1, gateway.notified)
    }

    @Test
    fun aBlankNameCreatesAnUnnamedAlbum() {
        show()

        rule.press("down*2 center")

        assertEquals(listOf("createAlbum(Unnamed Album|null)"), gateway.calls)
    }

    @Test
    fun aFailedCreateShowsTheErrorAndKeepsTheButtonsUsable() {
        gateway.failing += "createAlbum"
        show()
        rule.press("down*2 center")

        rule.onNodeWithText("Failed to create album").assertExists()
        rule.assertFocusedText("Create album")
        assertTrue(created.isEmpty())

        gateway.failing.clear()
        rule.press("center")
        assertEquals(1, created.size)
    }

    @Test
    fun cancelCallsBack() {
        show()

        rule.press("down*3 center")

        assertEquals(1, cancelled)
    }
}
