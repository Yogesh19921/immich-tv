package app.immichtv.core.net

import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Builds the single OkHttpClient shared by the API, the image loader and the video player. */
object HttpClientFactory {

    /** With [readOnly], every request that could change something on the server is refused (see [ReadOnlyInterceptor]). */
    fun create(authInterceptor: AuthInterceptor, readOnly: Boolean = false): OkHttpClient {
        // A grid of thumbnails fires many small requests; the default of 5 per host would serialize them.
        val dispatcher = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 16
        }
        return OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .apply { if (readOnly) addInterceptor(ReadOnlyInterceptor()) }
            .addInterceptor(authInterceptor)
            .build()
    }

    /** A client without authentication, used for probing a server before login. */
    fun createAnonymous(userAgent: String): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build()) }
            .build()
}
