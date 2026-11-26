package app.immichtv.ui.people

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class BirthdayPickerStateTest {
    private val today = LocalDate.of(2026, 11, 25)

    private fun picker(year: Int, month: Int, day: Int) = BirthdayPickerState.of(LocalDate.of(year, month, day), today)

    @Test
    fun withoutABirthdayItStartsThirtyYearsAgo() {
        assertEquals(LocalDate.of(1996, 11, 25), BirthdayPickerState.of(null, today).date)
    }

    @Test
    fun aBirthdayInTheFutureOrBeforeTheFirstYearIsMovedIntoRange() {
        assertEquals(today, BirthdayPickerState.of(LocalDate.of(2030, 1, 1), today).date)
        assertEquals(LocalDate.of(1900, 1, 1), BirthdayPickerState.of(LocalDate.of(1850, 5, 5), today).date)
        assertEquals(LocalDate.of(1990, 5, 17), BirthdayPickerState.of(LocalDate.of(1990, 5, 17), today).date)
    }

    @Test
    fun steppingTheYearOfALeapDayLandsOnTheLastDayOfFebruary() {
        assertEquals(LocalDate.of(2019, 2, 28), picker(2020, 2, 29).step(DateField.YEAR, -1).date)
        assertEquals(LocalDate.of(2016, 2, 29), picker(2020, 2, 29).step(DateField.YEAR, -4).date)
        assertEquals(LocalDate.of(2020, 2, 28), picker(2019, 2, 28).step(DateField.YEAR, 1).date)
    }

    @Test
    fun theDayWrapsAtTheEndOfTheMonthWhichDependsOnLeapYears() {
        assertEquals(LocalDate.of(2023, 2, 1), picker(2023, 2, 28).step(DateField.DAY, 1).date)
        assertEquals(LocalDate.of(2024, 2, 29), picker(2024, 2, 28).step(DateField.DAY, 1).date)
        assertEquals(LocalDate.of(2024, 2, 1), picker(2024, 2, 29).step(DateField.DAY, 1).date)
        assertEquals(LocalDate.of(2023, 3, 31), picker(2023, 3, 1).step(DateField.DAY, -1).date)
        assertEquals(LocalDate.of(2023, 4, 1), picker(2023, 4, 30).step(DateField.DAY, 1).date)
    }

    @Test
    fun steppingTheMonthClampsTheDayToTheNewMonth() {
        assertEquals(LocalDate.of(2023, 2, 28), picker(2023, 1, 31).step(DateField.MONTH, 1).date)
        assertEquals(LocalDate.of(2024, 2, 29), picker(2024, 1, 31).step(DateField.MONTH, 1).date)
        assertEquals(LocalDate.of(2023, 4, 30), picker(2023, 3, 31).step(DateField.MONTH, 1).date)
        assertEquals(LocalDate.of(2023, 2, 28), picker(2023, 3, 31).step(DateField.MONTH, -1).date)
    }

    @Test
    fun theMonthWrapsAroundTheYear() {
        assertEquals(LocalDate.of(2023, 1, 15), picker(2023, 12, 15).step(DateField.MONTH, 1).date)
        assertEquals(LocalDate.of(2023, 12, 15), picker(2023, 1, 15).step(DateField.MONTH, -1).date)
    }

    @Test
    fun stepsLargerThanOneWrapAroundAsWell() {
        assertEquals(LocalDate.of(2023, 5, 15), picker(2023, 12, 15).step(DateField.MONTH, 5).date)
        assertEquals(LocalDate.of(2023, 1, 10), picker(2023, 1, 20).step(DateField.DAY, -10).date)
        assertEquals(LocalDate.of(1990, 1, 20), picker(2000, 1, 20).step(DateField.YEAR, -10).date)
    }

    @Test
    fun nothingAfterTodayCanBePicked() {
        // In the current year the months stop at November and in November the days stop at the 25th.
        assertEquals(LocalDate.of(2026, 11, 1), picker(2026, 11, 25).step(DateField.DAY, 1).date)
        assertEquals(LocalDate.of(2026, 1, 25), picker(2026, 11, 25).step(DateField.MONTH, 1).date)
        assertEquals(today, picker(2026, 11, 25).step(DateField.YEAR, 1).date)
        // Going to this year from an earlier one pulls the month and day back to today.
        assertEquals(today, picker(2025, 12, 31).step(DateField.YEAR, 1).date)
        assertEquals(LocalDate.of(2026, 3, 31), picker(2025, 3, 31).step(DateField.YEAR, 1).date)
    }

    @Test
    fun theYearStopsAtItsLimitsInsteadOfWrapping() {
        assertEquals(2026, picker(2000, 6, 1).step(DateField.YEAR, 1000).year)
        assertEquals(1900, picker(2000, 6, 1).step(DateField.YEAR, -1000).year)
        assertNull(picker(2026, 1, 1).valueAt(DateField.YEAR, 1))
        assertNull(picker(1900, 1, 1).valueAt(DateField.YEAR, -1))
        assertEquals(2025, picker(2026, 1, 1).valueAt(DateField.YEAR, -1))
    }

    @Test
    fun eachColumnOffersOnlyTheValuesThatKeepTheDateValid() {
        assertEquals(1..29, picker(2024, 2, 1).range(DateField.DAY))
        assertEquals(1..28, picker(2023, 2, 1).range(DateField.DAY))
        assertEquals(1..25, picker(2026, 11, 1).range(DateField.DAY))
        assertEquals(1..30, picker(2026, 9, 1).range(DateField.DAY))
        assertEquals(1..11, picker(2026, 1, 1).range(DateField.MONTH))
        assertEquals(1..12, picker(2025, 1, 1).range(DateField.MONTH))
        assertEquals(1900..2026, picker(2025, 1, 1).range(DateField.YEAR))
    }

    @Test
    fun theValuesAboveAndBelowWrapForDayAndMonth() {
        assertEquals(1, picker(2023, 1, 31).valueAt(DateField.DAY, 1))
        assertEquals(30, picker(2023, 4, 1).valueAt(DateField.DAY, -1))
        assertEquals(1, picker(2023, 12, 1).valueAt(DateField.MONTH, 1))
        assertEquals(12, picker(2023, 1, 1).valueAt(DateField.MONTH, -1))
        assertEquals(11, picker(2026, 1, 1).valueAt(DateField.MONTH, -1))
    }

    @Test
    fun ageCountsWholeYears() {
        assertEquals(36, ageInYears(LocalDate.of(1990, 11, 25), today))
        assertEquals(35, ageInYears(LocalDate.of(1990, 11, 26), today))
        assertEquals(0, ageInYears(LocalDate.of(2026, 1, 3), today))
    }

    @Test
    fun aLeapDayBirthdayCountsFromMarchFirstInCommonYears() {
        assertEquals(0, ageInYears(LocalDate.of(2000, 2, 29), LocalDate.of(2001, 2, 28)))
        assertEquals(1, ageInYears(LocalDate.of(2000, 2, 29), LocalDate.of(2001, 3, 1)))
        assertEquals(4, ageInYears(LocalDate.of(2000, 2, 29), LocalDate.of(2004, 2, 29)))
    }

    @Test
    fun noAgeWithoutABirthdayOrForOneInTheFuture() {
        assertNull(ageInYears(null, today))
        assertNull(ageInYears(LocalDate.of(2027, 1, 1), today))
    }
}
