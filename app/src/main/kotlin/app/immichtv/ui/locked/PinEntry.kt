package app.immichtv.ui.locked

import androidx.compose.runtime.Immutable

/**
 * The digits typed on the PIN pad so far. The apps use 6-digit PIN codes; the server accepts 4 to 6, so an existing
 * shorter PIN can still be entered and confirmed with the check key.
 */
@Immutable
class PinEntry private constructor(val digits: String) {
    constructor() : this("")

    /** How many digits were typed. */
    val length: Int get() = digits.length

    /** All [PIN_LENGTH] digits are in: nothing more can be added. */
    val isFull: Boolean get() = digits.length >= PIN_LENGTH

    /** Enough digits to be a PIN code at all. */
    val canSubmit: Boolean get() = digits.length >= MIN_PIN_LENGTH

    /** Adds [digit] unless the entry is full; anything but `0`..`9` is ignored. */
    fun append(digit: Char): PinEntry = if (digit in '0'..'9' && !isFull) PinEntry(digits + digit) else this

    fun backspace(): PinEntry = if (digits.isEmpty()) this else PinEntry(digits.dropLast(1))

    override fun equals(other: Any?): Boolean = other is PinEntry && other.digits == digits

    override fun hashCode(): Int = digits.hashCode()

    // The digits are a secret: keep them out of logs.
    override fun toString(): String = "PinEntry($length digits)"

    companion object {
        const val PIN_LENGTH = 6
        const val MIN_PIN_LENGTH = 4
    }
}
