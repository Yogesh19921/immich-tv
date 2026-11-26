package app.immichtv.core.api

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/**
 * Detects values that only decoded thanks to the enum fallback. A decoded response is re-encoded with every value
 * present (defaults and nulls included), so an enum that was coerced to `UNKNOWN` shows up as the string "UNKNOWN".
 */
@OptIn(ExperimentalSerializationApi::class)
internal object DriftAudit {
    val json = Json(from = ImmichJson) {
        encodeDefaults = true
        explicitNulls = true
    }

    private val coercedEnum = Regex("\"UNKNOWN\"")

    inline fun <reified T> hasCoercedEnum(decoded: T): Boolean = containsCoercedEnum(json.encodeToString(decoded))

    fun containsCoercedEnum(encoded: String): Boolean = coercedEnum.containsMatchIn(encoded)
}
