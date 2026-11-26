package app.immichtv.ui.people

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.PersonItem
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.common.Formatters
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.ConfirmPanel
import app.immichtv.ui.components.PanelOverlay
import app.immichtv.ui.components.PanelRow
import app.immichtv.ui.components.SidePanel
import app.immichtv.ui.components.TvTextField
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.rememberInitialFocus
import app.immichtv.ui.theme.ImmichColors
import java.time.LocalDate

/** The screens of the options panel; Back goes one step back towards [Menu]. */
private sealed interface OptionsStep {
    data object Menu : OptionsStep
    data object Rename : OptionsStep
    data object Birthday : OptionsStep
    data object MergePick : OptionsStep
    data class MergeConfirm(val target: PersonItem) : OptionsStep
}

/**
 * What can be done with a person, as side panels over the screen: change the name (an empty name clears it), favorite or
 * unfavorite, hide or show, set the birthday (a D-pad date picker, see [BirthdayPickerPanel]) and merge the person into
 * another one. Every change is made through [editor], which shows it at once and undoes it if the server refuses; the
 * panel closes after each change.
 *
 * Put it as the last child of a `Box` that fills the screen. Open and close it by passing the person or null.
 *
 * @param person the person to show the options of; null while the panel is closed
 * @param onDismiss the panel wants to close (Back at the first step, or a change was made)
 * @param onMerged the person was merged into [MergeResult.target] and no longer exists
 * @param returnFocusTo the control that gets focus back when the panel closes
 */
