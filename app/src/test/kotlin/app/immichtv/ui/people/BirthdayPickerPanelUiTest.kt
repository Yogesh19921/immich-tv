package app.immichtv.ui.people

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.immichtv.ui.theme.ImmichTvTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** The birthday picker with the D-pad: which keys change which column, where Left and Right go, what saves. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class BirthdayPickerPanelUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2026, 11, 25)
    private val saved = mutableListOf<LocalDate>()
    private var cleared = 0

    private fun show(initial: LocalDate?) {
        rule.leaveTouchMode()
        rule.setContent {
            ImmichTvTheme {
                BirthdayPickerPanel(initial = initial, onSave = { saved += it }, onClear = { cleared++ }, today = today)
            }
        }
        rule.settle()
    }

    @Test
    fun upAndDownChangeTheFocusedColumnAndSelectSavesTheDate() {
        show(LocalDate.of(1990, 5, 17))

        rule.press("down down center")
        assertEquals(LocalDate.of(1990, 5, 19), saved.last())

        rule.press("up*5 center")
        assertEquals(LocalDate.of(1990, 5, 14), saved.last())
    }

    @Test
    fun leftAndRightMoveBetweenTheColumns() {
        show(LocalDate.of(1990, 5, 17))

        rule.press("right down*2 center")
        assertEquals(LocalDate.of(1990, 7, 17), saved.last())

        rule.press("right up center")
        assertEquals(LocalDate.of(1989, 7, 17), saved.last())

        rule.press("left left down center")
        assertEquals(LocalDate.of(1989, 7, 18), saved.last())
    }

    @Test
    fun theDayIsPulledIntoTheNewMonth() {
        show(LocalDate.of(1990, 1, 31))

        rule.press("right down center")

        assertEquals(LocalDate.of(1990, 2, 28), saved.last())
    }

    @Test
    fun aLeapDayBecomesTheLastOfFebruaryInACommonYear() {
        show(LocalDate.of(2024, 2, 29))

        rule.press("right right up center")

        assertEquals(LocalDate.of(2023, 2, 28), saved.last())
    }

    @Test
    fun theYearCannotPassTodayAndTheMonthAndDayStayInRange() {
        show(today)

        rule.press("right right down*3 center")
        assertEquals(today, saved.last())

        rule.press("left down center")
        assertEquals("the months stop at November and wrap to January", LocalDate.of(2026, 1, 25), saved.last())
    }

    @Test
    fun theSaveButtonIsRightOfTheYearAndSavesToo() {
        show(LocalDate.of(1990, 5, 17))

        rule.press("right right right center")

        assertEquals(listOf(LocalDate.of(1990, 5, 17)), saved)
    }

    @Test
    fun theRemoveButtonIsBelowSaveAndOnlyOffersItselfWithABirthday() {
        show(LocalDate.of(1990, 5, 17))

        rule.press("right*3 down center")

        assertEquals(1, cleared)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun withoutABirthdayThereIsNothingToRemove() {
        show(null)

        rule.press("right*3 down center")

        // Down from Save has nowhere to go, so OK saves the date the picker started with.
        assertEquals(0, cleared)
        assertEquals(listOf(today.minusYears(30)), saved)
    }
}
