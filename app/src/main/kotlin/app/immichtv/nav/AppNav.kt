package app.immichtv.nav

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.immichtv.BuildConfig
import app.immichtv.R
import app.immichtv.core.data.map.GeoPoint
import app.immichtv.di.AppContainer
import app.immichtv.di.SessionServices
import app.immichtv.slideshow.SlideshowRoute
import app.immichtv.slideshow.SlideshowScreen
import app.immichtv.slideshow.SlideshowSettingsRepository
import app.immichtv.ui.albums.AlbumsScreen
import app.immichtv.ui.albums.AlbumsViewModel
import app.immichtv.ui.albums.ServicesGateway
import app.immichtv.ui.common.LoaderViewModel
import app.immichtv.ui.common.SourceViewModel
import app.immichtv.ui.components.TopTab
import app.immichtv.ui.home.HomeScreen
import app.immichtv.ui.home.HomeViewModel
import app.immichtv.ui.library.CollectionScreen
import app.immichtv.ui.library.Collections
import app.immichtv.ui.library.FoldersScreen
import app.immichtv.ui.library.LibraryEntry
import app.immichtv.ui.library.LibraryScreen
import app.immichtv.ui.library.TagsScreen
import app.immichtv.ui.locked.LockedFolderHost
import app.immichtv.ui.login.LoginScreen
import app.immichtv.ui.login.LoginViewModel
import app.immichtv.ui.map.MapScreenHost
import app.immichtv.ui.people.NamePeopleHost
import app.immichtv.ui.people.PeopleScreen
import app.immichtv.ui.people.PeopleScreenHost
import app.immichtv.ui.people.PersonDetailHost
import app.immichtv.ui.photos.TopSourceScreen
import app.immichtv.ui.places.PlacesScreen
import app.immichtv.ui.player.PlayerScreen
import app.immichtv.ui.search.SearchScreen
import app.immichtv.ui.search.SearchViewModel
import app.immichtv.ui.settings.SettingsHost
import app.immichtv.ui.settings.previewRoute
import app.immichtv.ui.sharing.PartnersHost
import app.immichtv.ui.sharing.SharedLinksHost
import app.immichtv.ui.theme.ImmichTvTheme
import app.immichtv.ui.trash.TrashHost
import app.immichtv.ui.viewer.ViewerScreen
import app.immichtv.ui.viewer.ViewerViewModel
import kotlinx.coroutines.launch

/** Shows the login screen while signed out and the main navigation once there is a session. */
@Composable
fun ImmichTvRoot(container: AppContainer) {
    val services by container.services.collectAsStateWithLifecycle()
    ImmichTvTheme {
        Box(modifier = Modifier.fillMaxSize().backKeyGoesBack()) {
            val current = services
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
                key(current) { MainNav(container, current) }
            }
        }
    }
}

/** Zoom level of the map when it opens on a single photo's location (street level of a city). */
private const val PLACE_ZOOM = 13.0

private fun NavController.navigateTab(tab: TopTab) {
    when (tab) {
        TopTab.Home -> popBackStack<HomeRoute>(inclusive = false)
        else -> navigate(tab.route()) {
            popUpTo<HomeRoute> { inclusive = false }
            launchSingleTop = true
        }
    }
}

private fun TopTab.route(): Any = when (this) {
    TopTab.Home -> HomeRoute
    TopTab.Photos -> PhotosRoute
    TopTab.Videos -> VideosRoute
    TopTab.Albums -> AlbumsRoute
    TopTab.People -> PeopleRoute
    TopTab.Places -> PlacesRoute
    TopTab.Library -> LibraryRoute
}

