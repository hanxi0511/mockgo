package com.mockgo.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GpxParserTest {

    @Test
    fun `parse and export gpx track roundtrip`() {
        val waypoints = listOf(
            RouteWaypoint(39.9042, 116.4074, 42.5),
            RouteWaypoint(39.9142, 116.4174, 48.0),
            RouteWaypoint(39.9242, 116.4274, 51.2)
        )
        val xml = GpxParser.export("测试线路 & <1>", waypoints)
        val result = GpxParser.parse(xml)
        assertTrue(result is GpxParser.ParseResult.Success)
        val doc = (result as GpxParser.ParseResult.Success).document
        assertEquals("测试线路 & <1>", doc.name)
        assertEquals(3, doc.waypoints.size)
        assertEquals(39.9042, doc.waypoints[0].latitude, 1e-6)
        assertEquals(116.4274, doc.waypoints[2].longitude, 1e-6)
        assertEquals(48.0, doc.waypoints[1].altitude, 1e-2)
    }

    @Test
    fun `rejects invalid coordinate or elevation or too few points`() {
        val badLat = """<gpx><trk><trkseg><trkpt lat="120.0" lon="116.0"/><trkpt lat="39.0" lon="116.0"/></trkseg></trk></gpx>"""
        assertTrue(GpxParser.parse(badLat) is GpxParser.ParseResult.Error)

        val badEle = """<gpx><trk><trkseg><trkpt lat="39.0" lon="116.0"><ele>abc</ele></trkpt><trkpt lat="39.1" lon="116.1"/></trkseg></trk></gpx>"""
        assertTrue(GpxParser.parse(badEle) is GpxParser.ParseResult.Error)

        val onePoint = """<gpx><wpt lat="39.0" lon="116.0"/></gpx>"""
        assertTrue(GpxParser.parse(onePoint) is GpxParser.ParseResult.Error)
    }
}
