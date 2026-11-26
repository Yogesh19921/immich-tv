package app.immichtv.core.session

import android.content.Context
import android.content.SharedPreferences
import app.immichtv.core.security.TokenCipher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists the signed-in [Session]. The access token is encrypted with [TokenCipher]; everything else
 * is stored as plain preferences. [session] is the single source of truth for "who is logged in".
 */
class SessionStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _session = MutableStateFlow(load())
    val session: StateFlow<Session?> = _session.asStateFlow()

    /** Read on every HTTP request by the auth interceptor. */
    val currentSession: Session? get() = _session.value

    fun save(session: Session) {
        prefs.edit()
            .putString(KEY_SERVER_URL, session.serverUrl)
            .putString(KEY_API_BASE_URL, session.apiBaseUrl)
            .putString(KEY_TOKEN, TokenCipher.encrypt(session.accessToken))
            .putString(KEY_USER_ID, session.userId)
            .putString(KEY_USER_EMAIL, session.userEmail)
            .putString(KEY_USER_NAME, session.userName)
            .putBoolean(KEY_IS_ADMIN, session.isAdmin)
            .apply()
        _session.value = session
    }

    /** Remembered so the login screen can pre-fill it after logging out. */
    var lastServerUrl: String?
        get() = prefs.getString(KEY_LAST_SERVER_URL, null)
        set(value) = prefs.edit().putString(KEY_LAST_SERVER_URL, value).apply()

    var lastEmail: String?
        get() = prefs.getString(KEY_LAST_EMAIL, null)
        set(value) = prefs.edit().putString(KEY_LAST_EMAIL, value).apply()

    fun clear() {
        val last = _session.value
        prefs.edit()
            .remove(KEY_API_BASE_URL).remove(KEY_TOKEN).remove(KEY_USER_ID).remove(KEY_USER_NAME).remove(KEY_IS_ADMIN)
            .remove(KEY_SERVER_URL).remove(KEY_USER_EMAIL)
            .apply()
        if (last != null) {
            lastServerUrl = last.serverUrl
            lastEmail = last.userEmail
        }
        _session.value = null
    }

    private fun load(): Session? {
        val token = TokenCipher.decrypt(prefs.getString(KEY_TOKEN, "").orEmpty())
        val server = prefs.getString(KEY_SERVER_URL, null)
        val api = prefs.getString(KEY_API_BASE_URL, null)
        val userId = prefs.getString(KEY_USER_ID, null)
        if (token.isEmpty() || server == null || api == null || userId == null) return null
        return Session(
            serverUrl = server,
            apiBaseUrl = api,
            accessToken = token,
            userId = userId,
            userEmail = prefs.getString(KEY_USER_EMAIL, "").orEmpty(),
            userName = prefs.getString(KEY_USER_NAME, "").orEmpty(),
            isAdmin = prefs.getBoolean(KEY_IS_ADMIN, false),
        )
    }

    private companion object {
        const val PREFS_NAME = "immichtv_session"
        const val KEY_SERVER_URL = "server_url"
        const val KEY_API_BASE_URL = "api_base_url"
        const val KEY_TOKEN = "token"
        const val KEY_USER_ID = "user_id"
        const val KEY_USER_EMAIL = "user_email"
        const val KEY_USER_NAME = "user_name"
        const val KEY_IS_ADMIN = "is_admin"
        const val KEY_LAST_SERVER_URL = "last_server_url"
        const val KEY_LAST_EMAIL = "last_email"
    }
}
