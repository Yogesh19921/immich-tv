package app.immichtv.ui.photos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.core.data.TimelineBucket
import app.immichtv.ui.common.Formatters
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors

data class MonthChip(val month: Int, val bucketIndex: Int)

/** One year of the timeline with the buckets (months) it contains, in the order the timeline lists them. */
data class YearChip(val year: Int, val bucketIndex: Int, val months: List<MonthChip>)

/** Groups month buckets (`2025-04-01`, ...) into year chips; the order of the buckets is preserved. */
fun buildYearChips(buckets: List<TimelineBucket>): List<YearChip> {
    val result = ArrayList<YearChip>()
    buckets.forEachIndexed { i, bucket ->
        val key = bucket.key
        val year = key.take(4).toIntOrNull() ?: return@forEachIndexed
        val month = key.getOrNull(5)?.let { key.substring(5, 7).toIntOrNull() } ?: 1
        val last = result.lastOrNull()
        if (last != null && last.year == year) {
            result[result.lastIndex] = last.copy(months = last.months + MonthChip(month, i))
        } else {
            result += YearChip(year, i, listOf(MonthChip(month, i)))
        }
    }
    return result
}

/**
 * The Amazon-Photos-style jump bar: years in a row, with the active year expanded into its months
 * (`2026 MAR FEB JAN 2025 2024 ...`). Selecting a chip jumps the grid to that period.
 */
@Composable
fun TimelineChips(
    chips: List<YearChip>,
    activeYear: Int?,
    activeMonth: Int?,
    onJump: (bucketIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth().height(36.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Dimens.ScreenPaddingHorizontal),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        chips.forEach { year ->
            item(key = "y${year.year}") {
                Chip(text = year.year.toString(), active = year.year == activeYear, big = true, onClick = { onJump(year.bucketIndex) })
            }
            if (year.year == activeYear) {
                items(year.months, key = { "m${year.year}-${it.month}" }) { month ->
                    Chip(
                        text = Formatters.monthShort(month.month),
                        active = month.month == activeMonth,
                        big = false,
                        onClick = { onJump(month.bucketIndex) },
                    )
                }
            }
        }
    }
}

@Composable
private fun Chip(text: String, active: Boolean, big: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .background(if (focused) Color.White.copy(alpha = 0.18f) else Color.Transparent, RoundedCornerShape(16.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = if (big) 16.sp else 14.sp,
            fontWeight = if (active || focused) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                focused -> Color.White
                active -> ImmichColors.Primary
                else -> ImmichColors.TextSecondary
            },
        )
    }
}
