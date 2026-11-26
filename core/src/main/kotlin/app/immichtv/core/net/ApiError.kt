package app.immichtv.core.net

import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.io.IOException

/** What went wrong talking to the server, in terms the UI can explain to the user. */
sealed class ApiError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Unauthorized(cause: Throwable? = null) : ApiError("Not signed in or session expired", cause)
    class Forbidden(cause: Throwable? = null) : ApiError("Not allowed", cause)
    class NotFound(cause: Throwable? = null) : ApiError("Not found", cause)
    class Server(val code: Int, cause: Throwable? = null) : ApiError("Server error ($code)", cause)
    class Network(cause: Throwable? = null) : ApiError("Network error: ${cause?.message ?: "unreachable"}", cause)
    class Unknown(cause: Throwable? = null) : ApiError(cause?.message ?: "Unknown error", cause)
}

fun Throwable.toApiError(): ApiError = when (this) {
    is ApiError -> this
    is HttpException -> when (code()) {
        401 -> ApiError.Unauthorized(this)
        403 -> ApiError.Forbidden(this)
        404 -> ApiError.NotFound(this)
        in 500..599 -> ApiError.Server(code(), this)
        else -> ApiError.Unknown(this)
    }
    is IOException -> ApiError.Network(this)
    else -> ApiError.Unknown(this)
}

/** Runs [block], translating transport/HTTP failures into [ApiError]; cancellation passes through. */
suspend inline fun <T> apiCall(block: () -> T): T = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    throw e.toApiError()
}
