package app.immichtv.core.net

import app.immichtv.core.session.Session
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Adds `Authorization: Bearer <token>` and the app's `User-Agent` to requests that go to the
 * signed-in server. The token is never sent to other hosts (e.g. after a redirect or for map tiles).
 * A 401 on a request that carried the token reports the session as expired.
 */
class AuthInterceptor(
    private val currentSession: () -> Session?,
    private val userAgent: String,
    private val onSessionExpired: () -> Unit,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val session = currentSession()
        val builder = original.newBuilder().header("User-Agent", userAgent)

        val sendToken = session != null &&
            original.header("Authorization") == null &&
            original.url.host in trustedHosts(session)
        if (sendToken) builder.header("Authorization", "Bearer ${session.accessToken}")

        val response = chain.proceed(builder.build())
        if (sendToken && response.code == 401) onSessionExpired()
        return response
    }

    /** The entered server and the (possibly different) API host announced by `.well-known/immich`. */
    private fun trustedHosts(session: Session): Set<String> =
        setOfNotNull(session.serverUrl.toHttpUrlOrNull()?.host, session.apiBaseUrl.toHttpUrlOrNull()?.host)
}
