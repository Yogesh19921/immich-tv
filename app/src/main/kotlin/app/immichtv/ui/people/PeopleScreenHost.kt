package app.immichtv.ui.people

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.immichtv.core.data.PersonItem
import app.immichtv.core.media.MediaUrls
import app.immichtv.di.SessionServices
import app.immichtv.di.SessionServices.DataKind
import app.immichtv.ui.common.Load
import app.immichtv.ui.components.TopTab
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

/**
 * The People tab with everything behind it: loads the people, switches hidden people on and off, opens the options panel
 * of a person (Menu key, or holding OK, on a person) and puts focus back where it was when the panel closes.
 * Reloads quietly whenever people were changed elsewhere (the naming flow, a person's own screen).
 *
 * @param onOpenPerson the user opened a person's photos
 * @param onNamePeople the user wants to step through the people without a name ([NamePeopleHost])
 */
@Composable
fun PeopleScreenHost(
    services: SessionServices,
    onTab: (TopTab) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onOpenPerson: (PersonItem) -> Unit,
    onNamePeople: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: PeopleViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                PeopleViewModel(
                    gateway = ImmichPeopleGateway(services.repository, services.actions),
                    notifyChanged = { services.notifyChanged(DataKind.PEOPLE) },
                    changes = services.changes.filter { it == DataKind.PEOPLE }.map { },
                )
            }
        },
    )
    PeopleScreenContent(viewModel, services.media, onTab, onSearch, onSettings, onOpenPerson, onNamePeople, modifier)
}

/** [PeopleScreenHost] once the view model exists: the screen, the options panel over it and the toast. */
@Composable
internal fun PeopleScreenContent(
    viewModel: PeopleViewModel,
    media: MediaUrls,
    onTab: (TopTab) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onOpenPerson: (PersonItem) -> Unit,
    onNamePeople: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val editor = viewModel.editor
    val people = (state.list as? Load.Loaded)?.value.orEmpty()

    var optionsFor by remember { mutableStateOf<String?>(null) }
    var neighbor by remember { mutableStateOf<String?>(null) }
    var focusPeople by remember { mutableStateOf<List<String>>(emptyList()) }
    val optionsPerson = people.firstOrNull { it.id == optionsFor }

    // After the panel, focus goes back to the person it was opened for, or to the next one when they are gone (the
    // screen picks the first of the two that is in the list once the edit has reached it).
    fun closeOptions() {
        val id = optionsFor ?: return
        focusPeople = listOfNotNull(id, neighbor)
        optionsFor = null
    }
    // A person who disappears from the list while their options are open (hidden, merged) closes the panel.
    LaunchedEffect(optionsFor, optionsPerson) {
        if (optionsFor != null && optionsPerson == null) closeOptions()
    }
    val toast by rememberToast(editor.messages)

    Box(modifier.fillMaxSize()) {
        PeopleScreen(
            state = state.list,
            media = media,
            onRetry = viewModel::reload,
            onTab = onTab,
            onSearch = onSearch,
            onSettings = onSettings,
            onOpenPerson = onOpenPerson,
            showHidden = state.showHidden,
            hiddenCount = state.hiddenCount,
            unnamedCount = state.unnamedCount,
            onShowHiddenChange = viewModel::setShowHidden,
            onNamePeople = onNamePeople,
            onPersonOptions = { person ->
                neighbor = neighborOf(people, person.id)
                optionsFor = person.id
            },
            focusPeople = focusPeople,
            onFocusPeopleHandled = { focusPeople = emptyList() },
        )
        PersonOptionsPanel(
            person = optionsPerson,
            media = media,
            editor = editor,
            onDismiss = ::closeOptions,
            onMerged = { closeOptions() },
        )
        PeopleToast(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp))
    }
}
