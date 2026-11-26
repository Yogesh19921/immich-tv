package app.immichtv.ui.people

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.PersonItem
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.common.Load
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.PanelRow
import app.immichtv.ui.components.SidePanel
import app.immichtv.ui.components.TvTextField
import app.immichtv.ui.components.rememberInitialFocus
import app.immichtv.ui.theme.ImmichColors
import coil3.compose.AsyncImage

/** A round face picture. */
@Composable
fun PersonFace(url: String, size: Dp, modifier: Modifier = Modifier) {
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(CircleShape).background(ImmichColors.SurfaceVariant),
    )
}

/** The name to show for [person]: their name, or "Unknown" while they have none. */
@Composable
fun personName(person: PersonItem): String = person.name.ifBlank { stringResource(R.string.immich_unknown) }

/** A line of a person picker: round face, name, and a star for a favorite. */
@Composable
fun PersonRow(person: PersonItem, media: MediaUrls, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.Transparent, shape)
            .then(if (focused) Modifier.border(2.dp, ImmichColors.FocusOutline, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PersonFace(media.personThumbnail(person.id), 40.dp)
        Text(
            personName(person),
            fontSize = 16.sp,
            color = ImmichColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (person.isFavorite) {
            Image(PeopleIcons.Star, contentDescription = null, colorFilter = ColorFilter.tint(ImmichColors.Primary), modifier = Modifier.size(16.dp))
        }
    }
}

/**
 * The body of a panel that has nothing to select (a spinner, a message) but keeps focus inside the panel, so that the
 * D-pad does not reach the screen below it.
 */
@Composable
fun FocusHolder(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val focus = rememberInitialFocus()
    Box(
        modifier = modifier.fillMaxWidth().padding(vertical = 24.dp).focusRequester(focus).focusable(),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Show the search field of a picker from this many people on; shorter lists are quicker to scroll. */
private const val SEARCH_FROM = 12

/**
 * A side panel to pick one person from: face and name per row, with a search field above a long list. The first
 * person is focused. Shows a spinner while [people] loads and a retry button when it failed.
 */
@Composable
fun PersonPickerPanel(
    title: String,
    people: Load<List<PersonItem>>,
    media: MediaUrls,
    onPick: (PersonItem) -> Unit,
    onRetry: () -> Unit,
) {
    SidePanel(title) {
        when (people) {
            Load.Loading -> FocusHolder { LoadingState() }
            Load.Failed -> {
                val retryFocus = rememberInitialFocus()
                Text(stringResource(R.string.error_loading), fontSize = 15.sp, color = ImmichColors.TextSecondary, modifier = Modifier.padding(horizontal = 6.dp))
                PanelRow(stringResource(R.string.retry), icon = AppIcons.Restore, onClick = onRetry, modifier = Modifier.focusRequester(retryFocus))
            }
            is Load.Loaded -> if (people.value.isEmpty()) {
                FocusHolder { Text(stringResource(R.string.immich_no_people_found), fontSize = 15.sp, color = ImmichColors.TextSecondary) }
            } else {
                PickerList(people.value, media, onPick)
            }
        }
    }
}

@Composable
private fun PickerList(all: List<PersonItem>, media: MediaUrls, onPick: (PersonItem) -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = remember(all, query) { filterPeople(all, query) }
    val firstFocus = rememberInitialFocus()
    if (all.size > SEARCH_FROM) {
        TvTextField(
            label = stringResource(R.string.immich_search_people),
            value = query,
            onValueChange = { query = it },
            imeAction = ImeAction.Done,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
    if (shown.isEmpty()) {
        Text(
            stringResource(R.string.immich_no_people_found),
            fontSize = 15.sp,
            color = ImmichColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
        )
    } else {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxSize()) {
            itemsIndexed(shown, key = { _, person -> person.id }) { index, person ->
                PersonRow(person, media, onClick = { onPick(person) }, modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier)
            }
        }
    }
}

private class HeldKey {
    var down = false
}

/**
 * Keeps D-pad focus inside a panel: a move that would leave it (Left from the first column, Up from the first row) does
 * nothing, instead of landing on the screen behind the panel, which is still there under the dimmed backdrop. Focus can
 * still be moved into and out of the panel with a [androidx.compose.ui.focus.FocusRequester].
 */
fun Modifier.trapFocus(): Modifier = this
    .focusProperties { onExit = { cancelFocusChange() } }
    .focusGroup()

/**
 * The two ways a remote asks for a context menu: the Menu key, and holding OK. [onOptions] runs at once for Menu and, for
 * a held OK, when the key is released: the held key is swallowed, so the menu that opens never receives the rest of that
 * press (the release of OK would click its first row). A short OK press passes through untouched.
 */
@Composable
fun Modifier.optionsKeys(onOptions: () -> Unit): Modifier {
    val current by rememberUpdatedState(onOptions)
    val held = remember { HeldKey() }
    return onPreviewKeyEvent { event ->
        val key = event.key
        when {
            key == Key.Menu -> {
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) current()
                true
            }
            key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter -> when (event.type) {
                KeyEventType.KeyDown -> {
                    val native = event.nativeKeyEvent
                    if (held.down || native.isLongPress || native.repeatCount > 0) {
                        held.down = true
                        true
                    } else {
                        false
                    }
                }
                KeyEventType.KeyUp -> if (held.down) {
                    held.down = false
                    current()
                    true
                } else {
                    false
                }
                else -> false
            }
            else -> false
        }
    }
}
