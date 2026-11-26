package app.immichtv.ui.locked

import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.core.data.AssetSource
import app.immichtv.core.data.StaticAssetSource
import app.immichtv.core.data.actions.AuthState
import app.immichtv.core.data.actions.ImmichActions
import app.immichtv.di.AssetSourceRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the locked folder needs from the server; [ImmichActions] in the app, fakes in tests. */
interface LockedFolderBackend {
    suspend fun authStatus(): AuthState

    /** False when the server refused the PIN. */
    suspend fun unlockWithPin(pin: String): Boolean

    suspend fun setupPinCode(pin: String)

    suspend fun lock()
}

/** The locked folder backend of a signed-in session. */
class ActionsLockedFolderBackend(private val actions: ImmichActions) : LockedFolderBackend {
    override suspend fun authStatus(): AuthState = actions.authStatus()

    override suspend fun unlockWithPin(pin: String): Boolean = actions.unlockWithPin(pin)

    override suspend fun setupPinCode(pin: String) = actions.setupPinCode(pin)

    override suspend fun lock() = actions.lock()
}

/** What the PIN pad is asking for. */
enum class PadMode {
    /** The user has a PIN: enter it to open the folder. */
    UNLOCK,

    /** The user has no PIN yet: choose one. */
    CREATE,

    /** The chosen PIN is entered a second time. */
    CONFIRM,
}

/** Why the last PIN entry was not accepted. */
enum class PadError { WRONG_PIN, MISMATCH, SETUP_FAILED, CONNECTION }

/** What the locked folder screen shows. */
sealed interface LockedFolderState {
    /** Asking the server whether the folder is open and whether there is a PIN. */
    data object Loading : LockedFolderState

    /** The server could not be asked (offline, server error). */
    data object Failed : LockedFolderState

    /** The user has no PIN and this build cannot set one up (the view-only build): it has to be done in the Immich app. */
    data object NoPin : LockedFolderState

    /** The PIN pad. [busy] while the server checks what was entered. */
    data class Pad(
        val mode: PadMode,
        val entry: PinEntry = PinEntry(),
        val error: PadError? = null,
        val busy: Boolean = false,
    ) : LockedFolderState

    /** The folder is open: [source] lists its photos (registered for the viewer under the locked folder's key). */
    data class Unlocked(val source: AssetSource) : LockedFolderState
}

/**
 * The locked folder: asks the server where things stand, runs the PIN pad (unlocking, or choosing a PIN first when the
 * user has none) and, once open, owns the list of locked photos.
 *
 * The folder is closed again when the user presses Lock, when the view model goes away (the screen was left), when the
 * activity stops ([lockWhenStopped]) and when the server's session window ran out: the server keeps it open for 15
 * minutes and renews the window when it is used in the last 5, so the view model looks at it once the window is over and
 * then every 5 minutes. It never asks more often because a request would renew the window itself.
 *
 * @param newSource creates the list of locked photos; it is registered in [registry] under its own key for the viewer.
 * @param detachedScope runs the request that closes the folder after [viewModelScope] is gone.
 * @param canSetUpPin false in the view-only build: a user without a PIN then sees [LockedFolderState.NoPin] instead of
 *   the pad that would create one.
 */
