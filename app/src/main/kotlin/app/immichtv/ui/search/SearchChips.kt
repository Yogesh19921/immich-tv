package app.immichtv.ui.search

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.search.ArchiveScope
import app.immichtv.core.data.search.FilterKind
import app.immichtv.core.data.search.SearchFilters
import app.immichtv.core.data.search.SearchMediaType
import app.immichtv.core.data.search.SearchMode
import app.immichtv.ui.common.Formatters
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.theme.ImmichColors
import java.time.LocalDate

private val PillHeight = 32.dp

/**
 * A rounded label the remote can focus: the search modes, the recent searches and the "clear" actions. [selected] tints it
 * with the accent colour (the active mode, a filter that is set).
 */
@Composable
internal fun Pill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    maxWidth: Dp = 260.dp,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(PillHeight / 2)
    Box(
        modifier = modifier
            .height(PillHeight)
            .widthIn(max = maxWidth)
            .background(
                when {
                    focused -> Color.White.copy(alpha = 0.2f)
                    selected -> ImmichColors.Primary.copy(alpha = 0.2f)
                    else -> ImmichColors.Surface
                },
                shape,
            )
            .border(
                if (focused) 2.dp else 1.dp,
                when {
                    focused -> ImmichColors.FocusOutline
                    selected -> ImmichColors.Primary
                    else -> Color.White.copy(alpha = 0.14f)
                },
                shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            color = when {
                focused -> Color.White
                selected -> ImmichColors.Primary
                else -> ImmichColors.TextSecondary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The chip of one filter: its name while the filter is off, "Name: selection" and a clear button next to it while it is on.
 * [pillFocus] marks the pill, so focus can come back to it after its panel closed or the filter was cleared.
 */
@Composable
internal fun FilterChip(
    label: String,
    summary: String?,
    onClick: () -> Unit,
    onClear: () -> Unit,
    pillFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Pill(
            text = if (summary == null) label else "$label: $summary",
            onClick = onClick,
            selected = summary != null,
            maxWidth = 280.dp,
            modifier = Modifier.focusRequester(pillFocus),
        )
        if (summary != null) {
            ClearButton(onClick = {
                // The button disappears with the filter: hand focus to the pill first so it is not lost.
                runCatching { pillFocus.requestFocus() }
                onClear()
            })
        }
    }
}

@Composable
private fun ClearButton(onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(PillHeight)
            .background(if (focused) Color.White.copy(alpha = 0.2f) else ImmichColors.Primary.copy(alpha = 0.12f), CircleShape)
            .border(if (focused) 2.dp else 1.dp, if (focused) ImmichColors.FocusOutline else ImmichColors.Primary, CircleShape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            imageVector = AppIcons.Close,
            contentDescription = null,
            colorFilter = ColorFilter.tint(if (focused) Color.White else ImmichColors.Primary),
            modifier = Modifier.size(16.dp),
        )
    }
}

/** The name on a filter chip. */
@Composable
internal fun filterLabel(kind: FilterKind): String = stringResource(
    when (kind) {
        FilterKind.PEOPLE -> R.string.immich_people
        FilterKind.LOCATION -> R.string.immich_search_filter_location
        FilterKind.CAMERA -> R.string.immich_camera
        FilterKind.DATE -> R.string.immich_search_filter_date
        FilterKind.MEDIA_TYPE -> R.string.immich_media_type
        FilterKind.TAGS -> R.string.immich_tags
        FilterKind.RATING -> R.string.immich_search_filter_star_rating
        FilterKind.DISPLAY -> R.string.search_display_options
    },
)

/** What a filter is set to, as shown on its chip; null while the filter is off. */
@Composable
internal fun filterSummary(kind: FilterKind, filters: SearchFilters): String? {
    if (!filters.isActive(kind)) return null
    return when (kind) {
        FilterKind.PEOPLE -> {
            val unknown = stringResource(R.string.immich_unknown)
            namesSummary(filters.people.map { it.name.ifBlank { unknown } })
        }
        FilterKind.LOCATION -> filters.location.summary()
        FilterKind.CAMERA -> filters.camera.summary()
        FilterKind.DATE -> filters.date?.let { date ->
            val month = date.month
            if (month == null) date.year.toString() else Formatters.monthYear(LocalDate.of(date.year, month, 1))
        }
        FilterKind.MEDIA_TYPE -> stringResource(if (filters.mediaType == SearchMediaType.VIDEOS) R.string.immich_videos else R.string.immich_photos)
        FilterKind.TAGS -> namesSummary(filters.tags.map { it.value })
        FilterKind.RATING -> filters.rating?.let { pluralStringResource(R.plurals.immich_rating_count, it, it) }
        FilterKind.DISPLAY -> listOfNotNull(
            stringResource(R.string.immich_only_favorites).takeIf { filters.favoritesOnly },
            stringResource(R.string.immich_not_in_any_album).takeIf { filters.notInAnyAlbum },
            stringResource(archiveLabel(filters.archive)).takeIf { filters.archive != ArchiveScope.EXCLUDE },
        ).joinToString(", ")
    }
}

@StringRes
internal fun archiveLabel(scope: ArchiveScope): Int =
    if (scope == ArchiveScope.ONLY) R.string.immich_in_archive else R.string.immich_include_archived

/** "Mia, Noah" for up to two names, "Mia, Noah +3" for more. */
internal fun namesSummary(names: List<String>, shown: Int = 2): String =
    if (names.size <= shown) names.joinToString(", ") else names.take(shown).joinToString(", ") + " +" + (names.size - shown)

/** The label of a search mode chip. */
@Composable
internal fun modeLabel(mode: SearchMode): String = stringResource(
    when (mode) {
        SearchMode.SMART -> R.string.search_mode_smart
        SearchMode.FILE_NAME -> R.string.immich_file_name_text
        SearchMode.DESCRIPTION -> R.string.immich_description
        SearchMode.OCR -> R.string.search_mode_ocr
    },
)

/** What the text field suggests typing in a mode. */
@Composable
internal fun modeHint(mode: SearchMode): String = stringResource(
    when (mode) {
        SearchMode.SMART -> R.string.search_hint_smart
        SearchMode.FILE_NAME -> R.string.search_hint_file_name
        SearchMode.DESCRIPTION -> R.string.search_hint_description
        SearchMode.OCR -> R.string.search_hint_ocr
    },
)
