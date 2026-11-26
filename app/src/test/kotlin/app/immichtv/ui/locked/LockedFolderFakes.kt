package app.immichtv.ui.locked

import app.immichtv.core.data.AssetItem
import app.immichtv.core.data.AssetListSnapshot
import app.immichtv.core.data.AssetSource
import app.immichtv.core.data.actions.AuthState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A locked photo list with [total] photos that are never loaded (their tiles stay placeholders). */
internal class FakeLockedSource(override val key: String, total: Int = 3) : AssetSource {
    var refreshes = 0

    override val snapshot: StateFlow<AssetListSnapshot> = MutableStateFlow(
        object : AssetListSnapshot {
            override val total = total
            override val loading = false
            override val error: String? = null
            override fun itemAt(index: Int): AssetItem? = null
        },
    )

    override fun ensure(from: Int, to: Int) = Unit

    override suspend fun refresh() {
        refreshes++
    }

    override fun patch(ids: Set<String>, transform: (AssetItem) -> AssetItem) = Unit

    override fun remove(ids: Set<String>) = Unit
}

/** A server with one user: PIN, whether this session is open, and a record of what it was asked. */
internal class FakeLockedBackend(
    var hasPin: Boolean = true,
    var elevated: Boolean = false,
    var pin: String = "123456",
) : LockedFolderBackend {
    var statusFailure: Exception? = null
    var unlockFailure: Exception? = null
    var setupFailure: Exception? = null
    var statusCalls = 0
    val unlockAttempts = mutableListOf<String>()
    val pinsSetUp = mutableListOf<String>()
    var locks = 0

    override suspend fun authStatus(): AuthState {
        statusCalls++
        statusFailure?.let { throw it }
        return AuthState(hasPin = hasPin, isElevated = elevated)
    }

    override suspend fun unlockWithPin(pin: String): Boolean {
        unlockAttempts += pin
        unlockFailure?.let { throw it }
        elevated = hasPin && pin == this.pin
        return elevated
    }

    override suspend fun setupPinCode(pin: String) {
        pinsSetUp += pin
        setupFailure?.let { throw it }
        hasPin = true
        this.pin = pin
    }

    override suspend fun lock() {
        locks++
        elevated = false
    }
}
