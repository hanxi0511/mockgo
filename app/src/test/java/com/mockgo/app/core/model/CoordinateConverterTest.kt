package com.mockgo.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoordinateConverterTest {

    @Test
    fun `wgs84 gcj02 roundtrip inside china is sub-meter accurate`() {
        val lat = 39.9042
        val lng = 116.4074
        val gcj = CoordinateConverter.wgs84ToGcj02(lat, lng)
        assertTrue(gcj.latitude != lat || gcj.longitude != lng)

        val back = CoordinateConverter.gcj02ToWgs84Exact(gcj.latitude, gcj.longitude)
        assertEquals(lat, back.latitude, 1e-6)
        assertEquals(lng, back.longitude, 1e-6)
    }

    @Test
    fun `bd09 roundtrip through toWgs84 and fromWgs84`() {
        val lat = 31.2304
        val lng = 121.4737
        val bd = CoordinateConverter.fromWgs84(lat, lng, CoordSystem.BD09)
        val back = CoordinateConverter.toWgs84(bd.latitude, bd.longitude, CoordSystem.BD09)
        assertEquals(lat, back.latitude, 2e-5)
        assertEquals(lng, back.longitude, 2e-5)
    }

    @Test
    fun `outside china coordinates remain unchanged`() {
        val londonLat = 51.5074
        val londonLng = -0.1278
        assertTrue(CoordinateConverter.outOfChina(londonLat, londonLng))
        val gcj = CoordinateConverter.wgs84ToGcj02(londonLat, londonLng)
        assertEquals(londonLat, gcj.latitude, 0.0)
        assertEquals(londonLng, gcj.longitude, 0.0)
    }

    @Test
    fun `geodesic distance bearing and destination point are consistent`() {
        val startLat = 39.9042
        val startLng = 116.4074
        val dest = CoordinateConverter.destinationPoint(startLat, startLng, 90f, 1000.0)
        val dist = CoordinateConverter.distanceMeters(startLat, startLng, dest.latitude, dest.longitude)
        val bearing = CoordinateConverter.bearingDegrees(startLat, startLng, dest.latitude, dest.longitude)

        assertEquals(1000.0, dist, 1.0)
        assertEquals(90.0f, bearing, 0.5f)
    }

    @Test
    fun `parseCoordinateInput supports common formats and rejects invalid values`() {
        val p1 = CoordinateConverter.parseCoordinateInput("39.9042, 116.4074")
        assertNotNull(p1)
        assertEquals(39.9042, p1!!.latitude, 1e-6)
        assertEquals(116.4074, p1.longitude, 1e-6)

        val p2 = CoordinateConverter.parseCoordinateInput("116.4074，39.9042")
        assertNotNull(p2)
        assertEquals(39.9042, p2!!.latitude, 1e-6)
        assertEquals(116.4074, p2.longitude, 1e-6)

        assertNull(CoordinateConverter.parseCoordinateInput("95.0, 200.0"))
        assertNull(CoordinateConverter.parseCoordinateInput("not a coord"))
        assertFalse(CoordinateConverter.isValidCoordinate(Double.NaN, 0.0))
    }
}
