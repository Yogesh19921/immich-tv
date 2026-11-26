package app.immichtv.ui.settings

import app.immichtv.R
import app.immichtv.slideshow.SlideshowSettings

/**
 * The values a "time per photo" stepper walks through: every second up to 10 s, then 5 s, then 30 s steps, so the
 * whole 2 s to 5 min range is reachable in a few dozen presses. A stored value that is not on the ladder (written by
 * hand, or by an older version) is stepped to the next ladder value in the direction of the press.
 */
internal object IntervalSteps {
    private val min = SlideshowSettings.MIN_INTERVAL_SECONDS
    private val max = SlideshowSettings.MAX_INTERVAL_SECONDS

    val ladder: List<Int> = ((2..10) + (15..60 step 5) + (90..max step 30) + min + max)
        .filter { it in min..max }
        .distinct()
        .sorted()

    fun canDecrease(seconds: Int): Boolean = seconds > min

    fun canIncrease(seconds: Int): Boolean = seconds < max

    /** The next value above (positive [direction]) or below (negative) [seconds], kept in range. */
    fun step(seconds: Int, direction: Int): Int {
        val current = seconds.coerceIn(min, max)
        return if (direction > 0) {
            ladder.firstOrNull { it > current } ?: max
        } else {
            ladder.lastOrNull { it < current } ?: min
        }
    }

    /** "8 s", "1 min 30 s", "5 min". */
    fun format(seconds: Int): SettingsText {
        val minutes = seconds / 60
        val rest = seconds % 60
        return when {
            minutes == 0 -> res(R.string.settings_interval_seconds, seconds)
            rest == 0 -> res(R.string.settings_interval_minutes, minutes)
            else -> res(R.string.settings_interval_min_sec, minutes, rest)
        }
    }
}
