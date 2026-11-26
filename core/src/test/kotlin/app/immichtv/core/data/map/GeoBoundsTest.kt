package app.immichtv.core.data.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class GeoBoundsTest {

    @Test
    fun bboxParameterIsWestSouthEastNorth() {
        // The example from the Immich API spec.
        val bounds = GeoBounds(west = 11.075683, south = 49.416711, east = 11.117589, north = 49.454875)

        assertEquals("11.075683,49.416711,11.117589,49.454875", bounds.toBboxParam())
    }

    @Test
    fun bboxParameterRoundsToSixDecimalsAndTrimsZeros() {
        val bounds = GeoBounds(west = -122.5, south = 37.123456789, east = -122.0, north = 38.0)

        assertEquals("-122.5,37.123457,-122,38", bounds.toBboxParam())
    }

    @Test
    fun bboxParameterNeverPrintsNegativeZero() {
        val bounds = GeoBounds(west = -0.0, south = -0.0000004, east = 0.0000004, north = 1.0)

        assertEquals("0,0,0,1", bounds.toBboxParam())
    }

    @Test
    fun bboxParameterUsesADotWhateverTheDeviceLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("8.5,47.25,9.5,48.75", GeoBounds(8.5, 47.25, 9.5, 48.75).toBboxParam())
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            assertEquals("8.5,47.25,9.5,48.75", GeoBounds(8.5, 47.25, 9.5, 48.75).toBboxParam())
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun parseReadsWhatToBboxParamWrites() {
        val bounds = GeoBounds(west = 177.5, south = -18.75, east = -178.25, north = -16.5)

        assertEquals(bounds, GeoBounds.parse(bounds.toBboxParam()))
    }

    @Test
    fun parseRejectsMalformedAndOutOfRangeBoxes() {
        assertNull(GeoBounds.parse(""))
        assertNull(GeoBounds.parse("1,2,3"))
        assertNull(GeoBounds.parse("1,2,3,4,5"))
        assertNull(GeoBounds.parse("a,2,3,4"))
        assertNull(GeoBounds.parse("NaN,2,3,4"))
        assertNull(GeoBounds.parse("-181,0,10,10"))
        assertNull(GeoBounds.parse("0,0,181,10"))
        assertNull(GeoBounds.parse("0,-91,10,10"))
        assertNull(GeoBounds.parse("0,0,10,91"))
        assertNull(GeoBounds.parse("0,10,10,5"))
    }

    @Test
    fun parseAcceptsAWestEdgeEastOfTheEastEdgeForAntimeridianBoxes() {
        assertNotNull(GeoBounds.parse("170,-20,-170,20"))
        assertNotNull(GeoBounds.parse(" 1 , 2 , 3 , 4 "))
    }

    @Test
    fun aMapPannedPastTheAntimeridianIsWrappedIntoRange() {
        val bounds = GeoBounds.normalized(west = 170.0, south = -10.0, east = 190.0, north = 10.0)

        assertEquals(GeoBounds(170.0, -10.0, -170.0, 10.0), bounds)
        assertEquals("170,-10,-170,10", bounds.toBboxParam())
    }

    @Test
    fun aMapPannedWestPastTheAntimeridianIsWrappedToo() {
        val bounds = GeoBounds.normalized(west = -190.0, south = 0.0, east = -170.0, north = 5.0)

        assertEquals(GeoBounds(170.0, 0.0, -170.0, 5.0), bounds)
    }

    @Test
    fun aWorldWideViewBecomesTheFullLongitudeRange() {
        assertEquals(GeoBounds(-180.0, -60.0, 180.0, 80.0), GeoBounds.normalized(-200.0, -60.0, 200.0, 80.0))
        assertEquals(GeoBounds(-180.0, -60.0, 180.0, 80.0), GeoBounds.normalized(-180.0, -60.0, 180.0, 80.0))
        assertEquals(GeoBounds(-180.0, -90.0, 180.0, 90.0), GeoBounds.normalized(-400.0, -95.0, 400.0, 95.0))
    }

    @Test
    fun anEastEdgeOfExactly180StaysThere() {
        assertEquals(GeoBounds(170.0, 0.0, 180.0, 1.0), GeoBounds.normalized(170.0, 0.0, 180.0, 1.0))
    }

    @Test
    fun latitudesAreClampedAndOrdered() {
        assertEquals(GeoBounds(10.0, -90.0, 20.0, 90.0), GeoBounds.normalized(10.0, 95.0, 20.0, -95.0))
    }

    @Test
    fun nonFiniteBoundsFallBackToTheWholeWorld() {
        assertEquals(GeoBounds.WORLD, GeoBounds.normalized(Double.NaN, 0.0, 10.0, 10.0))
        assertEquals(GeoBounds.WORLD, GeoBounds.normalized(0.0, 0.0, Double.POSITIVE_INFINITY, 10.0))
    }

    @Test
    fun normalizedBoundsAlwaysFormAValidBboxParameter() {
        val views = listOf(
            doubleArrayOf(-540.0, -100.0, -500.0, 100.0),
            doubleArrayOf(179.0, 10.0, 541.0, 20.0),
            doubleArrayOf(-0.5, -0.5, 0.5, 0.5),
            doubleArrayOf(350.0, -1.0, 370.0, 1.0),
        )
        for (view in views) {
            val param = GeoBounds.normalized(view[0], view[1], view[2], view[3]).toBboxParam()
            assertNotNull("$param from ${view.toList()}", GeoBounds.parse(param))
        }
    }

    @Test
    fun containsIsInclusiveOfTheEdges() {
        val bounds = GeoBounds(west = 10.0, south = 20.0, east = 30.0, north = 40.0)

        assertTrue(bounds.contains(latitude = 30.0, longitude = 20.0))
        assertTrue(bounds.contains(latitude = 20.0, longitude = 10.0))
        assertTrue(bounds.contains(latitude = 40.0, longitude = 30.0))
        assertFalse(bounds.contains(latitude = 40.1, longitude = 20.0))
        assertFalse(bounds.contains(latitude = 30.0, longitude = 9.9))
    }

    @Test
    fun containsHandlesBoxesAcrossTheAntimeridian() {
        val fiji = GeoBounds(west = 170.0, south = -20.0, east = -170.0, north = 20.0)

        assertTrue(fiji.contains(latitude = 0.0, longitude = 175.0))
        assertTrue(fiji.contains(latitude = 0.0, longitude = -175.0))
        assertTrue(fiji.contains(latitude = 0.0, longitude = 180.0))
        assertFalse(fiji.contains(latitude = 0.0, longitude = 0.0))
        assertFalse(fiji.contains(latitude = 25.0, longitude = 175.0))
    }

    @Test
    fun aroundIsAboutTheRequestedRadius() {
        val paris = GeoPoint(latitude = 48.8566, longitude = 2.3522)

        val box = GeoBounds.around(paris, radiusMeters = 100.0)

        assertTrue(box.contains(paris.latitude, paris.longitude))
        // 100 m is about 0.0009 degrees of latitude, and about 0.0014 of longitude at 49 degrees north.
        assertEquals(2 * 0.000898, box.north - box.south, 0.00002)
        assertEquals(2 * 0.001366, box.east - box.west, 0.00005)
    }

    @Test
    fun aroundAPointOnTheAntimeridianCrossesIt() {
        val box = GeoBounds.around(GeoPoint(latitude = 0.0, longitude = 179.9995), radiusMeters = 200.0)

        assertTrue(box.west > box.east)
        assertTrue(box.contains(0.0, 179.9995))
        assertTrue(box.contains(0.0, -179.9995))
        assertNotNull(GeoBounds.parse(box.toBboxParam()))
    }

    @Test
    fun aroundAPointAtAPoleStaysWithinTheWorld() {
        val box = GeoBounds.around(GeoPoint(latitude = 90.0, longitude = 10.0), radiusMeters = 500.0)

        assertEquals(90.0, box.north, 0.0)
        assertNotNull(GeoBounds.parse(box.toBboxParam()))
    }
}
