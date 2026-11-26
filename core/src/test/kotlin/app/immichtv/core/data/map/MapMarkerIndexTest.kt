package app.immichtv.core.data.map

import app.immichtv.core.data.MapMarker
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MapMarkerIndexTest {

    private fun marker(latitude: Double, longitude: Double, city: String? = null, country: String? = null, id: String = "a") =
        MapMarker(assetId = id, latitude = latitude, longitude = longitude, city = city, country = country)

    @Test
    fun anEmptyListGivesAnEmptyIndex() {
        val index = MapMarkerIndex.from(emptyList())

        assertEquals(0, index.size)
        assertNull(index.bounds())
        assertEquals(AreaSummary(0, null), index.summarize(GeoBounds.WORLD))
        assertEquals("""{"type":"FeatureCollection","features":[]}""", index.toGeoJson())
    }

    @Test
    fun markersWithImpossiblePositionsAreDropped() {
        val index = MapMarkerIndex.from(
            listOf(
                marker(95.0, 0.0),
                marker(0.0, 181.0),
                marker(Double.NaN, 10.0),
                marker(10.0, Double.POSITIVE_INFINITY),
                marker(10.0, 20.0),
                marker(-90.0, -180.0),
            ),
        )

        assertEquals(2, index.size)
        assertEquals(10.0, index.latitude(0), 0.0)
        assertEquals(20.0, index.longitude(0), 0.0)
        assertEquals(-180.0, index.longitude(1), 0.0)
    }

    @Test
    fun boundsCoverEveryMarker() {
        val index = MapMarkerIndex.from(listOf(marker(10.0, 20.0), marker(-5.0, 40.0), marker(30.0, -15.0)))

        assertEquals(GeoBounds(west = -15.0, south = -5.0, east = 40.0, north = 30.0), index.bounds())
    }

    @Test
    fun blankPlacesAreTreatedAsNoPlace() {
        val index = MapMarkerIndex.from(listOf(marker(1.0, 1.0, city = "  ", country = ""), marker(2.0, 2.0, city = " Paris ", country = "France")))

        assertNull(index.place(0))
        assertEquals(PlaceLabel("Paris", "France"), index.place(1))
        assertEquals("Paris, France", index.place(1)?.title)
    }

    @Test
    fun aPlaceTitleNamesWhicheverPartsAreKnown() {
        assertEquals("France", PlaceLabel(null, "France").title)
        assertEquals("Paris", PlaceLabel("Paris", null).title)
        assertNull(PlaceLabel(null, null).title)
    }

    @Test
    fun summarizeCountsTheMarkersInsideTheBounds() {
        val index = MapMarkerIndex.from(listOf(marker(10.0, 10.0), marker(11.0, 11.0), marker(50.0, 50.0), marker(-10.0, -10.0)))

        assertEquals(2, index.summarize(GeoBounds(west = 5.0, south = 5.0, east = 15.0, north = 15.0)).count)
        assertEquals(4, index.summarize(GeoBounds.WORLD).count)
        assertEquals(0, index.summarize(GeoBounds(west = 100.0, south = 0.0, east = 110.0, north = 10.0)).count)
    }

    @Test
    fun summarizeCountsAcrossTheAntimeridian() {
        val index = MapMarkerIndex.from(listOf(marker(0.0, 175.0), marker(0.0, -175.0), marker(0.0, 0.0)))

        val fiji = GeoBounds(west = 170.0, south = -10.0, east = -170.0, north = 10.0)

        assertEquals(2, index.summarize(fiji).count)
    }

    @Test
    fun aCityViewIsNamedAfterItsMostCommonCity() {
        val index = MapMarkerIndex.from(
            listOf(
                marker(48.85, 2.35, "Paris", "France"),
                marker(48.86, 2.34, "Paris", "France"),
                marker(48.80, 2.12, "Versailles", "France"),
                marker(48.70, 2.20, "Palaiseau", "France"),
                marker(48.69, 2.21, "Palaiseau", "France"),
                marker(48.68, 2.22, "Palaiseau", "France"),
            ),
        )

        val summary = index.summarize(GeoBounds(west = 1.0, south = 48.0, east = 3.0, north = 49.0))

        assertEquals(AreaSummary(6, PlaceLabel("Palaiseau", "France")), summary)
    }

    @Test
    fun aTieGoesToThePlaceListedFirst() {
        val index = MapMarkerIndex.from(
            listOf(marker(1.0, 1.0, "Oslo", "Norway"), marker(1.1, 1.1, "Bergen", "Norway")),
        )

        assertEquals(PlaceLabel("Oslo", "Norway"), index.summarize(GeoBounds(0.0, 0.0, 2.0, 2.0)).place)
    }

    @Test
    fun aRegionalViewIsNamedAfterItsMostCommonCountry() {
        val index = MapMarkerIndex.from(
            listOf(
                marker(48.85, 2.35, "Paris", "France"),
                marker(45.76, 4.84, "Lyon", "France"),
                marker(43.30, 5.37, "Marseille", "France"),
                marker(41.90, 12.50, "Rome", "Italy"),
                marker(41.90, 12.49, "Rome", "Italy"),
            ),
        )

        // Rome is the busiest city, but France has more photos: a view this size is named by country.
        val summary = index.summarize(GeoBounds(west = 0.0, south = 40.0, east = 15.0, north = 50.0))

        assertEquals(AreaSummary(5, PlaceLabel(city = null, country = "France")), summary)
    }

    @Test
    fun aViewAsWideAsAContinentHasNoName() {
        val index = MapMarkerIndex.from(listOf(marker(48.85, 2.35, "Paris", "France"), marker(35.68, 139.69, "Tokyo", "Japan")))

        val summary = index.summarize(GeoBounds(west = -20.0, south = -10.0, east = 160.0, north = 70.0))

        assertEquals(AreaSummary(2, null), summary)
    }

    @Test
    fun markersWithoutAPlaceAreCountedButNotNamed() {
        val index = MapMarkerIndex.from(listOf(marker(10.0, 10.0), marker(10.1, 10.1)))

        assertEquals(AreaSummary(2, null), index.summarize(GeoBounds(9.0, 9.0, 11.0, 11.0)))
    }

    @Test
    fun nearestFindsTheClosestMarker() {
        val index = MapMarkerIndex.from(listOf(marker(10.0, 10.0), marker(10.0, 20.0), marker(-30.0, 10.0)))

        assertEquals(1, index.nearest(latitude = 10.2, longitude = 19.0))
        assertEquals(2, index.nearest(latitude = -29.0, longitude = 11.0))
        assertEquals(-1, MapMarkerIndex.EMPTY.nearest(0.0, 0.0))
    }

    @Test
    fun nearestWrapsAroundTheAntimeridian() {
        val index = MapMarkerIndex.from(listOf(marker(0.0, -179.9), marker(0.0, 170.0)))

        assertEquals(0, index.nearest(latitude = 0.0, longitude = 179.9))
    }

    @Test
    fun geoJsonIsAFeatureCollectionOfPoints() {
        val index = MapMarkerIndex.from(listOf(marker(44.146094, 9.643879), marker(-33.8688, 151.2093)))

        val root = Json.parseToJsonElement(index.toGeoJson()).jsonObject
        val features = root.getValue("features").jsonArray

        assertEquals("FeatureCollection", root.getValue("type").jsonPrimitive.content)
        assertEquals(2, features.size)
        features.forEach { feature ->
            val obj = feature.jsonObject
            assertEquals("Feature", obj.getValue("type").jsonPrimitive.content)
            assertEquals(JsonObject(emptyMap()), obj.getValue("properties"))
            assertEquals("Point", obj.getValue("geometry").jsonObject.getValue("type").jsonPrimitive.content)
        }
        // GeoJSON positions are longitude first.
        assertEquals(listOf(9.64388, 44.14609), coordinates(features, 0))
        assertEquals(listOf(151.2093, -33.8688), coordinates(features, 1))
    }

    @Test
    fun geoJsonKeepsEveryCoordinateWithinAMetre() {
        val random = Random(42)
        val markers = List(2_000) { marker(random.nextDouble(-90.0, 90.0), random.nextDouble(-180.0, 180.0)) }
        val index = MapMarkerIndex.from(markers)

        val features = Json.parseToJsonElement(index.toGeoJson()).jsonObject.getValue("features").jsonArray

        assertEquals(markers.size, features.size)
        markers.forEachIndexed { i, m ->
            val (longitude, latitude) = coordinates(features, i)
            assertEquals("longitude of marker $i", m.longitude, longitude, 0.000006)
            assertEquals("latitude of marker $i", m.latitude, latitude, 0.000006)
        }
    }

    @Test
    fun geoJsonFormatsTheEdgesOfTheCoordinateRange() {
        val index = MapMarkerIndex.from(
            listOf(
                marker(-90.0, -180.0),
                marker(90.0, 180.0),
                marker(0.0, 0.0),
                marker(-0.000001, -0.000001),
                marker(5.5, 100.0),
                marker(12.345678, -9.87654321),
            ),
        )

        val json = index.toGeoJson()

        listOf(
            "[-180.00000,-90.00000]",
            "[180.00000,90.00000]",
            "[0.00000,0.00000]",
            "[100.00000,5.50000]",
            "[-9.87654,12.34568]",
        ).forEach { assertTrue("$it in $json", json.contains(it)) }
        assertEquals(-1, json.indexOf("-0.0"))
    }

    private fun coordinates(features: JsonArray, index: Int): List<Double> =
        features[index].jsonObject.getValue("geometry").jsonObject.getValue("coordinates").jsonArray.map { it.jsonPrimitive.double }
}
