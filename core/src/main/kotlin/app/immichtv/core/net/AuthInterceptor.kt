package app.immichtv.core.net

import app.immichtv.core.session.Session
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Adds `Authorization: Bearer <token>` and the app's `User-Agent` to requests that go to the
 * signed-in server. The token is never sent to other hosts (e.g. after a redirect or for map tiles).
 *
 * A 401 on a request that carried the token reports the session as expired, but only once the server confirms
 * that it no longer accepts the token (`POST auth/validateToken`): Immich also answers 401 to a perfectly valid
 * session that asks for something it may not touch right now, such as the locked folder before its PIN was entered.
 * When the server cannot be asked (offline, server error) the session is kept; the next 401 asks again.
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
        if (!sendToken || response.code != 401) return response

        // OkHttp refuses a second request on this call while the first response is still open, so keep what the caller
        // needs of the 401 (a small JSON error) and close it before asking the server about the token.
        val kept = response.newBuilder().body(response.peekBody(MAX_ERROR_BODY_BYTES)).build()
        response.close()
        if (tokenRejected(chain, session)) onSessionExpired()
        return kept
    }

    /**
     * Asks the server whether it still accepts the session's token. The question goes down the rest of the chain, so
     * it does not pass through this interceptor again (a 401 to it cannot start another check) and carries the token
     * itself.
     */
    private fun tokenRejected(chain: Interceptor.Chain, session: Session): Boolean {
        val url = session.apiBaseUrl.toHttpUrlOrNull()?.newBuilder()?.addPathSegments(VALIDATE_TOKEN_PATH)?.build()
            ?: return true
        val probe = Request.Builder()
            .url(url)
            .post(ByteArray(0).toRequestBody())
            .header("User-Agent", userAgent)
            .header("Authorization", "Bearer ${session.accessToken}")
            .build()
        return try {
            chain.withConnectTimeout(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .withReadTimeout(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .proceed(probe)
                .use { it.code == 401 }
        } catch (e: IOException) {
            false
        }
    }

    /** The entered server and the (possibly different) API host announced by `.well-known/immich`. */
    private fun trustedHosts(session: Session): Set<String> =
        setOfNotNull(session.serverUrl.toHttpUrlOrNull()?.host, session.apiBaseUrl.toHttpUrlOrNull()?.host)

    private companion object {
        const val VALIDATE_TOKEN_PATH = "auth/validateToken"
        const val MAX_ERROR_BODY_BYTES = 64L * 1024

        // The client's read timeout is long (video streams); the answer to this tiny request must not hold up the caller that long.
        const val PROBE_TIMEOUT_SECONDS = 10
    }
}
