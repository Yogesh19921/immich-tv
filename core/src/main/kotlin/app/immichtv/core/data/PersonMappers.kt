package app.immichtv.core.data

import app.immichtv.core.api.generated.PersonResponseDto
import java.time.LocalDate

/** The mapping every list of people in the app goes through (repository reads and action results alike). */
internal fun PersonResponseDto.toPersonItem() = PersonItem(
    id = id,
    name = name,
    isFavorite = isFavorite == true,
    isHidden = isHidden,
    birthDate = parseBirthDate(birthDate),
)

/** Parses the server's `yyyy-MM-dd` birth date; older servers appended a time, which is ignored. */
internal fun parseBirthDate(value: String?): LocalDate? {
    if (value.isNullOrBlank()) return null
    return runCatching { LocalDate.parse(value.take(DATE_LENGTH)) }.getOrNull()
}

private const val DATE_LENGTH = 10
