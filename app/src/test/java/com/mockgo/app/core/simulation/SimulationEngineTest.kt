package com.mockgo.app.core.simulation

import com.mockgo.app.core.model.CoordinateConverter
import com.mockgo.app.core.model.RouteWaypoint
import com.mockgo.app.core.model.SimulationConfig
import com.mockgo.app.core.model.SimulationMode
import com.mockgo.app.core.model.SpeedMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SimulationEngineTest {

    @Test
    fun `single point simulation respects config bounds and jitter`() {
        val engine = SimulationEngine(Random(42))
        val cfg = SimulationConfig(
            defaultAltitude = 55.0,
            defaultBearing = 120f,
            gpsAccuracyBase = 4.5f,
            minSatellites = 9,
            maxSatellites = 14,
            jitterMeters = 2.0f
        )
        engine.updateConfig(cfg)
        engine.startPoint(39.9042, 116.4074)

        repeat(20) {
            val st = engine.step(500L)
            assertEquals(SimulationMode.POINT, st.mode)
            val pt = st.currentPoint
            assertNotNull(pt)
            val drift = CoordinateConverter.distanceMeters(39.9042, 116.4074, pt!!.latitude, pt.longitude)
            assertTrue("Drift $drift exceeded jitter bound", drift <= 2.1)
            assertEquals(55.0, pt.altitude, 0.01)
            assertEquals(120f, pt.bearing, 0.01f)
            assertTrue(pt.satelliteCount in 9..14)
        }
    }

    @Test
    fun `joystick moves point north and east accurately`() {
        val engine = SimulationEngine(Random(1))
        engine.updateConfig(
            SimulationConfig(
                speedMode = SpeedMode.WALK,
                walkSpeed = 2.0f,
                jitterMeters = 0f
            )
        )
        engine.startPoint(39.9042, 116.4074)
        engine.setJoystickVisible(true)
        engine.setJoystickVector(0f, 1.0f) // North at 2 m/s

        val st1 = engine.step(10_000L) // 20 meters North
        val pt1 = st1.currentPoint!!
        assertTrue(pt1.latitude > 39.9042)
        assertEquals(2.0f, pt1.speed, 0.01f)
        val dist = CoordinateConverter.distanceMeters(39.9042, 116.4074, pt1.latitude, pt1.longitude)
        assertEquals(20.0, dist, 0.2)

        // Release joystick -> speed returns to 0 and point stays still
        engine.setJoystickVector(0f, 0f)
        val st2 = engine.step(5_000L)
        assertEquals(0f, st2.currentPoint!!.speed, 0.01f)
        assertEquals(pt1.latitude, st2.currentPoint!!.latitude, 1e-8)
    }

    @Test
    fun `route simulation interpolates pauses resumes and stops or loops`() {
        val engine = SimulationEngine(Random(7))
        engine.updateConfig(
            SimulationConfig(
                speedMode = SpeedMode.DRIVE,
                driveSpeed = 10.0f,
                jitterMeters = 0f,
                loopRoute = false
            )
        )
        val p0 = RouteWaypoint(39.9000, 116.4000, 10.0)
        val p1 = CoordinateConverter.destinationPoint(p0.latitude, p0.longitude, 90f, 100.0)
        val waypoints = listOf(p0, RouteWaypoint(p1.latitude, p1.longitude, 20.0))

        engine.startRoute("East100", waypoints)
        val mid = engine.step(5_000L) // 50m / 100m
        assertEquals(SimulationMode.ROUTE, mid.mode)
        assertEquals(0.5f, mid.routeProgress, 0.05f)
        assertEquals(15.0, mid.currentPoint!!.altitude, 0.5)

        engine.pauseRoute()
        val paused = engine.step(5_000L)
        assertTrue(paused.isPaused)
        assertEquals(mid.currentPoint!!.longitude, paused.currentPoint!!.longitude, 1e-7)

        engine.resumeRoute()
        val finished = engine.step(6_000L) // reaches 100m -> holds destination in POINT mode
        assertEquals(SimulationMode.POINT, finished.mode)
        assertEquals(p1.longitude, finished.currentPoint!!.longitude, 1e-6)
    }

    @Test
    fun `loopRoute wraps route back to start`() {
        val engine = SimulationEngine(Random(9))
        engine.updateConfig(
            SimulationConfig(
                speedMode = SpeedMode.DRIVE,
                driveSpeed = 20.0f,
                jitterMeters = 0f,
                loopRoute = true
            )
        )
        val p0 = RouteWaypoint(39.9000, 116.4000, 10.0)
        val p1 = CoordinateConverter.destinationPoint(p0.latitude, p0.longitude, 0f, 40.0)
        engine.startRoute("Loop40", listOf(p0, RouteWaypoint(p1.latitude, p1.longitude, 10.0)))

        val afterLoop = engine.step(3_000L) // 60m > 40m -> wraps
        assertEquals(SimulationMode.ROUTE, afterLoop.mode)
        assertTrue(afterLoop.routeProgress < 0.2f)
    }
}
