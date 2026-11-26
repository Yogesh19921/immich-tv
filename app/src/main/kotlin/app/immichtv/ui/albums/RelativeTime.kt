package app.immichtv.ui.albums

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

/** How long ago something happened, in the coarse steps a comment list shows. */
sealed interface RelativeAge {
    /** Less than a minute ago, or slightly in the future because the server's clock runs ahead. */
    data object Now : RelativeAge
    data class Minutes(val count: Int) : RelativeAge
    data class Hours(val count: Int) : RelativeAge
    data class Days(val count: Int) : RelativeAge

    /** A week or more ago: shown as the date it happened on. */
    data class Date(val date: LocalDate) : RelativeAge
}

object RelativeTime {
    private const val MINUTE = 60L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR
    private const val WEEK = 7 * DAY

    /** The step that describes how long before [now] [time] was; both are wall-clock times of the same time zone. */
    fun age(time: LocalDateTime, now: LocalDateTime): RelativeAge {
        val seconds = Duration.between(time, now).seconds
        return when {
            seconds < MINUTE -> RelativeAge.Now
            seconds < HOUR -> RelativeAge.Minutes((seconds / MINUTE).toInt())
            seconds < DAY -> RelativeAge.Hours((seconds / HOUR).toInt())
            seconds < WEEK -> RelativeAge.Days((seconds / DAY).toInt())
            else -> RelativeAge.Date(time.toLocalDate())
        }
    }
}
