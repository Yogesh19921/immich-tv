package app.immichtv.core.net

import android.util.Log
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/** Thrown instead of sending a request that could change something on the server (see [ReadOnlyInterceptor]). */
class ReadOnlyViolation(method: String, path: String) : IOException("Read-only build: $method $path was not sent")

/**
 * The safety net of the view-only build. It lets reads through and refuses every request that could change something
 * on the server, so nothing in the app can edit, delete, upload or share even if a screen offered it by mistake.
 *
 * The only POSTs it lets through are reads in disguise (searches carry their filters in a body) and the ones that
 * open or close a login session (sign in, sign out, check the token, unlock or lock the locked folder).
 */
class ReadOnlyInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val path = request.url.encodedPath
        if (!isAllowed(request.method, path)) {
            Log.w(TAG, "Refused ${request.method} $path")
            throw ReadOnlyViolation(request.method, path)
        }
        return chain.proceed(request)
    }

    companion object {
        private const val TAG = "ReadOnly"
        private val READS = setOf("GET", "HEAD")
        private val SESSION_PATHS = setOf("auth/login", "auth/logout", "auth/validateToken", "auth/session/unlock", "auth/session/lock")

        /** Whether a request with this HTTP [method] to the URL path [encodedPath] may be sent. */
        fun isAllowed(method: String, encodedPath: String): Boolean {
            if (method in READS) return true
            if (method != "POST") return false
            // The API can live under a prefix (a reverse proxy), so look at what follows "/api/".
            val path = encodedPath.substringAfter("/api/", missingDelimiterValue = "").trim('/')
            return path in SESSION_PATHS || path.startsWith("search/")
        }
    }
}