@Composable
fun MainNav(container: AppContainer, services: SessionServices) {
    val nav = rememberNavController()
    val registry = container.sources
    val repo = services.repository
    val columns by container.settings.gridColumns.collectAsStateWithLifecycle()

    val openViewer: (String, Int) -> Unit = { key, index -> nav.navigate(ViewerRoute(key, index)) }
    val onTab: (TopTab) -> Unit = { nav.navigateTab(it) }
    val onSearch: () -> Unit = { nav.navigate(SearchRoute) { launchSingleTop = true } }
    val onSettings: () -> Unit = { nav.navigate(SettingsRoute) { launchSingleTop = true } }

    NavHost(
        navController = nav,
        startDestination = HomeRoute,
        enterTransition = { fadeIn(tween(160)) },
        exitTransition = { fadeOut(tween(120)) },
        popEnterTransition = { fadeIn(tween(160)) },
        popExitTransition = { fadeOut(tween(120)) },
    ) {
        composable<HomeRoute> {
            val viewModel: HomeViewModel = viewModel(factory = viewModelFactory { initializer { HomeViewModel(services) } })
            HomeScreen(
                viewModel = viewModel,
                services = services,
                registry = registry,
                onTab = onTab,
                onSearch = onSearch,
                onSettings = onSettings,
                onOpenViewer = openViewer,
                onPlayMemory = { key -> nav.navigate(SlideshowListRoute(key, 0)) },
                onOpenAlbum = { nav.navigate(CollectionRoute(Collections.ALBUM + it.id, it.name)) },
                onOpenPerson = { nav.navigate(CollectionRoute(Collections.PERSON + it.id, it.name)) },
                onOpenPlace = { nav.navigate(CollectionRoute(Collections.PLACE + it.city, it.city)) },
                onSlideshow = { nav.navigate(SlideshowRoute(SlideshowRoute.Kind.RANDOM)) },
            )
        }

        composable<PhotosRoute> {
            TopSourceScreen(
                tab = TopTab.Photos,
                source = services.mainTimeline,
                services = services,
                registry = registry,
                columns = columns,
                emptyText = stringResource(R.string.photos_empty),
                onRetry = services::refreshTimeline,
                onTab = onTab,
                onSearch = onSearch,
                onSettings = onSettings,
                onOpenViewer = openViewer,
                onSlideshow = { nav.navigate(SlideshowRoute(SlideshowRoute.Kind.TIMELINE)) },
            )
        }

        composable<VideosRoute> {
            val viewModel: SourceViewModel = viewModel(
                factory = viewModelFactory { initializer { SourceViewModel(registry) { scope -> repo.videos("videos:all", scope) } } },
            )
            TopSourceScreen(
                tab = TopTab.Videos,
                source = viewModel.source,
                services = services,
                registry = registry,
                columns = columns,
                emptyText = stringResource(R.string.immich_nothing_here_yet),
                onRetry = viewModel::refresh,
                onTab = onTab,
                onSearch = onSearch,
                onSettings = onSettings,
                onOpenViewer = openViewer,
            )
        }

        composable<AlbumsRoute> {
            val viewModel: AlbumsViewModel = viewModel(
                factory = viewModelFactory { initializer { AlbumsViewModel(ServicesGateway(services)) } },
            )
            val state by viewModel.state.collectAsStateWithLifecycle()
            AlbumsScreen(
                state = state,
                media = services.media,
                onRetry = viewModel::reload,
                onTab = onTab,
                onSearch = onSearch,
                onSettings = onSettings,
                onOpenAlbum = { nav.navigate(CollectionRoute(Collections.ALBUM + it.id, it.name)) },
                services = services,
                onAlbumCreated = { nav.navigate(CollectionRoute(Collections.ALBUM + it.id, it.name)) },
                canCreate = BuildConfig.MANAGE_ENABLED,
            )
        }

        composable<PeopleRoute> {
            if (BuildConfig.MANAGE_ENABLED) {
                PeopleScreenHost(
                    services = services,
                    onTab = onTab,
                    onSearch = onSearch,
                    onSettings = onSettings,
                    onOpenPerson = { nav.navigate(CollectionRoute(Collections.PERSON + it.id, it.name.ifBlank { "?" })) },
                    onNamePeople = { nav.navigate(NamePeopleRoute) },
                )
            } else {
                // View-only: the plain list of everyone who is not hidden, without the options and naming flow.
                val viewModel: LoaderViewModel<List<app.immichtv.core.data.PersonItem>> = viewModel(
                    factory = viewModelFactory { initializer { LoaderViewModel { repo.allPeople(withHidden = false) } } },
                )
                val state by viewModel.state.collectAsStateWithLifecycle()
                PeopleScreen(
                    state = state,
                    media = services.media,
                    onRetry = viewModel::reload,
                    onTab = onTab,
                    onSearch = onSearch,
                    onSettings = onSettings,
                    onOpenPerson = { nav.navigate(CollectionRoute(Collections.PERSON + it.id, it.name.ifBlank { "?" })) },
                )
            }
        }

        if (BuildConfig.MANAGE_ENABLED) {
            composable<NamePeopleRoute> {
                NamePeopleHost(services = services, onClose = { nav.popBackStack() })
            }
        }

        composable<PlacesRoute> {
            val viewModel: LoaderViewModel<List<app.immichtv.core.data.PlaceItem>> = viewModel(
                factory = viewModelFactory { initializer { LoaderViewModel { repo.places() } } },
            )
            val state by viewModel.state.collectAsStateWithLifecycle()
            PlacesScreen(
                state = state,
                media = services.media,
                onRetry = viewModel::reload,
                onTab = onTab,
                onSearch = onSearch,
                onSettings = onSettings,
                onOpenPlace = { nav.navigate(CollectionRoute(Collections.PLACE + it.city, it.city)) },
            )
        }

        composable<LibraryRoute> {
            val capabilities by services.capabilities.collectAsStateWithLifecycle()
            LibraryScreen(
                onTab = onTab,
                onSearch = onSearch,
                onSettings = onSettings,
                showMap = BuildConfig.MAP_ENABLED && capabilities.map,
                manage = BuildConfig.MANAGE_ENABLED,
                onOpen = { entry ->
                    when (entry) {
                        LibraryEntry.Favorites -> nav.navigate(CollectionRoute(Collections.FAVORITES, entry.id))
                        LibraryEntry.RecentlyAdded -> nav.navigate(CollectionRoute(Collections.RECENT, entry.id))
                        LibraryEntry.Archive -> nav.navigate(CollectionRoute(Collections.ARCHIVE, entry.id))
                        LibraryEntry.Trash -> nav.navigate(CollectionRoute(Collections.TRASH, entry.id))
                        LibraryEntry.Folders -> nav.navigate(FolderRoute(""))
                        LibraryEntry.Tags -> nav.navigate(TagsRoute)
                        LibraryEntry.LockedFolder -> nav.navigate(LockedFolderRoute)
                        LibraryEntry.SharedLinks -> nav.navigate(SharedLinksRoute)
                        LibraryEntry.Partners -> nav.navigate(PartnersRoute)
                        LibraryEntry.Map -> nav.navigate(MapRoute())
                        LibraryEntry.Slideshow -> nav.navigate(SlideshowRoute(SlideshowRoute.Kind.RANDOM))
                    }
                },
            )
        }

        composable<LockedFolderRoute> {
            LockedFolderHost(
                services = services,
                registry = registry,
                columns = columns,
                onOpenViewer = openViewer,
                onSlideshow = { key -> nav.navigate(SlideshowListRoute(key, 0)) },
            )
        }

        if (BuildConfig.MANAGE_ENABLED) {
            composable<SharedLinksRoute> { SharedLinksHost(services) }

            composable<PartnersRoute> { PartnersHost(services) }
        }

        // A SurfaceView does not follow its parent's alpha, so the map must not be faded in or out.
        composable<MapRoute>(
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
        ) { entry ->
            val route = entry.toRoute<MapRoute>()
            val center = if (route.latitude != null && route.longitude != null) GeoPoint(route.latitude, route.longitude) else null
            MapScreenHost(
                client = services.client,
                initialCenter = center,
                initialZoom = if (center != null) PLACE_ZOOM else null,
                onOpenArea = { bbox, title -> nav.navigate(CollectionRoute(Collections.AREA + bbox, title)) },
                onClose = { nav.popBackStack() },
            )
        }

        composable<CollectionRoute> { entry ->
            val route = entry.toRoute<CollectionRoute>()
            val viewModel: SourceViewModel = viewModel(
                factory = viewModelFactory { initializer { SourceViewModel(registry) { scope -> Collections.source(route.kind, repo, scope) } } },
            )
            val personId = route.kind.takeIf { it.startsWith(Collections.PERSON) }?.removePrefix(Collections.PERSON)
            val title = LibraryEntry.fromId(route.title)?.let { stringResource(it.label) }
                // An unnamed person is passed as "?".
                ?: if (personId != null && route.title == "?") stringResource(R.string.immich_unknown) else route.title
            val emptyText = when (route.kind) {
                Collections.FAVORITES -> stringResource(R.string.immich_no_favorites_message)
                Collections.ARCHIVE -> stringResource(R.string.immich_no_archived_assets_message)
                Collections.TRASH -> stringResource(R.string.immich_trash_no_results_message)
                else -> stringResource(R.string.immich_nothing_here_yet)
            }
            val screen: @Composable (String, String?, (@Composable () -> Unit)?) -> Unit = { screenTitle, subtitle, actions ->
                CollectionScreen(
                    title = screenTitle,
                    emptyText = emptyText,
                    source = viewModel.source,
                    onRetry = viewModel::refresh,
                    services = services,
                    registry = registry,
                    columns = columns,
                    onOpenViewer = openViewer,
                    subtitleFallback = subtitle,
                    onSlideshow = if (route.kind == Collections.TRASH) null else {
                        { nav.navigate(SlideshowListRoute(viewModel.source.key, 0)) }
                    },
                    albumId = route.kind.takeIf { BuildConfig.MANAGE_ENABLED && it.startsWith(Collections.ALBUM) }
                        ?.removePrefix(Collections.ALBUM),
                    onAlbumGone = { nav.popBackStack() },
                    headerActions = actions,
                )
            }
            if (BuildConfig.MANAGE_ENABLED && route.kind == Collections.TRASH) {
                TrashHost(
                    services = services,
                    source = viewModel.source,
                    registry = registry,
                    columns = columns,
                    onOpenViewer = openViewer,
                    onRetry = viewModel::refresh,
                )
            } else if (BuildConfig.MANAGE_ENABLED && personId != null) {
                PersonDetailHost(
                    personId = personId,
                    fallbackTitle = title,
                    services = services,
                    // A merged person no longer exists: continue with the person they were merged into.
                    onMerged = { target ->
                        nav.navigate(CollectionRoute(Collections.PERSON + target.id, target.name.ifBlank { "?" })) {
                            popUpTo<CollectionRoute> { inclusive = true }
                        }
                    },
                ) { personTitle, subtitle, actions -> screen(personTitle, subtitle, actions) }
            } else {
                screen(title, null, null)
            }
        }

        composable<TagsRoute> {
            val viewModel: LoaderViewModel<List<app.immichtv.core.data.TagItem>> = viewModel(
                factory = viewModelFactory { initializer { LoaderViewModel { repo.tags().sortedBy { it.value.lowercase() } } } },
            )
            val state by viewModel.state.collectAsStateWithLifecycle()
            TagsScreen(
                state = state,
                onRetry = viewModel::reload,
                onOpenTag = { nav.navigate(CollectionRoute(Collections.TAG + it.id, it.value)) },
            )
        }

        composable<FolderRoute> { entry ->
            val route = entry.toRoute<FolderRoute>()
            val viewModel: LoaderViewModel<List<String>> = viewModel(
                factory = viewModelFactory { initializer { LoaderViewModel { services.folderPaths() } } },
            )
            val state by viewModel.state.collectAsStateWithLifecycle()
            FoldersScreen(
                path = route.path,
                state = state,
                onRetry = viewModel::reload,
                onOpenFolder = { nav.navigate(FolderRoute(it)) },
                onOpenFolderPhotos = { nav.navigate(CollectionRoute(Collections.FOLDER + it, it.substringAfterLast('/'))) },
            )
        }

        composable<SearchRoute> {
            val viewModel: SearchViewModel = viewModel(
                factory = viewModelFactory { initializer { SearchViewModel(services, registry, container.settings) } },
            )
            SearchScreen(
                viewModel = viewModel,
                services = services,
                registry = registry,
                settings = container.settings,
                columns = columns,
                onTab = onTab,
                onSettings = onSettings,
                onOpenViewer = openViewer,
            )
        }

        composable<SettingsRoute> {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            val context = LocalContext.current
            SettingsHost(
                container = container,
                services = services,
                onSignOut = { scope.launch { container.auth.logout() } },
                onPreviewScreensaver = { nav.navigate(SlideshowSettingsRepository.get(context).screensaver.value.previewRoute()) },
            )
        }

        composable<ViewerRoute> { entry ->
            val route = entry.toRoute<ViewerRoute>()
            val source = registry.get(route.sourceKey)
            val fullQuality by container.settings.fullQualityPhotos.collectAsStateWithLifecycle()
            if (source == null) {
                LaunchedEffect(Unit) { nav.popBackStack() }
            } else {
                val viewModel: ViewerViewModel = viewModel(
                    factory = viewModelFactory { initializer { ViewerViewModel(route.sourceKey, source, services, registry) } },
                )
                ViewerScreen(
                    viewModel = viewModel,
                    media = services.media,
                    startIndex = route.index,
                    fullQuality = fullQuality,
                    onIndexChanged = { registry.setLastIndex(route.sourceKey, it) },
                    onPlayVideo = { assetId, vertical -> nav.navigate(PlayerRoute(assetId, vertical)) },
                    onOpenPerson = { nav.navigate(CollectionRoute(Collections.PERSON + it.id, it.name.ifBlank { "?" })) },
                    onOpenAlbum = { nav.navigate(CollectionRoute(Collections.ALBUM + it.id, it.name)) },
                    onClose = { nav.popBackStack() },
                    onStartSlideshow = { index -> nav.navigate(SlideshowListRoute(route.sourceKey, index)) },
                    onOpenSource = openViewer,
                    onShowOnMap = if (BuildConfig.MAP_ENABLED) {
                        { latitude, longitude -> nav.navigate(MapRoute(latitude, longitude)) }
                    } else {
                        null
                    },
                )
            }
        }

        composable<PlayerRoute> { entry ->
            val route = entry.toRoute<PlayerRoute>()
            val compatVideo by container.settings.compatVideo.collectAsStateWithLifecycle()
            PlayerScreen(
                sources = listOf(services.media.videoPlayback(route.assetId), services.media.hlsPlaylist(route.assetId)),
                okHttp = container.okHttp,
                textureView = route.vertical || compatVideo,
            )
        }

        composable<SlideshowRoute> { entry ->
            val route = entry.toRoute<SlideshowRoute>()
            SlideshowScreen(route.toSource(), container, route.startIndex, onExit = { nav.popBackStack() })
        }

        composable<SlideshowListRoute> { entry ->
            val route = entry.toRoute<SlideshowListRoute>()
            val target = remember(route) { slideshowTargetFor(route.sourceKey, registry.get(route.sourceKey), route.startIndex) }
            if (target == null) {
                LaunchedEffect(Unit) { nav.popBackStack() }
            } else {
                SlideshowScreen(target.source, container, target.startIndex, onExit = { nav.popBackStack() })
            }
        }
    }
}
