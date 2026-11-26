package app.immichtv.ui.common

import app.immichtv.core.data.AssetItem
import app.immichtv.core.media.ImageSize
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.components.TileUi
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

object Formatters {
    // DateTimeFormatter.ofLocalizedDate is expensive (resource bundle lookups) and the grid formats a date on every
    // D-pad press, so formatters are kept per locale.
    private class LocalizedFormatters(val locale: Locale) {
        val date: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        val dateTime: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale)
    }

    @Volatile
    private var cached: LocalizedFormatters? = null

    private fun formatters(): LocalizedFormatters {
        val locale = Locale.getDefault()
        return cached?.takeIf { it.locale == locale } ?: LocalizedFormatters(locale).also { cached = it }
    }

    /** `0:13`, `4:05` or `1:02:03`. */
    fun duration(ms: Long?): String? {
        if (ms == null || ms <= 0) return null
        val total = (ms + 500) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    fun date(date: LocalDate?): String? = date?.format(formatters().date)

    fun date(dateTime: LocalDateTime?): String? = date(dateTime?.toLocalDate())

    fun dateTime(dateTime: LocalDateTime?): String? = dateTime?.format(formatters().dateTime)

    fun monthShort(month: Int): String =
        Month.of(month).getDisplayName(TextStyle.SHORT, Locale.getDefault()).uppercase(Locale.getDefault())

    fun monthYear(date: LocalDate): String =
        date.format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault()))

    fun fileSize(bytes: Long?): String? {
        if (bytes == null || bytes <= 0) return null
        val units = arrayOf("B", "KB", "MB", "GB")
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return if (unit == 0) "$bytes B" else "%.1f %s".format(value, units[unit])
    }
}

fun AssetItem.toTile(media: MediaUrls, size: ImageSize = ImageSize.THUMBNAIL): TileUi = TileUi(
    id = id,
    imageUrl = media.thumbnail(id, size),
    thumbHash = thumbHash,
    isVideo = isVideo,
    durationText = Formatters.duration(durationMs),
    isFavorite = isFavorite,
)
