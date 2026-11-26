package app.immichtv.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class ImmichDatesTest {

    @Test
    fun parsesTheFormatsImmichSends() {
        val expected = LocalDateTime.of(2025, 4, 30, 0, 13, 5)
        assertEquals(expected, ImmichDates.parseLenient("2025-04-30T00:13:05"))
        assertEquals(expected, ImmichDates.parseLenient("2025-04-30T00:13:05Z"))
        assertEquals(expected, ImmichDates.parseLenient("2025-04-30T00:13:05+02:00"))
        assertEquals(expected.withNano(123_000_000), ImmichDates.parseLenient("2025-04-30T00:13:05.123Z"))
        assertNull(ImmichDates.parseLenient("not a date"))
        assertNull(ImmichDates.parseLenient(null))
    }

    @Test
    fun appliesTheUtcOffsetOfTheLocationWherePhotoWasTaken() {
        // 23:30 UTC at UTC+2 is 01:30 the next day for the photographer; fractional offsets work too.
        assertEquals(LocalDateTime.of(2025, 5, 1, 1, 30, 0), ImmichDates.localFromUtc("2025-04-30T23:30:00", 2.0))
        assertEquals(LocalDateTime.of(2025, 4, 30, 5, 0, 0), ImmichDates.localFromUtc("2025-04-30T23:30:00", -18.5))
        assertEquals(LocalDateTime.of(2025, 5, 1, 5, 15, 0), ImmichDates.localFromUtc("2025-04-30T23:30:00", 5.75))
    }
}
