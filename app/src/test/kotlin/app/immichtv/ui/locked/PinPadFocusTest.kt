package app.immichtv.ui.locked

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import app.immichtv.ui.albums.assertFocusedDescription
import app.immichtv.ui.albums.assertFocusedText
import app.immichtv.ui.albums.leaveTouchMode
import app.immichtv.ui.albums.press
import app.immichtv.ui.albums.settle
import app.immichtv.ui.theme.ImmichTvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class PinPadFocusTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val digits = mutableListOf<Char>()
    private var backspaces = 0
    private var confirms = 0

    private fun show(error: String? = null, busy: Boolean = false) {
        rule.leaveTouchMode()
        rule.setContent {
            ImmichTvTheme {
                PinPad(
                    title = "Enter your PIN code",
                    subtitle = "Enter your PIN code to access the locked folder",
                    length = digits.size,
                    error = error,
                    busy = busy,
                    canConfirm = true,
                    onDigit = { digits += it },
                    onBackspace = { backspaces++ },
                    onConfirm = { confirms++ },
                )
            }
        }
        rule.settle()
    }

    private fun typeKey(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        rule.settle()
    }

    @Test
    fun opensOnTheFiveAndTheDpadWalksTheWholeKeypad() {
        show()
        rule.assertFocusedText("5")

        rule.press("up")
        rule.assertFocusedText("2")
        rule.press("left")
        rule.assertFocusedText("1")
        rule.press("down*3")
        rule.assertFocusedDescription("Delete")
        rule.press("right")
        rule.assertFocusedText("0")
        rule.press("right")
        rule.assertFocusedDescription("Confirm")
        rule.press("up*3")
        rule.assertFocusedText("3")
        rule.press("up right")
        rule.assertFocusedText("3")
    }

    @Test
    fun selectTypesTheDigitOnTheFocusedKey() {
        show()

        // 5, 6 to its right, 9 below that, then 0 (left to 8, down to 0).
        rule.press("center right center down center left down center")

        assertEquals(listOf('5', '6', '9', '0'), digits)
    }

    @Test
    fun theDeleteAndCheckKeysCallBack() {
        show()

        rule.press("down*2 left center")
        rule.assertFocusedDescription("Delete")
        rule.press("right*2 center")

        assertEquals(1, backspaces)
        assertEquals(1, confirms)
        assertEquals(emptyList<Char>(), digits)
    }

    @Test
    fun theNumberKeysOfARemoteOrKeyboardTypeAndBackspaceDeletes() {
        show()

        typeKey(Key.Seven)
        typeKey(Key.NumPad3)
        typeKey(Key.Zero)
        typeKey(Key.Backspace)
        typeKey(Key.A)

        assertEquals(listOf('7', '3', '0'), digits)
        assertEquals(1, backspaces)
        rule.assertFocusedText("5")
    }

    @Test
    fun anErrorShowsUnderTheDotsInsteadOfTheKeysMoving() {
        show(error = "Wrong PIN code")

        rule.onNodeWithText("Wrong PIN code").assertExists()
        rule.assertFocusedText("5")
    }
}
