package app.immichtv.core.data

import app.immichtv.core.api.ImmichApiFactory
import app.immichtv.core.api.generated.LoginCredentialDto
import app.immichtv.core.net.ApiError
import app.immichtv.core.net.ResolvedServer
import app.immichtv.core.net.ServerDiscovery
import app.immichtv.core.net.apiCall
import app.immichtv.core.session.Session
import app.immichtv.core.session.SessionStore
import okhttp3.OkHttpClient

/** Signs in to / out of an Immich server and persists the resulting [Session]. */
class AuthRepository(
    private val sessionStore: SessionStore,
    private val discovery: ServerDiscovery,
    /** A client without auth: used before there is a token. */
    private val anonymousClient: OkHttpClient,
    private val authenticatedClient: OkHttpClient,
) {

    /**
     * @throws app.immichtv.core.net.ServerConnectionException if the address is not a reachable Immich server
     * @throws ApiError.Unauthorized if the credentials are wrong
     */
    suspend fun login(serverInput: String, email: String, password: String): Session {
        val server: ResolvedServer = discovery.resolve(serverInput)
        val api = ImmichApiFactory.create(server.apiBaseUrl, anonymousClient)
        val response = apiCall { api.login(LoginCredentialDto(email = email.trim(), password = password)) }
        val session = Session(
            serverUrl = server.baseUrl,
            apiBaseUrl = server.apiBaseUrl,
            accessToken = response.accessToken,
            userId = response.userId,
            userEmail = response.userEmail,
            userName = response.name,
            isAdmin = response.isAdmin,
        )
        sessionStore.lastServerUrl = serverInput.trim()
        sessionStore.lastEmail = email.trim()
        sessionStore.save(session)
        return session
    }

    /** Ends the server-side session when possible, then always forgets it locally. */
    suspend fun logout() {
        val session = sessionStore.currentSession
        if (session != null) {
            runCatching {
                ImmichApiFactory.create(session.apiBaseUrl, authenticatedClient).logout()
            }
        }
        sessionStore.clear()
    }

    /** Called when the server answered 401 to an authenticated request. */
    fun onSessionExpired() {
        sessionStore.clear()
    }
}
