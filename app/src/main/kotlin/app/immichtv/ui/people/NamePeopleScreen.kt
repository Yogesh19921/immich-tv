package app.immichtv.ui.people

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import app.immichtv.ui.common.DetailScaffold
import app.immichtv.ui.common.HeaderAction
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.components.PanelRow
import app.immichtv.ui.components.Spinner
import app.immichtv.ui.components.TvTextField
import app.immichtv.ui.components.rememberInitialFocus
import app.immichtv.ui.components.requestFocusWhenReady
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors

/**
 * The "Name people" destination: loads the people without a name and steps through them with [NamePeopleScreen]. Leaving
 * it (Done, or Back) tells the home row and the People tab about the names given.
 *
 * @param onClose the user is done
 */
@Composable
fun NamePeopleHost(services: SessionServices, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val viewModel: NamePeopleViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                NamePeopleViewModel(
                    gateway = ImmichPeopleGateway(services.repository, services.actions),
                    notifyChanged = { services.notifyChanged(DataKind.PEOPLE) },
                )
            }
        },
    )
    NamePeopleContent(viewModel, services.media, onClose, modifier)
}

/** [NamePeopleHost] once the view model exists. */
@Composable
internal fun NamePeopleContent(viewModel: NamePeopleViewModel, media: MediaUrls, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toast by rememberToast(viewModel.messages)
    Box(modifier.fillMaxSize()) {
        NamePeopleScreen(
            state = state,
            media = media,
            onNext = viewModel::next,
            onSkip = viewModel::skip,
            onBack = viewModel::back,
            onDone = {
                viewModel.finish()
                onClose()
            },
            onRetry = viewModel::load,
        )
        PeopleToast(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp))
    }
}

/**
 * Asks who the people without a name are, one at a time: a big face, a name field (OK opens the keyboard) and the buttons
 * Next (saves the name and moves on; an empty name just moves on), Skip and Previous. Done in the header leaves the flow
 * at any time.
 *
 * @param onNext the name typed for the person shown
 * @param onBack the Previous button
 */
@Composable
fun NamePeopleScreen(
    state: NamePeopleViewModel.State,
    media: MediaUrls,
    onNext: (String) -> Unit,
    onSkip: () -> Unit,
    onBack: () -> Unit,
    onDone: () -> Unit,
    onRetry: () -> Unit,
) {
    val queue = (state as? NamePeopleViewModel.State.Ready)?.queue
    DetailScaffold(
        title = stringResource(R.string.people_name_people),
        subtitle = queue?.takeIf { !it.isFinished }?.let { stringResource(R.string.people_naming_progress, it.position + 1, it.size) },
        actions = { HeaderAction(AppIcons.Check, stringResource(R.string.immich_done), onDone) },
    ) {
        when (state) {
            NamePeopleViewModel.State.Loading -> LoadingState(Modifier.fillMaxSize())
            NamePeopleViewModel.State.Failed -> MessageState(
                stringResource(R.string.error_loading),
                Modifier.fillMaxSize(),
                actionLabel = stringResource(R.string.retry),
                onAction = onRetry,
            )
            is NamePeopleViewModel.State.Ready -> {
                val person = state.queue.current
                if (person == null) {
                    FinishedView(state.queue, onDone)
                } else {
                    // A fresh step per person, so that the text field starts empty and takes focus again.
                    key(person.id) { NamingStep(person, state.queue, state.saving, media, onNext, onSkip, onBack) }
                }
            }
        }
    }
}

@Composable
private fun NamingStep(
    person: PersonItem,
    queue: NamingQueue,
    saving: Boolean,
    media: MediaUrls,
    onNext: (String) -> Unit,
    onSkip: () -> Unit,
    onBack: () -> Unit,
) {
    var name by remember { mutableStateOf(queue.nameOfCurrent()) }
    val fieldFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { fieldFocus.requestFocusWhenReady() }
    Row(
        // Aligned at the top, so that the field stays where it is when the Previous button appears.
        modifier = Modifier.fillMaxSize().padding(start = Dimens.ScreenPaddingHorizontal, end = Dimens.ScreenPaddingHorizontal, top = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(48.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.Top,
    ) {
        PersonFace(media.personThumbnail(person.id), 220.dp)
        Column(modifier = Modifier.width(400.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.people_naming_prompt),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ImmichColors.TextPrimary,
                )
                if (saving) Spinner(size = 22.dp)
            }
            TvTextField(
                label = stringResource(R.string.immich_name),
                value = name,
                onValueChange = { name = it },
                placeholder = stringResource(R.string.immich_add_a_name),
                imeAction = ImeAction.Done,
                onImeAction = {
                    keyboard?.hide()
                    onNext(name)
                },
                enabled = !saving,
                modifier = Modifier.focusRequester(fieldFocus),
            )
            PanelRow(stringResource(R.string.immich_next), icon = AppIcons.Check, onClick = { onNext(name) })
            PanelRow(stringResource(R.string.people_naming_skip), icon = PeopleIcons.SkipNext, onClick = onSkip)
            if (queue.canGoBack) {
                PanelRow(stringResource(R.string.immich_previous), icon = PeopleIcons.SkipPrevious, onClick = onBack)
            }
        }
    }
}

@Composable
private fun FinishedView(queue: NamingQueue, onDone: () -> Unit) {
    val focus = rememberInitialFocus()
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        Text(
            stringResource(if (queue.size == 0) R.string.people_naming_none else R.string.people_naming_finished),
            fontSize = 22.sp,
            color = ImmichColors.TextPrimary,
        )
        if (queue.namedCount > 0) {
            Text(
                pluralStringResource(R.plurals.people_naming_named, queue.namedCount, queue.namedCount),
                fontSize = 16.sp,
                color = ImmichColors.TextSecondary,
            )
        }
        PanelRow(stringResource(R.string.immich_done), icon = AppIcons.Check, onClick = onDone, modifier = Modifier.width(240.dp).focusRequester(focus))
    }
}
