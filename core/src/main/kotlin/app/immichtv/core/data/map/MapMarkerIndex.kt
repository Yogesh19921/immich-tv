package app.immichtv.core.data.map

import app.immichtv.core.data.MapMarker
import kotlin.math.abs
import kotlin.math.cos

/** City and country of a marker, shown in the map's bottom bar. */
data class PlaceLabel(val city: String?, val country: String?) {
    /** `Paris, France`, or whichever part is known; null when neither is. */
    val title: String?
        get() = listOfNotNull(city, country).joinToString(", ").ifEmpty { null }
}

/** What a map view shows: how many photos are in it and, when it has a clear one, where. */
data class AreaSummary(val count: Int, val place: PlaceLabel?)

/**
 * Every map marker in a shape that fits a 192 MB Java heap: two double arrays and one int per marker, with the
 * (few) distinct places shared, instead of an object per photo with an asset id string each. 100,000 geotagged
 * photos take about 2.5 MB here. Built once from the server's marker list, which can then be dropped.
 *
 * Scans are linear, which is fine for what the map needs once the camera has settled: summarizing 100,000
 * markers takes a few milliseconds on a Fire TV's A53 cores.
 */
class MapMarkerIndex private constructor(
    private val latitudes: DoubleArray,
    private val longitudes: DoubleArray,
    private val placeIds: IntArray,
    private val places: List<PlaceLabel>,
) {
    val size: Int get() = latitudes.size

    fun latitude(index: Int): Double = latitudes[index]

    fun longitude(index: Int): Double = longitudes[index]

    fun place(index: Int): PlaceLabel? = placeIds[index].let { if (it < 0) null else places[it] }

    /** The smallest box around every marker (not antimeridian-aware), or null when there are none. */
    fun bounds(): GeoBounds? {
        if (size == 0) return null
        var west = Double.POSITIVE_INFINITY
        var east = Double.NEGATIVE_INFINITY
        var south = Double.POSITIVE_INFINITY
        var north = Double.NEGATIVE_INFINITY
        for (i in 0 until size) {
            val latitude = latitudes[i]
            val longitude = longitudes[i]
            if (longitude < west) west = longitude
            if (longitude > east) east = longitude
            if (latitude < south) south = latitude
            if (latitude > north) north = latitude
        }
        return GeoBounds(west, south, east, north)
    }

    /**
     * How many markers lie inside [bounds] and which place they are mostly in, from one scan. The place is
     * named at the level that suits the view: the most common city for a view up to [CITY_VIEW_MAX_DEGREES]
     * tall, the most common country up to [COUNTRY_VIEW_MAX_DEGREES], and none for anything wider (a whole
     * continent has no single name). Ties go to the place that comes first in the server's list.
     */
    fun summarize(bounds: GeoBounds): AreaSummary {
        var count = 0
        val perPlace = if (places.isEmpty()) null else IntArray(places.size)
        for (i in 0 until size) {
            if (!bounds.contains(latitudes[i], longitudes[i])) continue
            count++
            val id = placeIds[i]
            if (perPlace != null && id >= 0) perPlace[id]++
        }
        val height = bounds.north - bounds.south
        val place = when {
            perPlace == null || count == 0 || height > COUNTRY_VIEW_MAX_DEGREES -> null
            height > CITY_VIEW_MAX_DEGREES -> topCountry(perPlace)
            else -> topPlace(perPlace)
        }
        return AreaSummary(count, place)
    }

    private fun topPlace(perPlace: IntArray): PlaceLabel? {
        var best = -1
        for (id in perPlace.indices) {
            if (perPlace[id] > 0 && (best < 0 || perPlace[id] > perPlace[best])) best = id
        }
        return if (best < 0) null else places[best]
    }

    private fun topCountry(perPlace: IntArray): PlaceLabel? {
        val perCountry = LinkedHashMap<String, Int>()
        for (id in perPlace.indices) {
            val country = places[id].country ?: continue
            if (perPlace[id] > 0) perCountry[country] = (perCountry[country] ?: 0) + perPlace[id]
        }
        val best = perCountry.maxByOrNull { it.value } ?: return null
        return PlaceLabel(city = null, country = best.key)
    }

    /** Index of the marker closest to the given position (longitude distances scaled by latitude), or -1. */
    fun nearest(latitude: Double, longitude: Double): Int {
        val longitudeScale = cos(Math.toRadians(latitude)).coerceAtLeast(0.01)
        var best = -1
        var bestDistance = Double.POSITIVE_INFINITY
        for (i in 0 until size) {
            val dLatitude = latitudes[i] - latitude
            var dLongitude = abs(longitudes[i] - longitude)
            if (dLongitude > 180.0) dLongitude = 360.0 - dLongitude
            dLongitude *= longitudeScale
            val distance = dLatitude * dLatitude + dLongitude * dLongitude
            if (distance < bestDistance) {
                bestDistance = distance
                best = i
            }
        }
        return best
    }

    /**
     * Writes the markers as a GeoJSON FeatureCollection of bare Points (no properties, five decimals, about
     * 1 m), the format a clustering GeoJSON source takes.
     */
    fun writeGeoJson(out: Appendable) {
        out.append("""{"type":"FeatureCollection","features":[""")
        for (i in 0 until size) {
            if (i > 0) out.append(',')
            out.append("""{"type":"Feature","properties":{},"geometry":{"type":"Point","coordinates":[""")
            out.appendDegrees(longitudes[i])
            out.append(',')
            out.appendDegrees(latitudes[i])
            out.append("]}}")
        }
        out.append("]}")
    }

    /**
     * [writeGeoJson] as a String. The builder is sized up front (about 100 characters per marker) so it never
     * regrows, which on a heap this small is the difference between one and three copies of the text.
     */
    fun toGeoJson(): String = StringBuilder(size * GEOJSON_CHARS_PER_MARKER + GEOJSON_OVERHEAD).also(::writeGeoJson).toString()

    companion object {
        /** A view up to this tall (degrees of latitude, roughly a metropolitan region) is named by its city. */
        const val CITY_VIEW_MAX_DEGREES = 6.0

        /** A view up to this tall (roughly a large country) is named by its country; wider views are unnamed. */
        const val COUNTRY_VIEW_MAX_DEGREES = 60.0

        private const val GEOJSON_CHARS_PER_MARKER = 100
        private const val GEOJSON_OVERHEAD = 64

        val EMPTY = MapMarkerIndex(DoubleArray(0), DoubleArray(0), IntArray(0), emptyList())

        /** Compacts [markers]; entries with an impossible position (NaN, out of range) are dropped. */
        fun from(markers: List<MapMarker>): MapMarkerIndex {
            val latitudes = DoubleArray(markers.size)
            val longitudes = DoubleArray(markers.size)
            val placeIds = IntArray(markers.size)
            val places = ArrayList<PlaceLabel>()
            val known = HashMap<PlaceLabel, Int>()
            var count = 0
            for (marker in markers) {
                val latitude = marker.latitude
                val longitude = marker.longitude
                if (!(latitude in -90.0..90.0 && longitude in -180.0..180.0)) continue
                latitudes[count] = latitude
                longitudes[count] = longitude
                val label = PlaceLabel(marker.city.cleaned(), marker.country.cleaned())
                placeIds[count] = if (label.city == null && label.country == null) {
                    -1
                } else {
                    known.getOrPut(label) {
                        places.add(label)
                        places.size - 1
                    }
                }
                count++
            }
            if (count == 0) return EMPTY
            val exact = count == markers.size
            return MapMarkerIndex(
                if (exact) latitudes else latitudes.copyOf(count),
                if (exact) longitudes else longitudes.copyOf(count),
                if (exact) placeIds else placeIds.copyOf(count),
                places,
            )
        }

        private fun String?.cleaned(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

        private fun Appendable.appendDegrees(value: Double) {
            val scaled = Math.round(abs(value) * 100_000.0)
            if (value < 0 && scaled != 0L) append('-')
            val whole = (scaled / 100_000).toInt()
            if (whole >= 100) append('0' + whole / 100)
            if (whole >= 10) append('0' + whole / 10 % 10)
            append('0' + whole % 10)
            append('.')
            val fraction = (scaled % 100_000).toInt()
            append('0' + fraction / 10_000)
            append('0' + fraction / 1_000 % 10)
            append('0' + fraction / 100 % 10)
            append('0' + fraction / 10 % 10)
            append('0' + fraction % 10)
        }
    }
}