class LockedFolderViewModel(
    private val backend: LockedFolderBackend,
    private val registry: AssetSourceRegistry,
    private val newSource: (CoroutineScope) -> AssetSource,
    private val detachedScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val canSetUpPin: Boolean = true,
) : ViewModel() {

    private val _state = MutableStateFlow<LockedFolderState>(LockedFolderState.Loading)
    val state: StateFlow<LockedFolderState> = _state.asStateFlow()

    private var source: AssetSource? = null
    private var firstPin: String? = null
    private var loadJob: Job? = null
    private var watchJob: Job? = null
    private var stopWatch: Pair<Lifecycle, LifecycleEventObserver>? = null

    init {
        load()
    }

    /** Asks the server where things stand and shows what fits: the folder, the PIN pad or the error. */
    fun load() {
        loadJob?.cancel()
        _state.value = LockedFolderState.Loading
        loadJob = viewModelScope.launch {
            val status = try {
                backend.authStatus()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Reading the locked folder status failed", e)
                _state.value = LockedFolderState.Failed
                return@launch
            }
            show(status)
        }
    }

    private fun show(status: AuthState) {
        firstPin = null
        when {
            status.isElevated -> open()
            status.hasPin -> _state.value = LockedFolderState.Pad(PadMode.UNLOCK)
            canSetUpPin -> _state.value = LockedFolderState.Pad(PadMode.CREATE)
            else -> _state.value = LockedFolderState.NoPin
        }
    }

    // ---- PIN pad ---------------------------------------------------------------------------

    fun onDigit(digit: Char) {
        val pad = _state.value as? LockedFolderState.Pad ?: return
        if (pad.busy) return
        val entry = pad.entry.append(digit)
        if (entry == pad.entry) return
        _state.value = pad.copy(entry = entry, error = null)
        if (entry.isFull) submit()
    }

    /** Removes the last digit; with nothing left to remove, the second entry of a new PIN goes back to the first. */
    fun onBackspace() {
        val pad = _state.value as? LockedFolderState.Pad ?: return
        if (pad.busy) return
        _state.value = when {
            pad.entry.length > 0 -> pad.copy(entry = pad.entry.backspace(), error = null)
            pad.mode == PadMode.CONFIRM -> {
                firstPin = null
                LockedFolderState.Pad(PadMode.CREATE)
            }
            else -> pad.copy(error = null)
        }
    }

    /** Tries what was typed: a 6-digit entry is tried on its own, the check key also tries a shorter PIN to unlock. */
    fun onConfirm() {
        submit()
    }

    private fun submit() {
        val pad = _state.value as? LockedFolderState.Pad ?: return
        if (pad.busy) return
        val pin = pad.entry.digits
        when (pad.mode) {
            PadMode.UNLOCK -> if (pad.entry.canSubmit) unlock(pin)
            PadMode.CREATE -> if (pad.entry.isFull) {
                firstPin = pin
                _state.value = LockedFolderState.Pad(PadMode.CONFIRM)
            }
            PadMode.CONFIRM -> if (pad.entry.isFull) {
                if (pin == firstPin) {
                    setUp(pin)
                } else {
                    firstPin = null
                    _state.value = LockedFolderState.Pad(PadMode.CREATE, error = PadError.MISMATCH)
                }
            }
        }
    }

    private fun unlock(pin: String) {
        val pad = _state.value as LockedFolderState.Pad
        _state.value = pad.copy(busy = true, error = null)
        viewModelScope.launch {
            val accepted = try {
                backend.unlockWithPin(pin)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Unlocking the locked folder failed", e)
                // The PIN may well be right: keep it so that the check key can try again.
                _state.value = LockedFolderState.Pad(PadMode.UNLOCK, pad.entry, PadError.CONNECTION)
                return@launch
            }
            if (accepted) open() else _state.value = LockedFolderState.Pad(PadMode.UNLOCK, error = PadError.WRONG_PIN)
        }
    }

    private fun setUp(pin: String) {
        val pad = _state.value as LockedFolderState.Pad
        _state.value = pad.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                backend.setupPinCode(pin)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Setting up the PIN code failed", e)
                firstPin = null
                _state.value = LockedFolderState.Pad(PadMode.CREATE, error = PadError.SETUP_FAILED)
                return@launch
            }
            firstPin = null
            // A new PIN does not open the folder by itself.
            val accepted = try {
                backend.unlockWithPin(pin)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (accepted) open() else _state.value = LockedFolderState.Pad(PadMode.UNLOCK)
        }
    }

    // ---- Open folder -----------------------------------------------------------------------

    private fun open() {
        val opened = newSource(viewModelScope)
        source = opened
        registry.put(opened)
        viewModelScope.launch { opened.refresh() }
        _state.value = LockedFolderState.Unlocked(opened)
        watchSession()
    }

    /** The user closes the folder: back to the PIN pad. */
    fun lock() {
        if (_state.value !is LockedFolderState.Unlocked) return
        close()
        _state.value = LockedFolderState.Pad(PadMode.UNLOCK)
        detachedScope.launch { closeOnServer() }
    }

    /**
     * Closes the folder whenever [lifecycle] (the activity's) stops: the user left the app, or the screensaver started
     * with the folder still open. It watches for as long as the view model lives, also while the viewer is on top of the
     * screen, which is when the screen itself cannot see the activity stop.
     */
    fun lockWhenStopped(lifecycle: Lifecycle) {
        if (stopWatch != null) return
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> lock()
                Lifecycle.Event.ON_DESTROY -> stopWatching()
                else -> Unit
            }
        }
        stopWatch = lifecycle to observer
        lifecycle.addObserver(observer)
    }

    private fun stopWatching() {
        stopWatch?.let { (lifecycle, observer) -> lifecycle.removeObserver(observer) }
        stopWatch = null
    }

    /**
     * Checks that the server still has the folder open; call it when the screen comes back (from the viewer, for
     * example), since the session window may have run out meanwhile. Does nothing while the folder is closed.
     */
    fun recheck() {
        if (_state.value !is LockedFolderState.Unlocked) return
        viewModelScope.launch {
            val status = statusOrNull() ?: return@launch
            if (!status.isElevated && _state.value is LockedFolderState.Unlocked) closeBecauseExpired(status)
        }
    }

    /** What the photo list's "try again" does: with the folder closed meanwhile, the PIN pad; otherwise reload the list. */
    fun retry() {
        when (val current = _state.value) {
            LockedFolderState.Failed -> load()
            is LockedFolderState.Unlocked -> viewModelScope.launch {
                val status = statusOrNull()
                if (status != null && !status.isElevated) closeBecauseExpired(status) else current.source.refresh()
            }
            else -> Unit
        }
    }

    private fun watchSession() {
        watchJob?.cancel()
        watchJob = viewModelScope.launch {
            delay(SESSION_WINDOW_MS + GRACE_MS)
            while (true) {
                val status = statusOrNull()
                if (status != null && !status.isElevated) {
                    closeBecauseExpired(status)
                    return@launch
                }
                delay(RECHECK_MS)
            }
        }
    }

    private suspend fun statusOrNull(): AuthState? = try {
        backend.authStatus()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Reading the locked folder status failed", e)
        null
    }

    private fun closeBecauseExpired(status: AuthState) {
        close()
        show(status)
    }

    /** Forgets the list of locked photos: nothing may find it through the registry once the folder is closed. */
    private fun close() {
        watchJob?.cancel()
        val closed = source ?: return
        source = null
        if (registry.get(closed.key) === closed) registry.put(StaticAssetSource(closed.key, emptyList()))
    }

    private suspend fun closeOnServer() {
        try {
            backend.lock()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Closing the locked folder failed", e)
        }
    }

    override fun onCleared() {
        val current = _state.value
        val mayBeOpen = current is LockedFolderState.Unlocked || (current is LockedFolderState.Pad && current.busy)
        stopWatching()
        close()
        if (mayBeOpen) detachedScope.launch { closeOnServer() }
    }

    private companion object {
        const val TAG = "LockedFolderViewModel"

        /** How long the server keeps the folder open after the PIN was entered. */
        const val SESSION_WINDOW_MS = 15 * 60_000L
        const val GRACE_MS = 5_000L
        const val RECHECK_MS = 5 * 60_000L + GRACE_MS
    }
}
