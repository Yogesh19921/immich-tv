package app.immichtv.ui.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.R
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.ServerCapabilities
import app.immichtv.di.AppSettings
import app.immichtv.slideshow.ScreensaverSettings
import app.immichtv.slideshow.ScreensaverSourceType
import app.immichtv.slideshow.SlideshowSettings
import app.immichtv.slideshow.SlideshowSettingsRepository
import app.immichtv.slideshow.TransitionSpeed
import app.immichtv.ui.common.Load
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the settings screen shows: the open category with its rows, and the open panel. */
data class SettingsUiState(
    val category: SettingsCategory,
    val rows: List<SettingsRow>,
    val panel: SettingsPanel = SettingsPanel.None,
    /** Sign-out was confirmed and is under way (the server is told before the session is dropped). */
    val signingOut: Boolean = false,
    /** The album the screensaver plays when its source is an album, for the album panel to tick. */
    val albumId: String? = null,
)

/**
 * The logic behind the settings screen: which category is open, the rows of that category (derived from the settings
 * repositories, so a change made anywhere shows up at once), and what Select, Left/Right and the panels do to them.
 * The settings themselves are stored by [AppSettings] and [SlideshowSettingsRepository].
 */
class SettingsViewModel(
    private val account: AccountInfo,
    private val capabilities: StateFlow<ServerCapabilities>,
    private val appSettings: AppSettings,
    private val slideshow: SlideshowSettingsRepository,
    private val device: ScreensaverDevice,
    private val caches: ImageCaches,
    private val loadAlbums: suspend () -> List<AlbumItem>,
) : ViewModel() {

    private data class Local(
        val category: SettingsCategory = SettingsCategory.ACCOUNT,
        val panel: SettingsPanel = SettingsPanel.None,
        val setup: ScreensaverStatus,
        val cache: CacheState = CacheState(),
        val signingOut: Boolean = false,
    )

    private data class PhotoValues(
        val columns: Int,
        val fullQuality: Boolean,
        val partners: Boolean,
        val compatVideo: Boolean,
        val recentSearches: Int,
    )

    private data class PlaybackValues(
        val slideshow: SlideshowSettings,
        val screensaver: ScreensaverSettings,
        val capabilities: ServerCapabilities,
    )

    private val local = MutableStateFlow(Local(setup = device.status()))

    private fun uiState(local: Local, photos: PhotoValues, playback: PlaybackValues): SettingsUiState {
        val inputs = SettingsInputs(
            account = account,
            setup = local.setup,
            capabilities = playback.capabilities,
            gridColumns = photos.columns,
            fullQuality = photos.fullQuality,
            showPartners = photos.partners,
            compatVideo = photos.compatVideo,
            slideshow = playback.slideshow,
            screensaver = playback.screensaver,
            cache = local.cache,
            recentSearches = photos.recentSearches,
        )
        return SettingsUiState(local.category, SettingsRows.build(local.category, inputs), local.panel, local.signingOut, playback.screensaver.albumId)
    }

    private fun photoValues() = PhotoValues(
        appSettings.gridColumns.value,
        appSettings.fullQualityPhotos.value,
        appSettings.showPartnerPhotos.value,
        appSettings.compatVideo.value,
        appSettings.recentSearches.value.size,
    )

    private fun playbackValues() = PlaybackValues(slideshow.slideshow.value, slideshow.screensaver.value, capabilities.value)

    val state: StateFlow<SettingsUiState> = combine(
        local,
        combine(
            appSettings.gridColumns,
            appSettings.fullQualityPhotos,
            appSettings.showPartnerPhotos,
            appSettings.compatVideo,
            appSettings.recentSearches,
        ) { columns, quality, partners, compat, searches ->
            PhotoValues(columns, quality, partners, compat, searches.size)
        },
        combine(slideshow.slideshow, slideshow.screensaver, capabilities) { app, saver, server -> PlaybackValues(app, saver, server) },
    ) { l, photos, playback -> uiState(l, photos, playback) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, uiState(local.value, photoValues(), playbackValues()))

    private val _albums = MutableStateFlow<Load<List<AlbumItem>>>(Load.Loading)

    /** The albums the screensaver can show, for the album panel; alphabetical. */
    val albums: StateFlow<Load<List<AlbumItem>>> = _albums.asStateFlow()
    private var albumsJob: Job? = null

    private val _messages = MutableSharedFlow<SettingsText>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Short confirmations and errors to show as a toast. */
    val messages: SharedFlow<SettingsText> = _messages.asSharedFlow()

    private val _effects = Channel<SettingsEffect>(Channel.BUFFERED)

    /** Things only the host can do: leave for the preview, sign out. */
    val effects: Flow<SettingsEffect> = _effects.receiveAsFlow()

    private var usageJob: Job? = null

    // ---- Focus memory (UI bookkeeping that has to outlive the composition, e.g. while the preview is open) ----

    private val lastRow = HashMap<SettingsCategory, RowId>()

    /** Whether focus was in the pane (true) or in the category list (false) when it was last seen. */
    var paneHadFocus: Boolean = false
        private set

    /** A category took focus: the pane shows it. */
    fun onCategoryFocused(category: SettingsCategory) {
        paneHadFocus = false
        if (local.value.category == category) return
        local.update { it.copy(category = category) }
        categoryShown(category)
    }

    fun onRowFocused(row: RowId) {
        paneHadFocus = true
        lastRow[local.value.category] = row
    }

    /** Where focus goes when it enters the pane: the row it left last time, else the first row it can stop on. */
    fun entryRow(): RowId? {
        val current = state.value
        val stops = current.rows.filter { it.focusable }.map { it.id }
        return lastRow[current.category]?.takeIf { it in stops } ?: stops.firstOrNull()
    }

    // ---- Categories ------------------------------------------------------------------------

    private fun categoryShown(category: SettingsCategory) {
        when (category) {
            SettingsCategory.SCREENSAVER -> refreshSetup()
            SettingsCategory.STORAGE -> refreshCacheUsage()
            else -> Unit
        }
    }

    /** Re-reads what the system says about the screensaver (it changes outside the app, e.g. over adb). */
    fun refreshSetup() {
        local.update { it.copy(setup = device.status()) }
    }

    fun refreshCacheUsage() {
        usageJob?.cancel()
        usageJob = viewModelScope.launch {
            val usage = attempt("Measuring the image caches") { caches.usage() } ?: return@launch
            local.update { it.copy(cache = it.cache.copy(usage = usage)) }
        }
    }

    // ---- Keys ------------------------------------------------------------------------------

    /** Select on a row. */
    fun activate(id: RowId) {
        when (val row = state.value.rows.firstOrNull { it.id == id }) {
            is SettingsRow.Toggle -> if (row.enabled) toggle(id)
            is SettingsRow.Choice -> openPanel(SettingsPanel.Choices(id))
            is SettingsRow.Action -> if (row.enabled && !row.busy) perform(id)
            else -> Unit
        }
    }

    /** A press on a stepper or choice row: towards the category list (-1, Left) or away from it (+1, Right). */
    fun adjust(id: RowId, direction: Int) {
        when {
            id == RowId.GRID_COLUMNS -> appSettings.setGridColumns(appSettings.gridColumns.value + direction)
            id == RowId.SAVER_SOURCE -> {
                val current = slideshow.screensaver.value.source
                ScreensaverSourceType.entries.getOrNull(current.ordinal + direction)?.let(::setSource)
            }
            id.field == PlaybackField.INTERVAL -> updatePlayback(id) { it.copy(intervalSeconds = IntervalSteps.step(it.intervalSeconds, direction)) }
            id.field == PlaybackField.TRANSITION -> updatePlayback(id) { s ->
                s.copy(transition = TransitionSpeed.entries.getOrNull(s.transition.ordinal + direction) ?: s.transition)
            }
        }
    }

    /** An option picked in the choices panel. */
    fun choose(id: RowId, index: Int) {
        when {
            id == RowId.SAVER_SOURCE -> ScreensaverSourceType.entries.getOrNull(index)?.let(::setSource)
            id.field == PlaybackField.TRANSITION -> TransitionSpeed.entries.getOrNull(index)?.let { speed ->
                updatePlayback(id) { it.copy(transition = speed) }
            }
        }
        dismissPanel()
    }

    private fun toggle(id: RowId) {
        when (id) {
            RowId.FULL_QUALITY -> appSettings.setFullQualityPhotos(!appSettings.fullQualityPhotos.value)
            RowId.SHOW_PARTNERS -> appSettings.setShowPartnerPhotos(!appSettings.showPartnerPhotos.value)
            RowId.COMPAT_VIDEO -> appSettings.setCompatVideo(!appSettings.compatVideo.value)
            else -> id.field?.let { field -> updatePlayback(id) { it.toggled(field) } }
        }
    }

    private fun updatePlayback(id: RowId, change: (SlideshowSettings) -> SlideshowSettings) {
        when (id.profile) {
            PlaybackProfile.SLIDESHOW -> slideshow.updateSlideshow(change)
            PlaybackProfile.SCREENSAVER -> slideshow.updateScreensaver { it.copy(playback = change(it.playback)) }
            null -> Unit
        }
    }

    private fun setSource(type: ScreensaverSourceType) {
        slideshow.updateScreensaver { it.copy(source = type) }
    }

    private fun perform(id: RowId) {
        when (id) {
            RowId.SIGN_OUT -> openPanel(SettingsPanel.ConfirmSignOut)
            RowId.SAVER_ALBUM -> openAlbumPicker()
            RowId.SAVER_SELECT -> selectScreensaver()
            RowId.SAVER_SYSTEM_SETTINGS -> {
                if (!device.openSystemSettings()) say(res(R.string.settings_saver_no_system_settings))
            }
            RowId.SAVER_PREVIEW -> _effects.trySend(SettingsEffect.PreviewScreensaver)
            RowId.CLEAR_CACHE -> clearImageCache()
            RowId.CLEAR_SEARCHES -> {
                appSettings.clearRecentSearches()
                say(res(R.string.settings_searches_cleared))
            }
            RowId.LICENSES -> openPanel(SettingsPanel.Licenses)
            else -> Unit
        }
    }

    // ---- Panels ----------------------------------------------------------------------------

    private fun openPanel(panel: SettingsPanel) {
        local.update { it.copy(panel = panel) }
    }

    fun dismissPanel() {
        local.update { it.copy(panel = SettingsPanel.None) }
    }

    private fun openAlbumPicker() {
        if (_albums.value !is Load.Loaded) reloadAlbums()
        openPanel(SettingsPanel.Albums)
    }

    fun reloadAlbums() {
        albumsJob?.cancel()
        _albums.value = Load.Loading
        albumsJob = viewModelScope.launch {
            val albums = attempt("Loading the albums") { loadAlbums() }
            _albums.value = if (albums == null) Load.Failed else Load.Loaded(albums.sortedBy { it.name.lowercase() })
        }
    }

    /** The screensaver plays this album from now on. */
    fun pickAlbum(album: AlbumItem) {
        slideshow.updateScreensaver { it.copy(source = ScreensaverSourceType.ALBUM, albumId = album.id, albumName = album.name) }
        dismissPanel()
    }

    /** The user confirmed in the sign-out panel. Only the first confirmation counts. */
    fun confirmSignOut() {
        if (local.value.signingOut) return
        local.update { it.copy(signingOut = true) }
        _effects.trySend(SettingsEffect.SignOut)
    }

    // ---- Screensaver and storage actions ---------------------------------------------------

    private fun selectScreensaver() {
        val selected = device.trySelect()
        refreshSetup()
        say(res(if (selected) R.string.settings_saver_selected_ok else R.string.settings_saver_select_failed))
    }

    private fun clearImageCache() {
        if (local.value.cache.clearing) return
        local.update { it.copy(cache = it.cache.copy(clearing = true)) }
        viewModelScope.launch {
            val outcome = attempt("Clearing the image caches") {
                val before = caches.usage().totalBytes
                caches.clear()
                val after = caches.usage()
                after to (before - after.totalBytes).coerceAtLeast(0L)
            }
            local.update { it.copy(cache = CacheState(outcome?.first ?: it.cache.usage, clearing = false)) }
            say(
                if (outcome == null) {
                    res(R.string.immich_advanced_settings_clear_image_cache_error)
                } else {
                    res(R.string.immich_advanced_settings_clear_image_cache_success, ByteFormat.format(outcome.second))
                },
            )
        }
    }

    private fun say(text: SettingsText) {
        _messages.tryEmit(text)
    }

    /** Runs [block]; a failure is logged and gives null (cancellation is passed on). */
    private suspend fun <T> attempt(what: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "$what failed", e)
        null
    }

    private companion object {
        const val TAG = "SettingsViewModel"
    }
}

/** [field] flipped; the fields that are not on/off switches are left alone. */
internal fun SlideshowSettings.toggled(field: PlaybackField): SlideshowSettings = when (field) {
    PlaybackField.SHUFFLE -> copy(shuffle = !shuffle)
    PlaybackField.VIDEOS -> copy(includeVideos = !includeVideos)
    PlaybackField.SOUND -> copy(playVideoSound = !playVideoSound)
    PlaybackField.KEN_BURNS -> copy(kenBurns = !kenBurns)
    PlaybackField.OVERLAY -> copy(showOverlay = !showOverlay)
    PlaybackField.LOW_MEMORY -> copy(lowMemory = !lowMemory)
    PlaybackField.INTERVAL, PlaybackField.TRANSITION -> this
}
