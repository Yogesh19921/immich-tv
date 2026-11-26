package app.immichtv.ui.people

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.PersonItem
import app.immichtv.core.media.MediaUrls
import app.immichtv.di.SessionServices
import app.immichtv.di.SessionServices.DataKind
import app.immichtv.ui.common.HeaderAction
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.theme.ImmichColors
import java.time.LocalDate

/**
 * The header content of a person's own screen, for the actions slot of `DetailScaffold`: the round face, the birthday
 * and age when known, small badges for a favorite or hidden person, and the Options button ([onOptions]). The name and
 * the number of photos are the scaffold's title and subtitle.
 *
 * Draws nothing until [person] is loaded.
 *
 * @param optionsFocus given to the Options button, so that focus can return to it when the options panel closes
 */
@Composable
fun PersonHeaderActions(
    person: PersonItem?,
    media: MediaUrls,
    onOptions: () -> Unit,
    modifier: Modifier = Modifier,
    optionsFocus: FocusRequester? = null,
    today: LocalDate = LocalDate.now(),
) {
    if (person == null) return
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box {
            PersonFace(media.personThumbnail(person.id), 40.dp)
            if (person.isFavorite) {
                Image(
                    imageVector = PeopleIcons.Star,
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(ImmichColors.Primary),
                    modifier = Modifier.align(Alignment.BottomEnd).size(16.dp),
                )
            }
        }
        if (person.birthDate != null || person.isHidden) {
            Column {
                BirthdayLines(person.birthDate, today)
                if (person.isHidden) {
                    Text(stringResource(R.string.people_hidden), fontSize = 13.sp, color = ImmichColors.TextSecondary, maxLines = 1)
                }
            }
        }
        HeaderAction(
            icon = AppIcons.MoreVert,
            label = stringResource(R.string.immich_options),
            onClick = onOptions,
            modifier = if (optionsFocus != null) Modifier.focusRequester(optionsFocus) else Modifier,
        )
    }
}

/**
 * Wraps a person's own screen: loads the person, provides what its header needs and shows the options panel over it.
 * [content] draws the screen (a `CollectionScreen`) with the [title] to use (the person's name, [fallbackTitle] until it
 * is known) and the header actions to put into the scaffold's actions slot.
 *
 * @param onMerged the person was merged into [target] and no longer exists: leave their screen (open the target's)
 */
@Composable
fun PersonDetailHost(
    personId: String,
    fallbackTitle: String,
    services: SessionServices,
    onMerged: (target: PersonItem) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (title: String, headerActions: @Composable () -> Unit) -> Unit,
) {
    val viewModel: PersonDetailViewModel = viewModel(
        key = "person:$personId",
        factory = viewModelFactory {
            initializer {
                PersonDetailViewModel(
                    personId = personId,
                    gateway = ImmichPeopleGateway(services.repository, services.actions),
                    notifyChanged = { services.notifyChanged(DataKind.PEOPLE) },
                )
            }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val person = state.person
    var optionsOpen by remember { mutableStateOf(false) }
    val optionsFocus = remember { FocusRequester() }
    val toast by rememberToast(viewModel.editor.messages)
    val title = if (person != null) personName(person) else fallbackTitle

    Box(modifier.fillMaxSize()) {
        content(title) {
            PersonHeaderActions(
                person = person,
                media = services.media,
                onOptions = { optionsOpen = true },
                optionsFocus = optionsFocus,
            )
        }
        PersonOptionsPanel(
            person = person?.takeIf { optionsOpen },
            media = services.media,
            editor = viewModel.editor,
            onDismiss = { optionsOpen = false },
            onMerged = {
                optionsOpen = false
                onMerged(it.target)
            },
            returnFocusTo = optionsFocus,
        )
        PeopleToast(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp))
    }
}
