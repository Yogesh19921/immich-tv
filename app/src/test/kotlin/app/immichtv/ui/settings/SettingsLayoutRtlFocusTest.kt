package app.immichtv.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import app.immichtv.R
import app.immichtv.ui.theme.ImmichTvTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The same screen in a right-to-left language: the categories are on the right, so Right leads back to them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "ar-rEG-w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@OptIn(ExperimentalTestApi::class)
class SettingsLayoutRtlFocusTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val fixture = SettingsFixture()

    private fun setUp() {
        val vm = fixture.viewModel()
        rule.setContent { ImmichTvTheme { SettingsLayout(vm) } }
        rule.waitForIdle()
    }

    private fun press(key: Key, times: Int = 1) = repeat(times) {
        rule.onRoot().performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    private fun texts(node: SemanticsNode): List<String> =
        (node.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()) + node.children.flatMap { texts(it) }

    private fun focusedTexts(): List<String> = texts(rule.onNode(isFocused()).fetchSemanticsNode())

    private fun string(id: Int) = rule.activity.getString(id)

    @Test
    fun theCategoriesAreOnTheRightAndLeftEntersThePane() {
        setUp()
        assertTrue(rule.activity.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL)
        rule.onNodeWithText(string(R.string.settings_category_account)).assertIsFocused()

        press(Key.DirectionRight) // away from the pane: nothing happens
        rule.onNodeWithText(string(R.string.settings_category_account)).assertIsFocused()

        press(Key.DirectionLeft)
        assertTrue(focusedTexts().toString(), focusedTexts().contains("Jane Doe"))

        press(Key.DirectionLeft) // nothing on the far side of the pane either
        assertTrue(focusedTexts().toString(), focusedTexts().contains("Jane Doe"))

        press(Key.DirectionRight)
        rule.onNodeWithText(string(R.string.settings_category_account)).assertIsFocused()
    }

    @Test
    fun aStepperGrowsTowardsTheFarSideAndLeavesTowardsTheCategories() {
        setUp()
        press(Key.DirectionDown) // Photos
        press(Key.DirectionLeft) // into the pane
        assertTrue(focusedTexts().toString(), focusedTexts().contains(string(R.string.settings_grid_columns)))

        press(Key.DirectionLeft)
        assertEquals(9, fixture.appSettings.gridColumns.value)
        press(Key.DirectionRight, 2)
        assertEquals(7, fixture.appSettings.gridColumns.value)
        press(Key.DirectionRight, 2)
        assertEquals(5, fixture.appSettings.gridColumns.value)

        press(Key.DirectionRight)
        rule.onNodeWithText(string(R.string.settings_category_photos)).assertIsFocused()
    }
}
