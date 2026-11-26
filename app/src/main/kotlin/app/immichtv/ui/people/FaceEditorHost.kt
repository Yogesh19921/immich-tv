package app.immichtv.ui.people

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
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
import app.immichtv.core.data.actions.AssetFace
import app.immichtv.core.media.MediaUrls
import app.immichtv.di.SessionServices
import app.immichtv.di.SessionServices.DataKind
import app.immichtv.ui.common.Load
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.PanelOverlay
import app.immichtv.ui.components.PanelRow
import app.immichtv.ui.components.SidePanel
import app.immichtv.ui.components.Spinner
import app.immichtv.ui.components.TvTextField
import app.immichtv.ui.components.rememberInitialFocus
import app.immichtv.ui.components.requestFocusWhenReady
import app.immichtv.ui.theme.ImmichColors

/**
 * Edit who is in a photo: the photo full screen with a frame around each face the server found, Left and Right to move
 * between the faces, OK on the selected one to give it to an existing person or to a new one. Back closes a panel, and
 * then the editor ([onClose]).
 *
 * Loads the faces itself. Show it over the viewer, as its own panel: the viewer's keys must be off while it is open
 * (the viewer already ignores them while one of its panels is). Changes show at once and are undone with a message
 * when the server refuses.
 *
 * @param assetId the photo
 */
@Composable
fun FaceEditorHost(
    assetId: String,
    services: SessionServices,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Every opening is a fresh session (new faces, no leftover state), although the view model store is the viewer's.
    val session = rememberSaveable { System.nanoTime() }
    val viewModel: FaceEditorViewModel = viewModel(
        key = "faces:$assetId:$session",
        factory = viewModelFactory {
            initializer {
                FaceEditorViewModel(
                    assetId = assetId,
                    gateway = ImmichPeopleGateway(services.repository, services.actions),
                    notifyChanged = { services.notifyChanged(DataKind.PEOPLE) },
                )
            }
        },
    )
    FaceEditorContent(viewModel, assetId, services.media, onClose, modifier)
}

/** [FaceEditorHost] once the view model exists. */
@Composable
internal fun FaceEditorContent(
    viewModel: FaceEditorViewModel,
    assetId: String,
    media: MediaUrls,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val people by viewModel.people.collectAsStateWithLifecycle()
    val toast by rememberToast(viewModel.messages)
    val rootFocus = remember { FocusRequester() }
    val faces = (state.faces as? Load.Loaded)?.value

    BackHandler { if (!viewModel.back()) onClose() }
    LaunchedEffect(state.panel, faces != null) { if (state.panel == FaceEditorViewModel.Panel.NONE) rootFocus.requestFocusWhenReady() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (state.panel != FaceEditorViewModel.Panel.NONE || faces.isNullOrEmpty()) return@onPreviewKeyEvent false
                when {
                    event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft -> {
                        viewModel.select(-1)
                        true
                    }
                    event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight -> {
                        viewModel.select(1)
                        true
                    }
                    event.type == KeyEventType.KeyUp && (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter) -> {
                        viewModel.openActions()
                        true
                    }
                    else -> false
                }
            },
    ) {
        when {
            state.faces is Load.Loading -> LoadingState(Modifier.fillMaxSize())
            state.faces is Load.Failed -> FaceMessage(stringResource(R.string.error_loading), stringResource(R.string.retry), viewModel::load)
            faces.isNullOrEmpty() -> FaceMessage(stringResource(R.string.people_faces_none))
            else -> FaceEditorOverlay(assetId, media, faces, state.selected)
        }

        // Read the state here, not inside the panel's content: the content is kept while the panel slides out.
        val face = state.face
        val panel = state.panel
        val busy = state.busy
        val pickable = people.without(face?.personId)
        PanelOverlay(visible = panel != FaceEditorViewModel.Panel.NONE && face != null, onDismiss = { viewModel.back() }) {
            if (face != null) {
                Box(Modifier.trapFocus()) {
                    when (panel) {
                        FaceEditorViewModel.Panel.NONE -> Unit
                        FaceEditorViewModel.Panel.ACTIONS -> FaceActionsPanel(
                            face = face,
                            onChoose = viewModel::showPicker,
                            onCreate = viewModel::showNewPerson,
                            onClose = { viewModel.back() },
                        )
                        FaceEditorViewModel.Panel.PICK -> PersonPickerPanel(
                            title = stringResource(R.string.immich_select_person),
                            people = pickable,
                            media = media,
                            onPick = viewModel::assign,
                            onRetry = viewModel::loadPeople,
                        )
                        FaceEditorViewModel.Panel.NEW_PERSON -> NewPersonPanel(
                            busy = busy,
                            onCreate = viewModel::createPerson,
                            onCancel = { viewModel.back() },
                        )
                    }
                }
            }
        }
        PeopleToast(toast, Modifier.align(Alignment.TopCenter).padding(top = 28.dp))
    }
}

/** [this] without the person [personId], who a face already belongs to. */
private fun Load<List<PersonItem>>.without(personId: String?): Load<List<PersonItem>> = when (this) {
    is Load.Loaded -> Load.Loaded(value.filter { it.id != personId })
    else -> this
}

/** A message in the middle of the editor, with a button when there is something to retry. */
@Composable
private fun FaceMessage(message: String, actionLabel: String? = null, onAction: () -> Unit = {}) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text(message, fontSize = 18.sp, color = ImmichColors.TextSecondary)
        if (actionLabel != null) {
            val focus = rememberInitialFocus()
            PanelRow(actionLabel, icon = AppIcons.Restore, onClick = onAction, modifier = Modifier.width(240.dp).focusRequester(focus))
        }
    }
}

@Composable
private fun FaceActionsPanel(face: AssetFace, onChoose: () -> Unit, onCreate: () -> Unit, onClose: () -> Unit) {
    val firstFocus = rememberInitialFocus()
    SidePanel(faceName(face)) {
        PanelRow(stringResource(R.string.immich_select_person), icon = AppIcons.People, onClick = onChoose, modifier = Modifier.focusRequester(firstFocus))
        PanelRow(stringResource(R.string.immich_create_new_person), icon = PeopleIcons.PersonAdd, onClick = onCreate)
        PanelRow(stringResource(R.string.immich_close), icon = AppIcons.Close, onClick = onClose)
    }
}

/** Name a new person for the selected face; OK on the field opens the keyboard, Create makes the person. */
@Composable
private fun NewPersonPanel(busy: Boolean, onCreate: (String) -> Unit, onCancel: () -> Unit) {
    var name by remember { mutableStateOf("") }
    val fieldFocus = rememberInitialFocus()
    SidePanel(stringResource(R.string.immich_create_new_person)) {
        TvTextField(
            label = stringResource(R.string.immich_name),
            value = name,
            onValueChange = { name = it },
            imeAction = ImeAction.Done,
            onImeAction = { if (name.isNotBlank()) onCreate(name) },
            enabled = !busy,
            modifier = Modifier.padding(horizontal = 6.dp).focusRequester(fieldFocus),
        )
        PanelRow(stringResource(R.string.immich_create), icon = AppIcons.Check, onClick = { if (name.isNotBlank()) onCreate(name) })
        PanelRow(stringResource(R.string.immich_cancel), icon = AppIcons.Close, onClick = onCancel)
        if (busy) Spinner(Modifier.padding(start = 12.dp))
    }
}
