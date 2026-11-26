package app.immichtv.ui.locked

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinEntryTest {

    private fun entryOf(digits: String) = digits.fold(PinEntry()) { entry, digit -> entry.append(digit) }

    @Test
    fun digitsAreAppendedInOrderAndDeletedFromTheEnd() {
        val entry = entryOf("123")

        assertEquals("123", entry.digits)
        assertEquals("12", entry.backspace().digits)
        assertEquals("", entryOf("1").backspace().backspace().digits)
    }

    @Test
    fun aFullEntryTakesNoMoreDigits() {
        val full = entryOf("123456")

        assertTrue(full.isFull)
        assertEquals("123456", full.append('7').digits)
        assertEquals("12345", full.backspace().digits)
        assertFalse(full.backspace().isFull)
    }

    @Test
    fun anythingButDigitsIsIgnored() {
        assertEquals("1", entryOf("1").append('x').append(' ').append('٣').digits)
    }

    @Test
    fun aPinNeedsAtLeastFourDigitsToBeTried() {
        assertFalse(entryOf("123").canSubmit)
        assertTrue(entryOf("1234").canSubmit)
        assertTrue(entryOf("12345").canSubmit)
    }

    @Test
    fun entriesAreEqualByTheirDigitsAndNeverPrintThem() {
        assertEquals(entryOf("1234"), entryOf("1234"))
        assertEquals(entryOf("1234").hashCode(), entryOf("1234").hashCode())
        assertFalse(entryOf("1234").toString().contains("1234"))
    }
}
