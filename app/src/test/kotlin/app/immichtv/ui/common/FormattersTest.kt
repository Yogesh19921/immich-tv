package app.immichtv.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class FormattersTest {

    @Test
    fun durationsReadLikeAPlayer() {
        assertEquals("0:13", Formatters.duration(13_000))
        assertEquals("4:05", Formatters.duration(245_000))
        assertEquals("1:02:03", Formatters.duration(3_723_000))
        // Rounded to the nearest second.
        assertEquals("0:02", Formatters.duration(1_600))
    }

    @Test
    fun noDurationForNothingOrNonsense() {
        assertNull(Formatters.duration(null))
        assertNull(Formatters.duration(0))
        assertNull(Formatters.duration(-5))
    }

    @Test
    fun fileSizesUseBinaryUnits() {
        assertEquals("512 B", Formatters.fileSize(512))
        assertEquals("1.0 KB", Formatters.fileSize(1024))
        assertEquals("3.2 MB", Formatters.fileSize(3_316_953))
        assertEquals("1.5 GB", Formatters.fileSize(1_610_612_736))
        assertNull(Formatters.fileSize(0))
        assertNull(Formatters.fileSize(null))
    }

    @Test
    fun dateFormattingFollowsTheCurrentLocaleEvenAfterItChanges() {
        val saved = Locale.getDefault()
        try {
            val day = LocalDate.of(2025, 4, 6)
            Locale.setDefault(Locale.US)
            val us = Formatters.date(day)
            Locale.setDefault(Locale.GERMANY)
            val de = Formatters.date(day)

            assertEquals("Apr 6, 2025", us)
            assertEquals("06.04.2025", de)
        } finally {
            Locale.setDefault(saved)
        }
    }
}
