package app.immichtv.core.session

/** A signed-in Immich account on one server. */
data class Session(
    /** What the user typed/confirmed, normalised without a trailing slash, e.g. `http://192.168.1.5:2283`. */
    val serverUrl: String,
    /** Retrofit base URL, always ending with `/`, e.g. `http://192.168.1.5:2283/api/`. */
    val apiBaseUrl: String,
    val accessToken: String,
    val userId: String,
    val userEmail: String,
    val userName: String,
    val isAdmin: Boolean,
)
