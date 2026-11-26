package app.immichtv.core.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/** A server the app can talk to: [baseUrl] is what the user entered, [apiBaseUrl] ends with `/`. */
data class ResolvedServer(val baseUrl: String, val apiBaseUrl: String)

class ServerConnectionException(val reason: Reason, message: String, cause: Throwable? = null) : IOException(message, cause) {
    enum class Reason { INVALID_URL, HOST_NOT_FOUND, UNREACHABLE, CERTIFICATE, NOT_IMMICH }
}

/**
 * Turns whatever the user typed (`192.168.1.5:2283`, `photos.example.com`, `https://x.y/api`) into a
 * verified Immich API endpoint by probing `/.well-known/immich` and `GET <api>/server/ping`.
 */
class ServerDiscovery(client: OkHttpClient) {
    private val probe = client.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun resolve(input: String): ResolvedServer = withContext(Dispatchers.IO) {
        val candidates = candidateBaseUrls(input)
        if (candidates.isEmpty()) {
            throw ServerConnectionException(ServerConnectionException.Reason.INVALID_URL, "Invalid server address")
        }
        var best: ServerConnectionException? = null
        for (candidate in candidates) {
            try {
                return@withContext probeCandidate(candidate)
            } catch (e: ServerConnectionException) {
                if (best == null || e.reason.priority() > best.reason.priority()) best = e
            }
        }
        throw best!!
    }

    private fun probeCandidate(base: HttpUrl): ResolvedServer {
        val endpoint = wellKnownEndpoint(base)
        val apiBase = resolveApiBase(base, endpoint)
        val ping = Request.Builder().url(apiBase.newBuilder().addPathSegments("server/ping").build()).get().build()
        try {
            probe.newCall(ping).execute().use { response ->
                val body = response.body.string()
                val pong = response.isSuccessful && runCatching {
                    Json.parseToJsonElement(body).jsonObject["res"]?.jsonPrimitive?.contentOrNull == "pong"
                }.getOrDefault(false)
                if (!pong) {
                    throw ServerConnectionException(
                        ServerConnectionException.Reason.NOT_IMMICH,
                        "${base.host} did not answer like an Immich server (HTTP ${response.code})",
                    )
                }
            }
        } catch (e: ServerConnectionException) {
            throw e
        } catch (e: Exception) {
            throw classify(base, e)
        }
        return ResolvedServer(baseUrl = base.toString().trimEnd('/'), apiBaseUrl = apiBase.toString())
    }

    /** Reads `/.well-known/immich`; any failure falls back to the conventional `/api`. */
    private fun wellKnownEndpoint(base: HttpUrl): String {
        val request = Request.Builder().url(base.newBuilder().addPathSegments(".well-known/immich").build()).get().build()
        return try {
            probe.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return DEFAULT_ENDPOINT
                val json = Json.parseToJsonElement(response.body.string()).jsonObject
                (json["api"] as? JsonObject)?.get("endpoint")?.jsonPrimitive?.contentOrNull ?: DEFAULT_ENDPOINT
            }
        } catch (e: Exception) {
            if (e is SSLException) throw classify(base, e)
            DEFAULT_ENDPOINT
        }
    }

    private fun resolveApiBase(base: HttpUrl, endpoint: String): HttpUrl {
        val absolute = endpoint.toHttpUrlOrNull()
        val resolved = absolute ?: base.newBuilder()
            .addPathSegments(endpoint.trim('/'))
            .build()
        val path = resolved.encodedPath
        return if (path.endsWith("/")) resolved else resolved.newBuilder().addPathSegment("").build()
    }

    private fun classify(base: HttpUrl, cause: Throwable): ServerConnectionException {
        val reason = when (cause) {
            is UnknownHostException -> ServerConnectionException.Reason.HOST_NOT_FOUND
            is SSLException -> ServerConnectionException.Reason.CERTIFICATE
            is ConnectException, is SocketTimeoutException -> ServerConnectionException.Reason.UNREACHABLE
            else -> ServerConnectionException.Reason.UNREACHABLE
        }
        return ServerConnectionException(reason, "Cannot connect to ${base.host}: ${cause.message ?: cause.javaClass.simpleName}", cause)
    }

    private fun ServerConnectionException.Reason.priority(): Int = when (this) {
        ServerConnectionException.Reason.CERTIFICATE -> 4
        ServerConnectionException.Reason.NOT_IMMICH -> 3
        ServerConnectionException.Reason.HOST_NOT_FOUND -> 2
        ServerConnectionException.Reason.UNREACHABLE -> 1
        ServerConnectionException.Reason.INVALID_URL -> 0
    }

    companion object {
        private const val DEFAULT_ENDPOINT = "/api"

        /**
         * Candidate base URLs in the order they should be tried. Without a scheme, LAN-looking hosts
         * (IP addresses, `localhost`, `*.local`, explicit ports) try plain HTTP first, others HTTPS first.
         */
        fun candidateBaseUrls(input: String): List<HttpUrl> {
            var text = input.trim().trimEnd('/')
            if (text.isEmpty()) return emptyList()
            if (text.endsWith("/api", ignoreCase = true)) text = text.dropLast(4).trimEnd('/')
            val hasScheme = text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)
            val urls = if (hasScheme) listOf(text) else {
                val httpFirst = looksLikeLan(text)
                if (httpFirst) listOf("http://$text", "https://$text") else listOf("https://$text", "http://$text")
            }
            return urls.mapNotNull { it.toHttpUrlOrNull() }
        }

        private fun looksLikeLan(hostAndPort: String): Boolean {
            val hostPort = hostAndPort.substringBefore('/')
            val host = hostPort.substringBefore(':')
            val hasPort = hostPort.contains(':')
            return hasPort ||
                host.equals("localhost", ignoreCase = true) ||
                host.endsWith(".local", ignoreCase = true) ||
                host.endsWith(".lan", ignoreCase = true) ||
                host.endsWith(".home", ignoreCase = true) ||
                host.matches(Regex("""\d{1,3}(\.\d{1,3}){3}""")) ||
                !host.contains('.')
        }
    }
}
