package app.immichtv.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.R
import app.immichtv.core.data.AuthRepository
import app.immichtv.core.net.ApiError
import app.immichtv.core.net.ServerConnectionException
import app.immichtv.core.session.SessionStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class LoginViewModel(
    private val auth: AuthRepository,
    store: SessionStore,
) : ViewModel() {

    private val _state = MutableStateFlow(
        LoginUiState(server = store.lastServerUrl.orEmpty(), email = store.lastEmail.orEmpty()),
    )
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    fun onServerChange(value: String) = _state.update { it.copy(server = value, errorRes = null) }
    fun onEmailChange(value: String) = _state.update { it.copy(email = value, errorRes = null) }
    fun onPasswordChange(value: String) = _state.update { it.copy(password = value, errorRes = null) }

    fun signIn() {
        val s = _state.value
        if (s.busy) return
        if (s.server.isBlank() || s.email.isBlank() || s.password.isEmpty()) {
            _state.update { it.copy(errorRes = R.string.login_error_empty) }
            return
        }
        submit(s.server, s.email, s.password)
    }

    /** Signs in to the public Immich demo sandbox so the app can be tried without a server. */
    fun tryDemo() {
        if (_state.value.busy) return
        _state.update { it.copy(server = DEMO_SERVER, email = DEMO_EMAIL, password = DEMO_PASSWORD) }
        submit(DEMO_SERVER, DEMO_EMAIL, DEMO_PASSWORD)
    }

    private fun submit(server: String, email: String, password: String) {
        _state.update { it.copy(busy = true, errorRes = null) }
        viewModelScope.launch {
            try {
                auth.login(server, email, password)
                // The session change swaps the UI to the main navigation; nothing else to do.
                _state.update { it.copy(busy = false, password = "") }
            } catch (e: ServerConnectionException) {
                _state.update { it.copy(busy = false, errorRes = e.reason.toStringRes()) }
            } catch (e: ApiError.Unauthorized) {
                _state.update { it.copy(busy = false, errorRes = R.string.login_error_credentials) }
            } catch (e: ApiError.Network) {
                _state.update { it.copy(busy = false, errorRes = R.string.login_error_unreachable) }
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, errorRes = R.string.login_error_generic) }
            }
        }
    }

    private fun ServerConnectionException.Reason.toStringRes(): Int = when (this) {
        ServerConnectionException.Reason.NOT_IMMICH -> R.string.login_error_not_immich
        ServerConnectionException.Reason.HOST_NOT_FOUND -> R.string.login_error_host
        ServerConnectionException.Reason.CERTIFICATE -> R.string.login_error_certificate
        ServerConnectionException.Reason.UNREACHABLE, ServerConnectionException.Reason.INVALID_URL -> R.string.login_error_unreachable
    }

    private companion object {
        // Public sandbox published at https://demo.immich.app (login shown on its landing page).
        const val DEMO_SERVER = "https://demo.immich.app"
        const val DEMO_EMAIL = "demo@immich.app"
        const val DEMO_PASSWORD = "demo"
    }
}
