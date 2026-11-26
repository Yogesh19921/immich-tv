package app.immichtv.ui.people

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.media.MediaUrls
import app.immichtv.di.SessionServices
import app.immichtv.di.SessionServices.DataKind
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.LoadingState
import app.immichtv.ui.components.PanelRow
import app.immichtv.ui.components.SidePanel
import app.immichtv.ui.components.rememberInitialFocus
import app.immichtv.ui.theme.ImmichColors
import app.immichtv.ui.viewer.resolve
import coil3.SingletonImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val DONE_SHOWN_MS = 1_400L

/**
 * "Use as person photo": makes this photo's face the picture of a person. It finds the people the server recognised in
 * the photo; with one person, or with [preferredPersonId] (whose photos are being viewed) among them, nobody has to be
 * chosen, otherwise the panel lists them. Closes itself a moment after the picture was changed.
 *
 * It is a plain side panel, like the viewer's other panels, and shows its errors inside.
 *
 * @param assetId the photo
 * @param preferredPersonId the person whose photos the viewer was opened from, if any
 */
@Composable
fun PersonPhotoPanel(
    assetId: String,
    services: SessionServices,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    preferredPersonId: String? = null,
) {
    val session = rememberSaveable { System.nanoTime() }
    val viewModel: PersonPhotoViewModel = viewModel(
        key = "photo:$assetId:$session",
        factory = viewModelFactory {
            initializer {
                PersonPhotoViewModel(
                    assetId = assetId,
                    preferredPersonId = preferredPersonId,
                    gateway = ImmichPeopleGateway(services.repository, services.actions),
                    notifyChanged = { services.notifyChanged(DataKind.PEOPLE) },
                )
            }
        },
    )
    PersonPhotoContent(viewModel, services.media, onClose, modifier)
}

/** [PersonPhotoPanel] once the view model exists. */
@Composable
internal fun PersonPhotoContent(
    viewModel: PersonPhotoViewModel,
    media: MediaUrls,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val problem by rememberToast(viewModel.messages)
    val context = LocalContext.current

    LaunchedEffect(state) {
        val done = state as? PersonPhotoViewModel.State.Done ?: return@LaunchedEffect
        // Whoever shows the old picture (the home row, the People tab) fetches the new one next time.
        withContext(Dispatchers.IO) { evictPersonPicture(context, media.personThumbnail(done.person.id)) }
        delay(DONE_SHOWN_MS)
        onClose()
    }

    SidePanel(stringResource(R.string.people_use_as_photo), modifier.trapFocus()) {
        problem?.let { Text(it.resolve(), fontSize = 14.sp, color = ImmichColors.Error, modifier = Modifier.padding(horizontal = 6.dp)) }
        when (val current = state) {
            PersonPhotoViewModel.State.Loading -> FocusHolder { LoadingState() }
            is PersonPhotoViewModel.State.Saving -> FocusHolder { LoadingState() }
            PersonPhotoViewModel.State.Failed -> {
                val retryFocus = rememberInitialFocus()
                Text(stringResource(R.string.error_loading), fontSize = 15.sp, color = ImmichColors.TextSecondary, modifier = Modifier.padding(horizontal = 6.dp))
                PanelRow(stringResource(R.string.retry), icon = AppIcons.Restore, onClick = viewModel::load, modifier = Modifier.focusRequester(retryFocus))
            }
            PersonPhotoViewModel.State.NoPeople -> FocusHolder {
                Text(stringResource(R.string.people_photo_nobody), fontSize = 15.sp, color = ImmichColors.TextSecondary)
            }
            is PersonPhotoViewModel.State.Choose -> {
                val firstFocus = rememberInitialFocus()
                Text(stringResource(R.string.people_photo_whose), fontSize = 14.sp, color = ImmichColors.TextSecondary, modifier = Modifier.padding(horizontal = 6.dp))
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(current.people, key = { _, person -> person.id }) { index, person ->
                        PersonRow(
                            person = person,
                            media = media,
                            onClick = { viewModel.use(person) },
                            modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        )
                    }
                }
            }
            is PersonPhotoViewModel.State.Done -> FocusHolder {
                Text(
                    if (current.person.name.isBlank()) stringResource(R.string.people_msg_photo_updated_generic)
                    else stringResource(R.string.people_msg_photo_updated, current.person.name),
                    fontSize = 16.sp,
                    color = ImmichColors.TextPrimary,
                )
            }
        }
    }
}

/**
 * Forgets the cached copies of the picture at [url], so that the next time it is shown it is fetched again. The image
 * loader keeps pictures for as long as the server allows (a day), which would hide a changed person picture.
 */
internal fun evictPersonPicture(context: Context, url: String) {
    val loader = SingletonImageLoader.get(context)
    loader.memoryCache?.let { cache -> cache.keys.filter { it.key == url }.forEach { cache.remove(it) } }
    loader.diskCache?.remove(url)
}
