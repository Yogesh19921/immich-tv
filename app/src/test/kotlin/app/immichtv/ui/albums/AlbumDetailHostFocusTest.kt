package app.immichtv.ui.albums

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.tv.material3.Text
import app.immichtv.core.data.AlbumItem
import app.immichtv.ui.theme.ImmichTvTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class AlbumDetailHostFocusTest {
    private val main = MainDispatcherRule()
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(main).around(rule)

    private val gateway = FakeGateway()
    private lateinit var host: AlbumDetailHost

    private fun show(album: AlbumItem) {
        gateway.albums[album.id] = album
        host = AlbumDetailHost(AlbumDetailViewModel(album.id, gateway), FocusRequester(), FocusRequester())
        rule.leaveTouchMode()
        rule.setContent {
            ImmichTvTheme {
                Box(Modifier.fillMaxSize()) {
                    Column { AlbumHeaderActions(host) }
                    AlbumDetailOverlayContent(host) { current, start, onClose, onGone, onChanged ->
                        val model = remember {
                            AlbumOptionsModel(TestScope(UnconfinedTestDispatcher()), gateway, current, start, onChanged, onGone)
                        }
                        AlbumOptionsContent(model, onClose) { Text("comments page") }
                    }
                }
            }
        }
        rule.settle()
    }

    private fun focus(requester: FocusRequester) {
        rule.runOnUiThread { requester.requestFocus() }
        rule.settle()
    }

    private val sharedAlbum = anAlbum("alb", "Holiday", members = listOf(member(ALEX)))

    @Test
    fun aSharedAlbumWithActivityOffersCommentsAndOptions() {
        show(sharedAlbum)

        rule.onNodeWithText("Comments").assertExists()
        rule.onNodeWithText("Options").assertExists()
    }

    @Test
    fun anAlbumNobodySharesOnlyOffersOptions() {
        show(anAlbum("solo", "Solo"))

        rule.onNodeWithText("Comments").assertDoesNotExist()
        rule.onNodeWithText("Options").assertExists()
    }

    @Test
    fun optionsOpenTheMenuAndBackHandsFocusBackToTheAction() {
        show(sharedAlbum)
        focus(host.optionsFocus)
        rule.assertFocusedText("Options")

        rule.press("center")
        rule.assertFocusedText("Comments")
        rule.onNodeWithText("Sort order").assertExists()

        rule.back()

        rule.onNodeWithText("Sort order").assertDoesNotExist()
        rule.assertFocusedText("Options")
    }

    @Test
    fun theCommentsActionGoesStraightToTheCommentsAndBackReturnsToIt() {
        show(sharedAlbum)
        focus(host.commentsFocus)
        rule.assertFocusedText("Comments")

        rule.press("center")
        rule.onNodeWithText("comments page").assertExists()

        rule.back()

        rule.onNodeWithText("comments page").assertDoesNotExist()
        rule.assertFocusedText("Comments")
    }

    @Test
    fun backInASubPageWalksUpInsideTheOverlayBeforeClosingIt() {
        show(sharedAlbum)
        focus(host.optionsFocus)
        rule.press("center down center")
        rule.onNode(hasSetTextAction()).assertExists()

        rule.back()

        rule.onNodeWithText("Sort order").assertExists()
        rule.assertFocusedText("Change name")

        rule.back()

        rule.onNodeWithText("Sort order").assertDoesNotExist()
        rule.assertFocusedText("Options")
    }

    @Test
    fun aRenameInTheOptionsReachesTheLoadedAlbum() {
        show(sharedAlbum)
        focus(host.optionsFocus)
        rule.press("center down center")
        rule.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString("Summer")) }
        rule.settle()

        rule.press("down center")

        assertEquals("Summer", host.album.value?.name)
        rule.assertFocusedText("Change name")
    }
}
