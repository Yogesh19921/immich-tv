package app.immichtv.ui.settings

import app.immichtv.R
import app.immichtv.slideshow.SlideshowSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntervalStepsTest {

    @Test
    fun theLadderCoversTheWholeRangeInIncreasingOrder() {
        val ladder = IntervalSteps.ladder

        assertEquals(SlideshowSettings.MIN_INTERVAL_SECONDS, ladder.first())
        assertEquals(SlideshowSettings.MAX_INTERVAL_SECONDS, ladder.last())
        assertEquals(ladder.sorted().distinct(), ladder)
        assertTrue("the default is a stop", SlideshowSettings.DEFAULT_INTERVAL_SECONDS in ladder)
    }

    @Test
    fun stepsAreFineForShortIntervalsAndCoarseForLongOnes() {
        assertEquals(9, IntervalSteps.step(8, +1))
        assertEquals(15, IntervalSteps.step(10, +1))
        assertEquals(60, IntervalSteps.step(55, +1))
        assertEquals(90, IntervalSteps.step(60, +1))
        assertEquals(300, IntervalSteps.step(270, +1))

        assertEquals(8, IntervalSteps.step(9, -1))
        assertEquals(10, IntervalSteps.step(15, -1))
        assertEquals(60, IntervalSteps.step(90, -1))
        assertEquals(2, IntervalSteps.step(3, -1))
    }

    @Test
    fun theEndsStay() {
        assertEquals(SlideshowSettings.MAX_INTERVAL_SECONDS, IntervalSteps.step(SlideshowSettings.MAX_INTERVAL_SECONDS, +1))
        assertEquals(SlideshowSettings.MIN_INTERVAL_SECONDS, IntervalSteps.step(SlideshowSettings.MIN_INTERVAL_SECONDS, -1))
        assertFalse(IntervalSteps.canDecrease(SlideshowSettings.MIN_INTERVAL_SECONDS))
        assertTrue(IntervalSteps.canIncrease(SlideshowSettings.MIN_INTERVAL_SECONDS))
        assertFalse(IntervalSteps.canIncrease(SlideshowSettings.MAX_INTERVAL_SECONDS))
        assertTrue(IntervalSteps.canDecrease(SlideshowSettings.MAX_INTERVAL_SECONDS))
    }

    @Test
    fun aValueBetweenStopsMovesToTheNextStopInTheDirectionPressed() {
        assertEquals(15, IntervalSteps.step(13, +1))
        assertEquals(10, IntervalSteps.step(13, -1))
        assertEquals(120, IntervalSteps.step(100, +1))
        assertEquals(90, IntervalSteps.step(100, -1))
    }

    @Test
    fun aValueOutsideTheRangeIsBroughtBackBeforeStepping() {
        assertEquals(3, IntervalSteps.step(0, +1))
        assertEquals(2, IntervalSteps.step(-4, -1))
        assertEquals(270, IntervalSteps.step(5_000, -1))
        assertEquals(300, IntervalSteps.step(5_000, +1))
    }

    @Test
    fun secondsAreShownAsSecondsAndLongTimesAsMinutes() {
        assertEquals(SettingsText.Res(R.string.settings_interval_seconds, listOf(8)), IntervalSteps.format(8))
        assertEquals(SettingsText.Res(R.string.settings_interval_seconds, listOf(45)), IntervalSteps.format(45))
        assertEquals(SettingsText.Res(R.string.settings_interval_minutes, listOf(2)), IntervalSteps.format(120))
        assertEquals(SettingsText.Res(R.string.settings_interval_min_sec, listOf(1, 30)), IntervalSteps.format(90))
        assertEquals(SettingsText.Res(R.string.settings_interval_minutes, listOf(5)), IntervalSteps.format(300))
    }
}
