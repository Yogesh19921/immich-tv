package app.immichtv.ui.albums

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class RelativeTimeTest {
    private val now = LocalDateTime.of(2026, 11, 25, 12, 0, 0)

    private fun age(secondsAgo: Long) = RelativeTime.age(now.minusSeconds(secondsAgo), now)

    @Test
    fun lessThanAMinuteIsNow() {
        assertEquals(RelativeAge.Now, age(0))
        assertEquals(RelativeAge.Now, age(59))
    }

    @Test
    fun aTimestampInTheFutureIsNowToo() {
        assertEquals(RelativeAge.Now, RelativeTime.age(now.plusMinutes(3), now))
    }

    @Test
    fun minutesCountDownToTheHour() {
        assertEquals(RelativeAge.Minutes(1), age(60))
        assertEquals(RelativeAge.Minutes(1), age(119))
        assertEquals(RelativeAge.Minutes(59), age(59 * 60 + 59))
    }

    @Test
    fun hoursRunUpToADay() {
        assertEquals(RelativeAge.Hours(1), age(3600))
        assertEquals(RelativeAge.Hours(2), age(2 * 3600 + 1799))
        assertEquals(RelativeAge.Hours(23), age(24 * 3600 - 1))
    }

    @Test
    fun daysRunUpToAWeek() {
        assertEquals(RelativeAge.Days(1), age(24 * 3600))
        assertEquals(RelativeAge.Days(6), age(7 * 24 * 3600 - 1))
    }

    @Test
    fun aWeekOrMoreIsShownAsTheDate() {
        assertEquals(RelativeAge.Date(LocalDate.of(2026, 11, 18)), age(7 * 24 * 3600))
        assertEquals(
            RelativeAge.Date(LocalDate.of(2025, 1, 2)),
            RelativeTime.age(LocalDateTime.of(2025, 1, 2, 23, 59), now),
        )
    }
}
