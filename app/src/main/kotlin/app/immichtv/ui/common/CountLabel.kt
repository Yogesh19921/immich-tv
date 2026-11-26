package app.immichtv.ui.common

import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import java.text.NumberFormat

/**
 * "32,784 items": the translated Immich plural (which formats the number with a plain `%d`) with the
 * number re-rendered using the locale's digit grouping.
 */
@Composable
fun countLabel(@PluralsRes id: Int, count: Int, hasMore: Boolean = false): String {
    val text = pluralStringResource(id, count, count)
    val plain = count.toString()
    val grouped = NumberFormat.getInstance().format(count)
    val shown = if (hasMore) "$grouped+" else grouped
    return if (plain == shown) text else text.replaceFirst(plain, shown)
}
