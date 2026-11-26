package app.immichtv.ui.people

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.PersonItem
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.common.Load
import app.immichtv.ui.common.LoadContent
import app.immichtv.ui.common.countLabel
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.FocusCard
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.components.TopLevelScaffold
import app.immichtv.ui.components.TopTab
import app.immichtv.ui.components.rememberFocusMemory
import app.immichtv.ui.components.requestFocusWhenReady
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors
import kotlinx.coroutines.delay

private const val COLUMNS = 4
private const val HIDDEN_ALPHA = 0.45f

/**
 * The People tab: slate panels with a round face and the name, four per row (Amazon Photos style). Favorites come
 * first, then named people, then people without a name ([orderPeople]); a star marks a favorite and a hidden person
 * is dimmed. OK opens the person's photos; Menu, or holding OK, opens their options.
 *
 * @param state the people to show, in order (see [PeopleViewModel.State.list])
 * @param showHidden whether hidden people are in [state]; [onShowHiddenChange] switches it. The switch is only offered
 *   when there are hidden people ([hiddenCount]) or they are shown, and when [onShowHiddenChange] is set
 * @param unnamedCount how many people the naming flow would ask about; [onNamePeople] opens it, and its button only
 *   shows while this is above zero
 * @param onPersonOptions the user asked for the options of a person; null turns the gesture off
 * @param focusPeople people (by id, the best choice first) to move focus to as soon as it is free again, after a panel
 *   closed: the first one that is in the list gets it, scrolling there if needed, so the second choice can be the
 *   person next to the first, who takes over when the first one is gone. [onFocusPeopleHandled] is called when done
 */
