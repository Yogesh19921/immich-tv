package app.immichtv.core.api

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/**
 * The one [Json] configuration for the Immich API.
 *
 * - `ignoreUnknownKeys`: newer servers may add fields.
 * - `coerceInputValues`: unknown enum values and `null` for non-null properties fall back to the
 *   property default (generated enum properties default to `UNKNOWN`).
 * - `explicitNulls = false` / `encodeDefaults = false`: request bodies only carry values that were set.
 */
@OptIn(ExperimentalSerializationApi::class)
val ImmichJson: Json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = false
}
