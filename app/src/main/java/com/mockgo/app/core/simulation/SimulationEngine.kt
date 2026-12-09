package com.mockgo.app.core.simulation

import com.mockgo.app.core.model.CoordinateConverter
import com.mockgo.app.core.model.RouteWaypoint
import com.mockgo.app.core.model.SimPoint
import com.mockgo.app.core.model.SimulationConfig
import com.mockgo.app.core.model.SimulationMode
import com.mockgo.app.core.model.SimulationState
import kotlin.math.max
import kotlin.random.Random

/**
 * Pure Kotlin simulation state machine supporting:
 * 1) Single-point simulation with configurable jitter, altitude, bearing, accuracy, and satellite count
 * 2) Real-time joystick directional movement
 * 3) Multi-waypoint route playback with linear interpolation, speed overrides, pause/resume, and loop mode
 */
class SimulationEngine(
    private val random: Random = Random.Default
) {
    private var config: SimulationConfig = SimulationConfig()
    private var mode: SimulationMode = SimulationMode.IDLE
    private var isPaused: Boolean = false
    private var joystickVisible: Boolean = false

    private var baseLat: Double = 0.0
    private var baseLng: Double = 0.0
    private var baseAlt: Double = 35.0
    private var currentBearing: Float = 0f

    private var joystickAngleDeg: Float = 0f
    private var joystickStrength: Float = 0f

    private var activeRouteName: String? = null
    private var waypoints: List<RouteWaypoint> = emptyList()
    private var segmentDistances: List<Double> = emptyList()
    private var totalRouteDistanceM: Double = 0.0
    private var currentSegmentIndex: Int = 0
    private var segmentProgressM: Double = 0.0
    private var traveledDistanceM: Double = 0.0

    fun updateConfig(newConfig: SimulationConfig) {
        config = newConfig
    }

    fun setJoystickVisible(visible: Boolean) {
        joystickVisible = visible
        if (!visible) {
            joystickStrength = 0f
        }
    }

    fun setJoystickVector(angleDeg: Float, strength: Float) {
        joystickAngleDeg = ((angleDeg % 360f) + 360f) % 360f
        joystickStrength = strength.coerceIn(0f, 1f)
    }

    fun startPoint(lat: Double, lng: Double, altitude: Double? = null, bearing: Float? = null): SimulationState {
        require(CoordinateConverter.isValidCoordinate(lat, lng)) {
            "Invalid coordinates: $lat, $lng"
        }
        mode = SimulationMode.POINT
        isPaused = false
        baseLat = lat
        baseLng = lng
        baseAlt = altitude ?: config.defaultAltitude
        currentBearing = bearing ?: config.defaultBearing
        activeRouteName = null
        waypoints = emptyList()
        segmentDistances = emptyList()
        totalRouteDistanceM = 0.0
        traveledDistanceM = 0.0
        currentSegmentIndex = 0
        segmentProgressM = 0.0
        return buildState(buildEmittedPoint(0f), null)
    }

    fun startRoute(name: String, points: List<RouteWaypoint>): SimulationState {
        require(points.size >= 2) { "Route requires at least 2 waypoints" }
        val segs = ArrayList<Double>(points.size - 1)
        var total = 0.0
        for (i in 0 until points.lastIndex) {
            val d = CoordinateConverter.distanceMeters(
                points[i].latitude,
                points[i].longitude,
                points[i + 1].latitude,
                points[i + 1].longitude
            )
            segs.add(d)
            total += d
        }
        mode = SimulationMode.ROUTE
        isPaused = false
        activeRouteName = name
        waypoints = points
        segmentDistances = segs
        totalRouteDistanceM = total
        currentSegmentIndex = 0
        segmentProgressM = 0.0
        traveledDistanceM = 0.0

        baseLat = points.first().latitude
        baseLng = points.first().longitude
        baseAlt = points.first().altitude
        currentBearing = CoordinateConverter.bearingDegrees(
            points[0].latitude,
            points[0].longitude,
            points[1].latitude,
            points[1].longitude
        )
        return buildState(buildEmittedPoint(config.currentSpeedMetersPerSec()), null)
    }

    fun pauseRoute() {
        if (mode == SimulationMode.ROUTE) {
            isPaused = true
        }
    }

    fun resumeRoute() {
        if (mode == SimulationMode.ROUTE) {
            isPaused = false
        }
    }

    fun stop(): SimulationState {
        mode = SimulationMode.IDLE
        isPaused = false
        joystickStrength = 0f
        activeRouteName = null
        waypoints = emptyList()
        segmentDistances = emptyList()
        totalRouteDistanceM = 0.0
        traveledDistanceM = 0.0
        currentSegmentIndex = 0
        segmentProgressM = 0.0
        return SimulationState(
            mode = SimulationMode.IDLE,
            joystickVisible = joystickVisible
        )
    }

    fun snapshot(lastError: String? = null): SimulationState {
        if (mode == SimulationMode.IDLE) {
            return SimulationState(
                mode = SimulationMode.IDLE,
                joystickVisible = joystickVisible,
                lastError = lastError
            )
        }
        val currentSpeed = when {
            mode == SimulationMode.ROUTE && !isPaused -> activeRouteSpeed()
            joystickStrength > 0.05f -> config.currentSpeedMetersPerSec() * joystickStrength
            else -> 0f
        }
        return buildState(buildEmittedPoint(currentSpeed), lastError)
    }

    /**
     * Advances simulation state by [deltaMs] and returns the next state & emitted SimPoint.
     */
    fun step(deltaMs: Long): SimulationState {
        if (mode == SimulationMode.IDLE) return snapshot()
        val dtSec = (deltaMs.coerceAtLeast(1L)) / 1000.0
        var emittedSpeed = 0f

        when (mode) {
            SimulationMode.POINT -> {
                if (joystickStrength > 0.05f) {
                    val speed = config.currentSpeedMetersPerSec() * joystickStrength
                    val distM = speed * dtSec
                    val moved = CoordinateConverter.destinationPoint(
                        baseLat,
                        baseLng,
                        joystickAngleDeg,
                        distM
                    )
                    baseLat = moved.latitude
                    baseLng = moved.longitude
                    currentBearing = joystickAngleDeg
                    emittedSpeed = speed
                }
            }

            SimulationMode.ROUTE -> {
                if (!isPaused && waypoints.size >= 2) {
                    val speed = activeRouteSpeed()
                    emittedSpeed = speed
                    var remainingMoveM = speed * dtSec

                    while (remainingMoveM > 0.0 && currentSegmentIndex < segmentDistances.size) {
                        val segLen = segmentDistances[currentSegmentIndex]
                        if (segLen <= 1e-4) {
                            currentSegmentIndex++
                            segmentProgressM = 0.0
                            continue
                        }
                        val leftInSeg = segLen - segmentProgressM
                        if (remainingMoveM < leftInSeg) {
                            segmentProgressM += remainingMoveM
                            traveledDistanceM += remainingMoveM
                            remainingMoveM = 0.0
                        } else {
                            remainingMoveM -= leftInSeg
                            traveledDistanceM += leftInSeg
                            currentSegmentIndex++
                            segmentProgressM = 0.0
                        }
                    }

                    if (currentSegmentIndex >= segmentDistances.size) {
                        if (config.loopRoute) {
                            currentSegmentIndex = 0
                            segmentProgressM = 0.0
                            traveledDistanceM = 0.0
                            updatePointAlongCurrentSegment()
                        } else {
                            val endPt = waypoints.last()
                            baseLat = endPt.latitude
                            baseLng = endPt.longitude
                            baseAlt = endPt.altitude
                            traveledDistanceM = totalRouteDistanceM
                            // Hold at destination as single point so location remains stable
                            mode = SimulationMode.POINT
                            isPaused = false
                            emittedSpeed = 0f
                        }
                    } else {
                        updatePointAlongCurrentSegment()
                    }
                }
            }

            SimulationMode.IDLE -> Unit
        }

        return buildState(buildEmittedPoint(emittedSpeed), null)
    }

    private fun activeRouteSpeed(): Float {
        val wpSpeed = waypoints.getOrNull(currentSegmentIndex)?.speedOverride
        return (wpSpeed?.takeIf { it > 0f } ?: config.currentSpeedMetersPerSec()).coerceAtLeast(0.1f)
    }

    private fun updatePointAlongCurrentSegment() {
        val start = waypoints[currentSegmentIndex]
        val end = waypoints[currentSegmentIndex + 1]
        val segLen = max(1e-4, segmentDistances[currentSegmentIndex])
        val ratio = (segmentProgressM / segLen).coerceIn(0.0, 1.0)
        baseLat = start.latitude + (end.latitude - start.latitude) * ratio
        baseLng = start.longitude + (end.longitude - start.longitude) * ratio
        baseAlt = start.altitude + (end.altitude - start.altitude) * ratio
        currentBearing = CoordinateConverter.bearingDegrees(
            start.latitude,
            start.longitude,
            end.latitude,
            end.longitude
        )
    }

    private fun buildEmittedPoint(speedMps: Float): SimPoint {
        val jitterDist = if (config.jitterMeters > 0f) {
            random.nextDouble(0.0, config.jitterMeters.toDouble())
        } else {
            0.0
        }
        val jitterAngle = if (jitterDist > 0.0) random.nextFloat() * 360f else 0f
        val pt = CoordinateConverter.destinationPoint(baseLat, baseLng, jitterAngle, jitterDist)

        val satMin = config.minSatellites.coerceIn(1, 32)
        val satMax = config.maxSatellites.coerceAtLeast(satMin)
        val satCount = if (satMin == satMax) satMin else random.nextInt(satMin, satMax + 1)

        return SimPoint(
            latitude = pt.latitude,
            longitude = pt.longitude,
            altitude = baseAlt,
            bearing = currentBearing,
            speed = speedMps,
            horizontalAccuracy = config.gpsAccuracyBase,
            verticalAccuracy = config.gpsVerticalAccuracy,
            speedAccuracy = config.speedAccuracyFactor,
            satelliteCount = satCount
        )
    }

    private fun buildState(point: SimPoint, lastError: String?): SimulationState {
        val progress = when {
            mode == SimulationMode.ROUTE && totalRouteDistanceM > 0.0 ->
                (traveledDistanceM / totalRouteDistanceM).toFloat().coerceIn(0f, 1f)
            mode == SimulationMode.POINT && activeRouteName != null -> 1f
            else -> 0f
        }
        return SimulationState(
            mode = mode,
            isPaused = isPaused,
            joystickVisible = joystickVisible,
            currentPoint = point,
            activeRouteName = activeRouteName,
            routeProgress = progress,
            routeDistanceTotalM = totalRouteDistanceM,
            routeDistanceTraveledM = traveledDistanceM,
            lastError = lastError
        )
    }
}
