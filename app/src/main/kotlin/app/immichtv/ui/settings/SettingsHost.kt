package app.immichtv.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.immichtv.BuildConfig
import app.immichtv.di.AppContainer
import app.immichtv.di.SessionServices
import app.immichtv.slideshow.SlideshowSettingsRepository

/**
 * The settings destination: account, photo grid, slideshow, screensaver, storage and about, all in one screen.
 * Create it in the navigation graph; it owns its view model (scoped to the destination).
 *
 * @param onSignOut called once the user confirmed "Sign Out"; it must end the session (the screen is replaced by the
 * login screen, so there is nothing to navigate to).
 * @param onPreviewScreensaver called for the "Preview" action: show the screensaver's slideshow, whose Back returns here
 * (`ScreensaverSettings.previewRoute()` is the route of the in-app slideshow with the screensaver's photos).
 */
@Composable
fun SettingsHost(
    container: AppContainer,
    services: SessionServices,
    onSignOut: () -> Unit,
    onPreviewScreensaver: () -> Unit,
) {
    val appContext = LocalContext.current.applicationContext
    val viewModel: SettingsViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val session = services.client.session
                SettingsViewModel(
                    account = AccountInfo(
                        userName = session.userName,
                        userEmail = session.userEmail,
                        serverUrl = session.serverUrl,
                        appVersion = BuildConfig.VERSION_NAME,
                    ),
                    capabilities = services.capabilities,
                    appSettings = container.settings,
                    slideshow = SlideshowSettingsRepository.get(appContext),
                    device = AndroidScreensaverDevice(appContext),
                    caches = AndroidImageCaches(appContext, imageLoader = { container.imageLoader }),
                    loadAlbums = { services.repository.albums() },
                )
            }
        },
    )

    val latestSignOut by rememberUpdatedState(onSignOut)
    val latestPreview by rememberUpdatedState(onPreviewScreensaver)
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                SettingsEffect.SignOut -> latestSignOut()
                SettingsEffect.PreviewScreensaver -> latestPreview()
            }
        }
    }

    // The screensaver can be selected outside the app (the system's settings, adb): look again when we come back.
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshSetup()
        onPauseOrDispose { }
    }

    SettingsLayout(viewModel)
}
