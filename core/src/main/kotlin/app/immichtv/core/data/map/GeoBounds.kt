package app.immichtv.core.data.map

import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** A position on Earth in WGS84 degrees. The map screens take this instead of MapLibre's own type. */
data class GeoPoint(val latitude: Double, val longitude: Double)

/**
 * A WGS84 bounding box in degrees, in the shape of Immich's `bbox` query parameter (`west,south,east,north`).
 * [west] greater than [east] means the box crosses the antimeridian (Fiji: west 177, east -178), which the
 * server supports; longitudes are in [-180, 180] and latitudes in [-90, 90].
 */
data class GeoBounds(val west: Double, val south: Double, val east: Double, val north: Double) {

    fun contains(latitude: Double, longitude: Double): Boolean {
        if (latitude < south || latitude > north) return false
        return if (west <= east) longitude in west..east else longitude >= west || longitude <= east
    }

    /**
     * `west,south,east,north` with at most six decimals (about 0.1 m), always with a dot, for
     * `GET /timeline/buckets?bbox=` and `GET /timeline/bucket?bbox=`.
     */
    fun toBboxParam(): String = listOf(west, south, east, north).joinToString(",") { formatDegrees(it) }

    companion object {
        val WORLD = GeoBounds(-180.0, -90.0, 180.0, 90.0)

        private const val METERS_PER_DEGREE = 111_320.0

        /**
         * Turns bounds as a map reports them into a box the server accepts. A map that has been panned across
         * the antimeridian or zoomed out reports longitudes beyond +-180 (even a span over 360 degrees); those
         * are wrapped, and a span that covers the whole world becomes the full range. Latitudes are clamped and
         * ordered.
         */
        fun normalized(west: Double, south: Double, east: Double, north: Double): GeoBounds {
            if (!(west.isFinite() && south.isFinite() && east.isFinite() && north.isFinite())) return WORLD
            val low = min(south, north).coerceIn(-90.0, 90.0)
            val high = max(south, north).coerceIn(-90.0, 90.0)
            if (east - west >= 360.0) return GeoBounds(-180.0, low, 180.0, high)
            return GeoBounds(wrapLongitude(west), low, wrapLongitude(east, keepEastBoundary = true), high)
        }

        /** A small box of about [radiusMeters] around [center]: "the photos taken at this spot". */
        fun around(center: GeoPoint, radiusMeters: Double): GeoBounds {
            val latitudeDelta = radiusMeters / METERS_PER_DEGREE
            val longitudeDelta = radiusMeters / (METERS_PER_DEGREE * cos(Math.toRadians(center.latitude)).coerceAtLeast(0.01))
            return normalized(
                west = center.longitude - longitudeDelta,
                south = center.latitude - latitudeDelta,
                east = center.longitude + longitudeDelta,
                north = center.latitude + latitudeDelta,
            )
        }

        /** Parses a `bbox` parameter; null unless it is four valid numbers in range with north >= south. */
        fun parse(bbox: String): GeoBounds? {
            val parts = bbox.split(',')
            if (parts.size != 4) return null
            val values = parts.map { it.trim().toDoubleOrNull()?.takeIf(Double::isFinite) ?: return null }
            val (west, south, east, north) = values
            val valid = west in -180.0..180.0 && east in -180.0..180.0 &&
                south in -90.0..90.0 && north in -90.0..90.0 && north >= south
            return if (valid) GeoBounds(west, south, east, north) else null
        }

        internal fun formatDegrees(value: Double): String {
            val rounded = Math.round(value * 1_000_000.0) / 1_000_000.0
            if (rounded == 0.0) return "0"
            return String.format(Locale.ROOT, "%.6f", rounded).trimEnd('0').trimEnd('.')
        }

        /** Wraps into [-180, 180); an east edge of exactly 180 stays 180 rather than turning into -180. */
        internal fun wrapLongitude(longitude: Double, keepEastBoundary: Boolean = false): Double {
            val wrapped = ((longitude + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
            return if (keepEastBoundary && wrapped == -180.0 && longitude > 0.0) 180.0 else wrapped
        }
    }
}
