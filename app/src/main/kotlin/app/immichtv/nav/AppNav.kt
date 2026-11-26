package app.immichtv.nav

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.immichtv.core.data.ImmichClient
import app.immichtv.di.AppContainer
import app.immichtv.ui.login.LoginScreen
import app.immichtv.ui.login.LoginViewModel
import app.immichtv.ui.photos.PhotosScreen
import app.immichtv.ui.photos.PhotosViewModel
import app.immichtv.ui.player.PlayerScreen
import app.immichtv.ui.theme.ImmichTvTheme
import app.immichtv.ui.viewer.ViewerScreen

/** Shows the login screen while signed out and the main navigation once there is a session. */
@Composable
fun ImmichTvRoot(container: AppContainer) {
    val client by container.client.collectAsStateWithLifecycle()
    ImmichTvTheme {
        val current = client
        if (current == null) {
            val viewModel: LoginViewModel = viewModel(
                factory = viewModelFactory { initializer { LoginViewModel(container.auth, container.sessionStore) } },
            )
            val state by viewModel.state.collectAsStateWithLifecycle()
            LoginScreen(
                state = state,
                onServerChange = viewModel::onServerChange,
                onEmailChange = viewModel::onEmailChange,
                onPasswordChange = viewModel::onPasswordChange,
                onSignIn = viewModel::signIn,
                onTryDemo = viewModel::tryDemo,
            )
        } else {
            androidx.compose.runtime.key(current.session) { MainNav(container, current) }
        }
    }
}

@Composable
fun MainNav(container: AppContainer, client: ImmichClient) {
    val nav = rememberNavController()
    NavHost(
        navController = nav,
        startDestination = PhotosRoute,
        enterTransition = { fadeIn(tween(160)) },
        exitTransition = { fadeOut(tween(120)) },
        popEnterTransition = { fadeIn(tween(160)) },
        popExitTransition = { fadeOut(tween(120)) },
    ) {
        composable<PhotosRoute> {
            val viewModel: PhotosViewModel = viewModel(
                factory = viewModelFactory { initializer { PhotosViewModel(client, container.sources) } },
            )
            PhotosScreen(
                viewModel = viewModel,
                registry = container.sources,
                onOpenViewer = { key, index -> nav.navigate(ViewerRoute(key, index)) },
            )
        }
        composable<ViewerRoute> { entry ->
            val route = entry.toRoute<ViewerRoute>()
            val source = container.sources.get(route.sourceKey)
            if (source == null) {
                LaunchedEffect(Unit) { nav.popBackStack() }
            } else {
                ViewerScreen(
                    source = source,
                    media = client.media,
                    startIndex = route.index,
                    onIndexChanged = { container.sources.setLastIndex(route.sourceKey, it) },
                    onPlayVideo = { assetId -> nav.navigate(PlayerRoute(assetId)) },
                )
            }
        }
        composable<PlayerRoute> { entry ->
            val route = entry.toRoute<PlayerRoute>()
            PlayerScreen(
                sources = listOf(client.media.videoPlayback(route.assetId), client.media.hlsPlaylist(route.assetId)),
                okHttp = container.okHttp,
            )
        }
    }
}
