package app.immichtv.ui.people

import kotlinx.coroutines.CancellationException

/** The result of [block], or null when it failed; being cancelled is not a failure and is passed on. */
internal inline fun <T> orNull(block: () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
}
