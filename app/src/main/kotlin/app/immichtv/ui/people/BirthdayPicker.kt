package app.immichtv.ui.people

import java.time.LocalDate
import java.time.Period
import java.time.YearMonth

/** The three columns of the birthday picker. */
enum class DateField { DAY, MONTH, YEAR }

/**
 * The date shown by the D-pad birthday picker. Every column only offers values that keep the date between
 * [MIN_YEAR] and [maxDate] (the server refuses a birth date in the future), so no step can produce an invalid date:
 * the day always exists in the month (February has 28 or 29 days) and the month and day never pass [maxDate].
 * Day and month wrap around at their ends, the year stops at its limits.
 *
 * Changing a column clamps the columns after it: stepping the year of February 29 to a common year gives February 28.
 */
data class BirthdayPickerState(val year: Int, val month: Int, val day: Int, val maxDate: LocalDate) {

    /** The date the three columns show. */
    val date: LocalDate get() = LocalDate.of(year, month, day)

    /** The values [field] offers with the other columns as they are. */
    fun range(field: DateField): IntRange = when (field) {
        DateField.YEAR -> MIN_YEAR..maxDate.year
        DateField.MONTH -> 1..maxMonth(year)
        DateField.DAY -> 1..maxDay(year, month)
    }

    fun value(field: DateField): Int = when (field) {
        DateField.DAY -> day
        DateField.MONTH -> month
        DateField.YEAR -> year
    }

    /**
     * The value [offset] places from the current one in [field] (negative: above it in the column), or null where
     * the year column has no more values.
     */
    fun valueAt(field: DateField, offset: Int): Int? {
        val target = value(field) + offset
        val range = range(field)
        return when {
            field == DateField.YEAR -> target.takeIf { it in range }
            else -> wrap(target, range)
        }
    }

    /** The picker after [steps] places in [field]: positive moves to later values, negative to earlier ones. */
    fun step(field: DateField, steps: Int): BirthdayPickerState = when (field) {
        DateField.YEAR -> {
            val newYear = (year + steps).coerceIn(range(DateField.YEAR))
            val newMonth = month.coerceAtMost(maxMonth(newYear))
            copy(year = newYear, month = newMonth, day = day.coerceAtMost(maxDay(newYear, newMonth)))
        }
        DateField.MONTH -> {
            val newMonth = wrap(month + steps, 1..maxMonth(year))
            copy(month = newMonth, day = day.coerceAtMost(maxDay(year, newMonth)))
        }
        DateField.DAY -> copy(day = wrap(day + steps, 1..maxDay(year, month)))
    }

    private fun maxMonth(year: Int): Int = if (year == maxDate.year) maxDate.monthValue else MONTHS

    private fun maxDay(year: Int, month: Int): Int =
        if (year == maxDate.year && month == maxDate.monthValue) maxDate.dayOfMonth else YearMonth.of(year, month).lengthOfMonth()

    companion object {
        /** The earliest birth year the picker offers. */
        const val MIN_YEAR = 1900

        /** Where the picker starts for a person with no birth date: this many years before [maxDate]. */
        const val DEFAULT_AGE_YEARS = 30L

        private const val MONTHS = 12

        /** A picker showing [date], moved into the allowed range if needed; without a date it starts [DEFAULT_AGE_YEARS] ago. */
        fun of(date: LocalDate?, today: LocalDate): BirthdayPickerState {
            val start = date ?: today.minusYears(DEFAULT_AGE_YEARS)
            val clamped = when {
                start.isAfter(today) -> today
                start.year < MIN_YEAR -> LocalDate.of(MIN_YEAR, 1, 1)
                else -> start
            }
            return BirthdayPickerState(clamped.year, clamped.monthValue, clamped.dayOfMonth, today)
        }

        private fun wrap(value: Int, range: IntRange): Int = (value - range.first).mod(range.last - range.first + 1) + range.first
    }
}

/** Whole years between [birthDate] and [today]; null when there is no birth date or it lies in the future. */
fun ageInYears(birthDate: LocalDate?, today: LocalDate): Int? =
    birthDate?.takeIf { !it.isAfter(today) }?.let { Period.between(it, today).years }
