package app.immichtv.core.api

import app.immichtv.core.api.generated.ImmichApi
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** Builds the generated [ImmichApi] on top of Retrofit and [ImmichJson]. */
object ImmichApiFactory {
    private val jsonMediaType = "application/json; charset=UTF-8".toMediaType()

    /**
     * @param apiBaseUrl the API root of the server, e.g. `https://photos.example.com/api/`. A missing
     *   trailing slash is added because Retrofit resolves the (relative) operation paths against it.
     * @param client supplies transport concerns, in particular the auth interceptor; nothing is added here.
     */
    fun create(apiBaseUrl: String, client: OkHttpClient): ImmichApi {
        val baseUrl = apiBaseUrl.trim().let { if (it.endsWith("/")) it else "$it/" }
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(ImmichJson.asConverterFactory(jsonMediaType))
            .build()
            .create(ImmichApi::class.java)
    }
}
