package app.immichtv.ui.people

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.theme.ImmichTvTheme
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The People tab in a real Compose window with the D-pad: where focus starts, what the Menu key opens, where focus goes
 * when a panel closes or the person moved, and that a panel keeps the D-pad to itself.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class PeopleScreenUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    // Shown as: Zed (favorite), Mia, Ava, Unknown / Unknown; Hank is hidden.
    private val gateway = FakePeopleGateway(
        listOf(
            person("m", "Mia"),
            person("a", "Ava"),
            person("z", "Zed", favorite = true),
            person("u1"),
            person("u2"),
            person("h", "Hank", hidden = true),
        ),
    )
    private val opened = mutableListOf<String>()
    private var naming = 0

    private fun show() {
        rule.leaveTouchMode()
        rule.setContent {
            ImmichTvTheme {
                val viewModel = remember { PeopleViewModel(gateway, notifyChanged = {}, changes = emptyFlow()) }
                PeopleScreenContent(
                    viewModel = viewModel,
                    media = MediaUrls("http://localhost/api/"),
                    onTab = {},
                    onSearch = {},
                    onSettings = {},
                    onOpenPerson = { opened += it.id },
                    onNamePeople = { naming++ },
                )
            }
        }
        rule.settle()
    }

    private fun assertGone(text: String) = rule.onNodeWithText(text).assertDoesNotExist()

    @Test
    fun opensWithFocusOnTheFirstPerson() {
        show()

        rule.assertFocusedText("Zed")
    }

    @Test
    fun theDpadMovesAcrossTheGridAndSelectOpensThePersonsPhotos() {
        show()

        rule.press("right right center")

        assertEquals(listOf("a"), opened)
    }

    @Test
    fun menuOpensTheOptionsOfTheFocusedPersonAndBackBringsFocusBack() {
        show()
        rule.press("right")

        rule.press("menu")

        rule.assertFocusedText("Change name")
        assertTrue("the person's own page was not opened", opened.isEmpty())

        rule.back()

        assertGone("Change name")
        rule.assertFocusedText("Mia")
    }

    @Test
    fun holdingOkOpensTheOptionsOnReleaseAndTheReleaseDoesNotClickTheirFirstRow() {
        show()
        val downTime = SystemClock.uptimeMillis()
        fun center(action: Int, repeat: Int = 0, flags: Int = 0) = KeyEvent(
            downTime, downTime + repeat * 50L, action, KeyEvent.KEYCODE_DPAD_CENTER, repeat, 0, 0, 0, flags, InputDevice.SOURCE_DPAD,
        )

        rule.runOnUiThread {
            rule.activity.dispatchKeyEvent(center(KeyEvent.ACTION_DOWN))
            rule.activity.dispatchKeyEvent(center(KeyEvent.ACTION_DOWN, repeat = 1, flags = KeyEvent.FLAG_LONG_PRESS))
            rule.activity.dispatchKeyEvent(center(KeyEvent.ACTION_DOWN, repeat = 2))
        }
        rule.settle()
        assertGone("Change name")

        rule.runOnUiThread { rule.activity.dispatchKeyEvent(center(KeyEvent.ACTION_UP)) }
        rule.settle()

        rule.assertFocusedText("Change name")
        assertTrue("the person's own page was not opened", opened.isEmpty())
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
    }

    @Test
    fun aShortOkPressStillOpensThePersonsPhotos() {
        show()
        val downTime = SystemClock.uptimeMillis()
        fun center(action: Int) =
            KeyEvent(downTime, downTime + 40, action, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0, 0, 0, 0, InputDevice.SOURCE_DPAD)

        rule.runOnUiThread {
            rule.activity.dispatchKeyEvent(center(KeyEvent.ACTION_DOWN))
            rule.activity.dispatchKeyEvent(center(KeyEvent.ACTION_UP))
        }
        rule.settle()

        assertEquals(listOf("z"), opened)
    }

    @Test
    fun theOptionsPanelKeepsTheDpadToItself() {
        show()
        rule.press("menu")

        rule.press("left left up up")
        rule.assertFocusedText("Change name")

        rule.press("down*20 right left")
        rule.assertFocusedText("Merge into another person")
    }

    @Test
    fun aFavoriteMovesToTheFrontAndFocusFollowsThem() {
        show()
        rule.press("right right menu down center")

        assertEquals("favorite a true", gateway.calls.last())
        assertGone("Change name")
        // Ava is a favorite now: Ava, Zed, Mia, ...
        rule.assertFocusedText("Ava")
    }

    @Test
    fun hidingAPersonTakesThemOffTheTabAndFocusGoesToTheNextOne() {
        show()

        rule.press("menu down*2 center")

        assertEquals("hidden z true", gateway.calls.last())
        assertGone("Zed")
        rule.assertFocusedText("Mia")
    }

    @Test
    fun hiddenPeopleAreShownOnRequestAtTheEndAndLabelled() {
        show()
        assertGone("Hank")

        rule.press("up right center")

        rule.assertFocusedText("Show hidden people (1)")
        rule.onNodeWithText("Hank").assertExists()
        rule.onNodeWithText("Hidden").assertExists()
    }

    @Test
    fun theNamePeopleButtonOpensTheFlowAndIsReachedFromTheFirstRow() {
        show()

        rule.press("up")
        rule.assertFocusedText("Name people · 2")
        rule.press("center")

        assertEquals(1, naming)
    }

    @Test
    fun aPersonIsRenamedThroughThePanelWithTheKeyboardField() {
        show()
        rule.press("menu center")
        rule.onNode(hasSetTextAction()).performTextReplacement("Zoe")
        rule.settle()

        rule.press("down center")

        assertEquals("rename z 'Zoe'", gateway.calls.last())
        rule.onNodeWithText("Zoe").assertExists()
        rule.assertFocusedText("Zoe")
    }

    @Test
    fun aPersonIsMergedIntoAnotherOneAfterAConfirmation() {
        show()
        // Zed -> options -> Merge into another person -> Ava (alphabetical) -> confirm.
        rule.press("menu down*4 center")
        rule.assertFocusedText("Ava")

        rule.press("center")
        rule.onNodeWithText("All photos of Zed move to Ava and Zed is removed. This cannot be undone.").assertExists()
        rule.assertFocusedText("Cancel")

        rule.press("down center")

        assertEquals("merge z into a", gateway.calls.last())
        assertGone("Zed")
        assertGone("Merge")
        rule.assertFocusedText("Mia")
    }

    @Test
    fun backInsideTheMergePanelsStepsBackOneAtATime() {
        show()
        rule.press("menu down*4 center")
        rule.assertFocusedText("Ava")
        rule.press("center")
        rule.assertFocusedText("Cancel")

        rule.back()
        rule.assertFocusedText("Ava")

        rule.back()
        rule.assertFocusedText("Change name")

        rule.back()
        assertGone("Change name")
        rule.assertFocusedText("Zed")
    }
}
