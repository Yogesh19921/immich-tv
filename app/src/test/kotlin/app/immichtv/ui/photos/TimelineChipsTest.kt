package app.immichtv.ui.photos

import app.immichtv.core.data.TimelineBucket
import org.junit.Assert.assertEquals
import org.junit.Test

class TimelineChipsTest {

    private fun buckets(vararg keys: String) = keys.map { TimelineBucket(it, 1) }

    @Test
    fun monthsOfTheSameYearAreGroupedInTheOrderTheyAreListed() {
        val chips = buildYearChips(buckets("2025-04-01", "2025-03-01", "2024-12-01", "2024-11-01", "2023-05-01"))

        assertEquals(listOf(2025, 2024, 2023), chips.map { it.year })
        assertEquals(listOf(4, 3), chips[0].months.map { it.month })
        assertEquals(listOf(12, 11), chips[1].months.map { it.month })
    }

    @Test
    fun aYearChipJumpsToItsFirstBucketAndEachMonthToItsOwn() {
        val chips = buildYearChips(buckets("2025-04-01", "2025-03-01", "2024-12-01"))

        assertEquals(0, chips[0].bucketIndex)
        assertEquals(listOf(0, 1), chips[0].months.map { it.bucketIndex })
        assertEquals(2, chips[1].bucketIndex)
    }

    @Test
    fun aYearThatReappearsLaterGetsItsOwnChip() {
        // Ascending timelines or odd data must not merge non-adjacent years.
        val chips = buildYearChips(buckets("2024-01-01", "2025-01-01", "2024-02-01"))

        assertEquals(listOf(2024, 2025, 2024), chips.map { it.year })
    }

    @Test
    fun keysThatAreNotDatesAreSkippedAndYearOnlyKeysCountAsJanuary() {
        val chips = buildYearChips(buckets("garbage", "2022", "2021-07-01"))

        assertEquals(listOf(2022, 2021), chips.map { it.year })
        assertEquals(1, chips[0].months.single().month)
        assertEquals(1, chips[0].bucketIndex)
    }

    @Test
    fun noBucketsNoChips() {
        assertEquals(emptyList<YearChip>(), buildYearChips(emptyList()))
    }
}