@Composable
fun PeopleScreen(
    state: Load<List<PersonItem>>,
    media: MediaUrls,
    onRetry: () -> Unit,
    onTab: (TopTab) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onOpenPerson: (PersonItem) -> Unit,
    showHidden: Boolean = false,
    hiddenCount: Int = 0,
    unnamedCount: Int = 0,
    onShowHiddenChange: ((Boolean) -> Unit)? = null,
    onNamePeople: (() -> Unit)? = null,
    onPersonOptions: ((PersonItem) -> Unit)? = null,
    focusPeople: List<String> = emptyList(),
    onFocusPeopleHandled: () -> Unit = {},
) {
    val people = (state as? Load.Loaded)?.value
    TopLevelScaffold(
        selected = TopTab.People,
        onTab = onTab,
        onSearch = onSearch,
        onSettings = onSettings,
        trailingText = people?.takeIf { it.isNotEmpty() }?.let { countLabel(R.plurals.immich_people_count, it.size) },
    ) {
        LoadContent(state, onRetry, stringResource(R.string.error_loading), stringResource(R.string.retry)) { list ->
            Column(Modifier.fillMaxSize()) {
                val canNamePeople = onNamePeople != null && unnamedCount > 0
                val canToggleHidden = onShowHiddenChange != null && (hiddenCount > 0 || showHidden)
                if (canNamePeople || canToggleHidden) {
                    PeopleActions(
                        unnamedCount = unnamedCount.takeIf { canNamePeople },
                        onNamePeople = onNamePeople,
                        showHidden = showHidden.takeIf { canToggleHidden },
                        hiddenCount = hiddenCount,
                        onShowHiddenChange = onShowHiddenChange,
                        showsOptionsHint = onPersonOptions != null && list.isNotEmpty(),
                        focusFirst = list.isEmpty(),
                    )
                }
                if (list.isEmpty()) {
                    MessageState(stringResource(R.string.immich_no_people_found), Modifier.fillMaxWidth().weight(1f))
                } else {
                    PeopleGrid(
                        people = list,
                        media = media,
                        onOpenPerson = onOpenPerson,
                        onPersonOptions = onPersonOptions,
                        focusPeople = focusPeople,
                        onFocusPeopleHandled = onFocusPeopleHandled,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** The buttons above the grid: the naming flow and the switch for hidden people, and a hint about the options gesture. */
@Composable
private fun PeopleActions(
    unnamedCount: Int?,
    onNamePeople: (() -> Unit)?,
    showHidden: Boolean?,
    hiddenCount: Int,
    onShowHiddenChange: ((Boolean) -> Unit)?,
    showsOptionsHint: Boolean,
    focusFirst: Boolean,
) {
    val firstFocus = remember { FocusRequester() }
    if (focusFirst) LaunchedEffect(Unit) { firstFocus.requestFocusWhenReady() }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Without any person to focus (everybody is hidden) the first button takes initial focus.
        val firstButton = if (focusFirst) Modifier.focusRequester(firstFocus) else Modifier
        if (unnamedCount != null && onNamePeople != null) {
            PeopleChip(
                icon = AppIcons.Edit,
                label = stringResource(R.string.people_name_people_count, unnamedCount),
                onClick = onNamePeople,
                modifier = firstButton,
            )
        }
        if (showHidden != null && onShowHiddenChange != null) {
            PeopleChip(
                icon = if (showHidden) AppIcons.Visibility else PeopleIcons.VisibilityOff,
                label = stringResource(R.string.immich_show_hidden_people) + if (hiddenCount > 0) " ($hiddenCount)" else "",
                value = stringResource(if (showHidden) R.string.settings_on else R.string.settings_off),
                onClick = { onShowHiddenChange(!showHidden) },
                modifier = if (unnamedCount == null) firstButton else Modifier,
            )
        }
        Box(Modifier.weight(1f))
        if (showsOptionsHint) {
            Text(stringResource(R.string.people_options_hint), fontSize = 12.sp, color = ImmichColors.TextSecondary, maxLines = 1)
        }
    }
}

/** A pill-shaped button like the header actions of detail screens; [value] shows the state of a switch. */
@Composable
private fun PeopleChip(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, value: String? = null) {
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
        Image(icon, contentDescription = null, colorFilter = ColorFilter.tint(ImmichColors.Primary), modifier = Modifier.size(20.dp))
        Text(label, fontSize = 15.sp, color = ImmichColors.TextPrimary, maxLines = 1)
        if (value != null) Text(value, fontSize = 15.sp, color = ImmichColors.Primary, maxLines = 1)
    }
}

/**
 * The grid of person panels. It behaves like `FocusGrid` (first panel focused when the tab opens, focus restored when
 * coming back) and can also move focus to one of [focusPeople] once it is free, scrolling there if needed: a person who
 * was edited may have moved far from where they were, or be gone.
 */
@Composable
private fun PeopleGrid(
    people: List<PersonItem>,
    media: MediaUrls,
    onOpenPerson: (PersonItem) -> Unit,
    onPersonOptions: ((PersonItem) -> Unit)?,
    focusPeople: List<String>,
    onFocusPeopleHandled: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val memory = rememberFocusMemory()
    val gridState: LazyGridState = rememberLazyGridState()
    val wanted = remember { FocusRequester() }
    val focusTarget = focusPeople.firstOrNull { id -> people.any { it.id == id } }
    LaunchedEffect(Unit) { memory.requestInitialFocus() }
    LaunchedEffect(focusPeople, people) {
        if (focusPeople.isEmpty()) return@LaunchedEffect
        val index = people.indexOfFirst { it.id == focusTarget }
        if (index >= 0) {
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == index }) gridState.scrollToItem(index)
            wanted.requestFocusWhenReady()
            // The edit that caused this may still be on its way into [people]; if the list changes now, this effect
            // starts over with it and the focus goes to the right person.
            delay(FOCUS_SETTLE_MS)
        }
        onFocusPeopleHandled()
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(COLUMNS),
        state = gridState,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(people, key = { _, person -> person.id }) { index, person ->
            val tracking = memory.track(person.id, isFirst = index == 0)
            PersonPanel(
                person = person,
                faceUrl = media.personThumbnail(person.id),
                onClick = { onOpenPerson(person) },
                onOptions = onPersonOptions?.let { open -> { open(person) } },
                modifier = if (person.id == focusTarget) tracking.focusRequester(wanted) else tracking,
            )
        }
    }
}

private const val FOCUS_SETTLE_MS = 250L

/** One person: round face and name on a slate panel; a star in the corner for a favorite, dimmed while hidden. */
@Composable
private fun PersonPanel(person: PersonItem, faceUrl: String, onClick: () -> Unit, onOptions: (() -> Unit)?, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(6.dp)
    FocusCard(
        onClick = onClick,
        shape = shape,
        modifier = modifier
            .fillMaxWidth()
            .height(78.dp)
            .background(ImmichColors.Surface, shape)
            .then(if (onOptions != null) Modifier.optionsKeys(onOptions) else Modifier),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .then(if (person.isHidden) Modifier.alpha(HIDDEN_ALPHA) else Modifier)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PersonFace(faceUrl, 56.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    personName(person),
                    fontSize = 17.sp,
                    color = ImmichColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (person.isHidden) {
                    Text(stringResource(R.string.people_hidden), fontSize = 12.sp, color = ImmichColors.TextSecondary, maxLines = 1)
                }
            }
        }
        if (person.isFavorite) {
            Image(
                imageVector = PeopleIcons.Star,
                contentDescription = null,
                colorFilter = ColorFilter.tint(ImmichColors.Primary),
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 8.dp).size(16.dp),
            )
        }
    }
}
