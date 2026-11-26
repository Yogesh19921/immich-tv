package app.immichtv.ui.albums

import android.icu.text.RelativeDateTimeFormatter
import android.icu.text.RelativeDateTimeFormatter.AbsoluteUnit
import android.icu.text.RelativeDateTimeFormatter.Direction
import android.icu.text.RelativeDateTimeFormatter.RelativeUnit
import app.immichtv.ui.common.Formatters
import java.util.Locale

/**
 * The age in the device's language: "2 hours ago", "now", or the date for anything a week old. Uses ICU
 * (`android.icu`, available from API 24) so every language and plural rule of the device is covered.
 */
fun RelativeAge.text(locale: Locale = Locale.getDefault()): String {
    val formatter = RelativeDateTimeFormatter.getInstance(locale)
    return when (this) {
        RelativeAge.Now -> formatter.format(Direction.THIS, AbsoluteUnit.NOW)
        is RelativeAge.Minutes -> formatter.format(count.toDouble(), Direction.LAST, RelativeUnit.MINUTES)
        is RelativeAge.Hours -> formatter.format(count.toDouble(), Direction.LAST, RelativeUnit.HOURS)
        is RelativeAge.Days -> formatter.format(count.toDouble(), Direction.LAST, RelativeUnit.DAYS)
        is RelativeAge.Date -> Formatters.date(date).orEmpty()
    }
}
