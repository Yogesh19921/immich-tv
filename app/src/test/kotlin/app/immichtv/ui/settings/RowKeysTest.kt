package app.immichtv.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class RowKeysTest {

    private fun text(s: String) = plain(s)

    private val toggle = SettingsRow.Toggle(RowId.FULL_QUALITY, text("t"), checked = false)
    private val info = SettingsRow.Info(RowId.ACCOUNT_EMAIL, text("i"), text("v"))
    private val action = SettingsRow.Action(RowId.SIGN_OUT, text("a"))

    private fun stepper(canDecrease: Boolean, canIncrease: Boolean) =
        SettingsRow.Stepper(RowId.GRID_COLUMNS, text("s"), text("8"), canDecrease, canIncrease)

    private fun choice(selected: Int) =
        SettingsRow.Choice(RowId.SLIDESHOW_TRANSITION, text("c"), listOf(text("a"), text("b"), text("c")), selected)

    @Test
    fun rowsWithoutAValueHandBackToTheCategoriesOnLeftAndIgnoreRight() {
        for (row in listOf(toggle, info, action)) {
            assertEquals(RowKeyOutcome.LeaveToCategories, row.onHorizontalKey(-1, isRepeat = false))
            assertEquals(RowKeyOutcome.Consume, row.onHorizontalKey(+1, isRepeat = false))
        }
    }

    @Test
    fun aHeldLeftOnAPlainRowStillLeavesOnItsFirstEvent() {
        assertEquals(RowKeyOutcome.LeaveToCategories, toggle.onHorizontalKey(-1, isRepeat = false))
    }

    @Test
    fun aStepperChangesWhileItCanAndLeavesOnlyOnAFreshPressAtItsLowEnd() {
        val middle = stepper(canDecrease = true, canIncrease = true)
        assertEquals(RowKeyOutcome.Adjust(-1), middle.onHorizontalKey(-1, isRepeat = false))
        assertEquals(RowKeyOutcome.Adjust(+1), middle.onHorizontalKey(+1, isRepeat = true))

        val atMin = stepper(canDecrease = false, canIncrease = true)
        assertEquals(RowKeyOutcome.LeaveToCategories, atMin.onHorizontalKey(-1, isRepeat = false))
        assertEquals("holding Left must not run out of the pane", RowKeyOutcome.Consume, atMin.onHorizontalKey(-1, isRepeat = true))

        val atMax = stepper(canDecrease = true, canIncrease = false)
        assertEquals(RowKeyOutcome.Consume, atMax.onHorizontalKey(+1, isRepeat = false))
        assertEquals(RowKeyOutcome.Adjust(-1), atMax.onHorizontalKey(-1, isRepeat = false))
    }

    @Test
    fun aChoiceStepsThroughItsOptionsWithoutWrappingAndLeavesFromTheFirstOne() {
        assertEquals(RowKeyOutcome.Adjust(+1), choice(0).onHorizontalKey(+1, isRepeat = false))
        assertEquals(RowKeyOutcome.Adjust(-1), choice(1).onHorizontalKey(-1, isRepeat = false))
        assertEquals(RowKeyOutcome.Adjust(+1), choice(1).onHorizontalKey(+1, isRepeat = false))

        assertEquals(RowKeyOutcome.LeaveToCategories, choice(0).onHorizontalKey(-1, isRepeat = false))
        assertEquals(RowKeyOutcome.Consume, choice(0).onHorizontalKey(-1, isRepeat = true))
        assertEquals(RowKeyOutcome.Consume, choice(2).onHorizontalKey(+1, isRepeat = false))
    }
}
