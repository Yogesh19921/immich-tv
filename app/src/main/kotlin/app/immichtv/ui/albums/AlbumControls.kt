package app.immichtv.ui.albums

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.ui.common.HeaderAction
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.PanelRow
import app.immichtv.ui.components.requestFocusWhenReady
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors

/** The row above the albums grid: create, filter (all / mine / shared with me) and sort. */
@Composable
internal fun AlbumControls(
    filter: AlbumFilter,
    sort: AlbumSort,
    canCreate: Boolean,
    canFilter: Boolean,
    onFilter: (AlbumFilter) -> Unit,
    onCreate: () -> Unit,
    onSort: () -> Unit,
    createFocus: FocusRequester,
    sortFocus: FocusRequester,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (canCreate) {
            HeaderAction(
                icon = AppIcons.Add,
                label = stringResource(R.string.immich_create_album),
                onClick = onCreate,
                modifier = Modifier.focusRequester(createFocus),
            )
            Spacer(Modifier.width(8.dp))
        }
        if (canFilter) {
            AlbumFilter.entries.forEach { option ->
                FilterChip(label = filterLabel(option), selected = option == filter, onClick = { onFilter(option) })
            }
        }
        Box(Modifier.weight(1f))
        SortButton(sort = sort, onClick = onSort, modifier = Modifier.focusRequester(sortFocus))
    }
}

@Composable
private fun filterLabel(filter: AlbumFilter): String = stringResource(
    when (filter) {
        AlbumFilter.ALL -> R.string.immich_all
        AlbumFilter.OWNED -> R.string.albums_filter_owned
        AlbumFilter.SHARED_WITH_ME -> R.string.immich_shared_with_me
    },
)

@Composable
internal fun sortLabel(key: AlbumSortKey): String = stringResource(
    when (key) {
        AlbumSortKey.RECENT_PHOTO -> R.string.immich_sort_recent
        AlbumSortKey.MODIFIED -> R.string.immich_sort_modified
        AlbumSortKey.CREATED -> R.string.immich_sort_created
        AlbumSortKey.NAME -> R.string.immich_sort_title
        AlbumSortKey.ITEM_COUNT -> R.string.albums_sort_items
    },
)

/** A pill that shows whether it is the active choice; Select makes it the active one. */
@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .background(
                when {
                    focused -> Color.White.copy(alpha = 0.22f)
                    selected -> ImmichColors.Primary.copy(alpha = 0.20f)
                    else -> Color.White.copy(alpha = 0.08f)
                },
                shape,
            )
            .then(if (focused) Modifier.border(2.dp, ImmichColors.FocusOutline, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected || focused) ImmichColors.TextPrimary else ImmichColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Shows how the list is sorted (what, and which way); Select opens the choices. */
@Composable
private fun SortButton(sort: AlbumSort, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier = modifier
            .background(if (focused) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.10f), shape)
            .then(if (focused) Modifier.border(2.dp, ImmichColors.FocusOutline, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Image(AlbumIcons.Sort, contentDescription = null, colorFilter = ColorFilter.tint(ImmichColors.Primary), modifier = Modifier.size(20.dp))
        Text(sortLabel(sort.key), fontSize = 15.sp, color = ImmichColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Image(
            if (sort.descending) AlbumIcons.ArrowDownward else AlbumIcons.ArrowUpward,
            contentDescription = null,
            colorFilter = ColorFilter.tint(ImmichColors.Primary),
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * The sort choices as a panel: what to sort by (the current one is checked and focused) and, at the bottom, which way.
 * Picking another sort starts in that sort's natural direction; picking the current one only closes the panel.
 */
@Composable
internal fun SortPanel(sort: AlbumSort, onSelect: (AlbumSort) -> Unit, onClose: () -> Unit) {
    val selectedFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { selectedFocus.requestFocusWhenReady() }
    AlbumPanel(stringResource(R.string.immich_sort_albums_by)) {
        AlbumSortKey.entries.forEach { key ->
            PanelRow(
                label = sortLabel(key),
                value = if (key == sort.key) "✓" else null,
                onClick = {
                    onSelect(if (key == sort.key) sort else AlbumSort(key))
                    onClose()
                },
                modifier = if (key == sort.key) Modifier.focusRequester(selectedFocus) else Modifier,
            )
        }
        PanelRow(
            label = stringResource(R.string.albums_sort_order),
            value = (if (sort.descending) "↓ " else "↑ ") +
                stringResource(if (sort.descending) R.string.albums_sort_descending else R.string.albums_sort_ascending),
            onClick = { onSelect(sort.reversed()) },
        )
    }
}