@Composable
fun PersonOptionsPanel(
    person: PersonItem?,
    media: MediaUrls,
    editor: PersonEditor,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onMerged: (MergeResult) -> Unit = {},
    returnFocusTo: FocusRequester? = null,
) {
    var step by remember(person?.id) { mutableStateOf<OptionsStep>(OptionsStep.Menu) }
    val merging by editor.merging.collectAsStateWithLifecycle()
    val currentOnMerged by rememberUpdatedState(onMerged)
    LaunchedEffect(editor) { editor.merged.collect { currentOnMerged(it) } }

    PanelOverlay(
        visible = person != null,
        onDismiss = {
            when (step) {
                OptionsStep.Menu -> onDismiss()
                is OptionsStep.MergeConfirm -> if (!merging) step = OptionsStep.MergePick
                else -> step = OptionsStep.Menu
            }
        },
        modifier = modifier,
        returnFocusTo = returnFocusTo,
    ) {
        if (person != null) {
            Box(Modifier.trapFocus()) {
                OptionsStepContent(
                    step = step,
                    person = person,
                    media = media,
                    editor = editor,
                    merging = merging,
                    onStep = { step = it },
                    onDismiss = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun OptionsStepContent(
    step: OptionsStep,
    person: PersonItem,
    media: MediaUrls,
    editor: PersonEditor,
    merging: Boolean,
    onStep: (OptionsStep) -> Unit,
    onDismiss: () -> Unit,
) {
    when (step) {
        OptionsStep.Menu -> MenuPanel(
            person = person,
            media = media,
            onRename = { onStep(OptionsStep.Rename) },
            onFavorite = {
                editor.setFavorite(person, !person.isFavorite)
                onDismiss()
            },
            onHide = {
                editor.setHidden(person, !person.isHidden)
                onDismiss()
            },
            onBirthday = { onStep(OptionsStep.Birthday) },
            onMerge = {
                editor.loadMergeTargets(person.id)
                onStep(OptionsStep.MergePick)
            },
        )
        OptionsStep.Rename -> RenamePanel(
            person = person,
            onSave = { name ->
                editor.rename(person, name)
                onDismiss()
            },
            onCancel = { onStep(OptionsStep.Menu) },
        )
        OptionsStep.Birthday -> BirthdayPickerPanel(
            initial = person.birthDate,
            onSave = { date ->
                editor.setBirthDate(person, date)
                onDismiss()
            },
            onClear = {
                editor.setBirthDate(person, null)
                onDismiss()
            },
        )
        OptionsStep.MergePick -> {
            val targets by editor.mergeTargets.collectAsStateWithLifecycle()
            PersonPickerPanel(
                title = stringResource(R.string.people_merge_into),
                people = targets,
                media = media,
                onPick = { onStep(OptionsStep.MergeConfirm(it)) },
                onRetry = { editor.loadMergeTargets(person.id) },
            )
        }
        is OptionsStep.MergeConfirm -> MergeConfirmPanel(
            source = person,
            target = step.target,
            merging = merging,
            onConfirm = { editor.merge(person, step.target) },
            onCancel = { onStep(OptionsStep.MergePick) },
        )
    }
}

@Composable
private fun MenuPanel(
    person: PersonItem,
    media: MediaUrls,
    onRename: () -> Unit,
    onFavorite: () -> Unit,
    onHide: () -> Unit,
    onBirthday: () -> Unit,
    onMerge: () -> Unit,
) {
    val firstFocus = rememberInitialFocus()
    SidePanel(personName(person)) {
        PersonSummary(person, media)
        PanelRow(
            label = stringResource(if (person.name.isBlank()) R.string.immich_add_a_name else R.string.immich_change_name),
            icon = AppIcons.Edit,
            onClick = onRename,
            modifier = Modifier.focusRequester(firstFocus),
        )
        PanelRow(
            label = stringResource(if (person.isFavorite) R.string.immich_unfavorite else R.string.immich_favorite),
            icon = PeopleIcons.Star,
            onClick = onFavorite,
        )
        PanelRow(
            label = stringResource(if (person.isHidden) R.string.immich_unhide_person else R.string.immich_hide_person),
            icon = if (person.isHidden) AppIcons.Visibility else PeopleIcons.VisibilityOff,
            onClick = onHide,
        )
        PanelRow(
            label = stringResource(if (person.birthDate == null) R.string.people_add_birthday else R.string.people_edit_birthday),
            icon = PeopleIcons.Cake,
            detail = person.birthDate?.let { stringResource(R.string.immich_person_birthdate, Formatters.date(it).orEmpty()) },
            onClick = onBirthday,
        )
        PanelRow(stringResource(R.string.people_merge_into), icon = PeopleIcons.Merge, onClick = onMerge)
    }
}

/** The face of the person, with the birthday and age when they are known. */
@Composable
private fun PersonSummary(person: PersonItem, media: MediaUrls) {
    Row(
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PersonFace(media.personThumbnail(person.id), 64.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BirthdayLines(person.birthDate, LocalDate.now())
        }
    }
}

@Composable
internal fun BirthdayLines(birthDate: LocalDate?, today: LocalDate) {
    if (birthDate == null) return
    Text(
        stringResource(R.string.immich_person_birthdate, Formatters.date(birthDate).orEmpty()),
        fontSize = 14.sp,
        color = ImmichColors.TextPrimary,
        maxLines = 1,
    )
    val years = ageInYears(birthDate, today)
    if (years != null && years > 0) {
        Text(pluralStringResource(R.plurals.immich_age_years, years, years), fontSize = 13.sp, color = ImmichColors.TextSecondary, maxLines = 1)
    }
}

@Composable
private fun RenamePanel(person: PersonItem, onSave: (String) -> Unit, onCancel: () -> Unit) {
    var name by remember { mutableStateOf(person.name) }
    val fieldFocus = rememberInitialFocus()
    SidePanel(stringResource(if (person.name.isBlank()) R.string.immich_add_a_name else R.string.immich_change_name)) {
        TvTextField(
            label = stringResource(R.string.immich_name),
            value = name,
            onValueChange = { name = it },
            placeholder = stringResource(R.string.immich_add_a_name),
            imeAction = ImeAction.Done,
            onImeAction = { onSave(name) },
            modifier = Modifier.padding(horizontal = 6.dp).focusRequester(fieldFocus),
        )
        PanelRow(stringResource(R.string.immich_save), icon = AppIcons.Check, onClick = { onSave(name) })
        PanelRow(stringResource(R.string.immich_cancel), icon = AppIcons.Close, onClick = onCancel)
    }
}

@Composable
private fun MergeConfirmPanel(
    source: PersonItem,
    target: PersonItem,
    merging: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val unknown = stringResource(R.string.immich_unknown)
    if (merging) {
        SidePanel(stringResource(R.string.immich_merge_people)) {
            FocusHolder {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LoadingState()
                    Text(stringResource(R.string.people_merging), fontSize = 15.sp, color = ImmichColors.TextSecondary)
                }
            }
        }
    } else {
        ConfirmPanel(
            title = stringResource(R.string.immich_merge_people),
            message = stringResource(R.string.people_merge_confirm, source.name.ifBlank { unknown }, target.name.ifBlank { unknown }),
            confirmLabel = stringResource(R.string.people_merge),
            onConfirm = onConfirm,
            onCancel = onCancel,
            confirmIcon = PeopleIcons.Merge,
        )
    }
}
