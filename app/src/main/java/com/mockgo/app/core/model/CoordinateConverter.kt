package com.mockgo.app.core.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin coordinate math and datum conversion utilities (WGS-84 <-> GCJ-02 <-> BD-09),
 * plus spherical geodesy (Haversine distance, forward bearing, destination point).
 */
object CoordinateConverter {

    private const val EARTH_RADIUS_M = 6378137.0
    private const val EE = 0.00669342162296594323
    private const val X_PI = PI * 3000.0 / 180.0

    data class LatLngPoint(
        val latitude: Double,
        val longitude: Double
    )

    fun isValidCoordinate(lat: Double, lng: Double): Boolean {
        return !lat.isNaN() && !lng.isNaN() &&
            !lat.isInfinite() && !lng.isInfinite() &&
            lat in -90.0..90.0 && lng in -180.0..180.0
    }

    fun outOfChina(lat: Double, lng: Double): Boolean {
        return lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271
    }

    fun wgs84ToGcj02(lat: Double, lng: Double): LatLngPoint {
        if (outOfChina(lat, lng)) return LatLngPoint(lat, lng)
        val (dLat, dLng) = delta(lat, lng)
        return LatLngPoint(lat + dLat, lng + dLng)
    }

    fun gcj02ToWgs84(lat: Double, lng: Double): LatLngPoint {
        if (outOfChina(lat, lng)) return LatLngPoint(lat, lng)
        val (dLat, dLng) = delta(lat, lng)
        return LatLngPoint(lat - dLat, lng - dLng)
    }

    fun gcj02ToWgs84Exact(lat: Double, lng: Double): LatLngPoint {
        if (outOfChina(lat, lng)) return LatLngPoint(lat, lng)
        var wLat = lat
        var wLng = lng
        repeat(6) {
            val gcj = wgs84ToGcj02(wLat, wLng)
            val diffLat = gcj.latitude - lat
            val diffLng = gcj.longitude - lng
            wLat -= diffLat
            wLng -= diffLng
            if (abs(diffLat) < 1e-8 && abs(diffLng) < 1e-8) {
                return LatLngPoint(wLat, wLng)
            }
        }
        return LatLngPoint(wLat, wLng)
    }

    fun gcj02ToBd09(lat: Double, lng: Double): LatLngPoint {
        val z = sqrt(lng * lng + lat * lat) + 0.00002 * sin(lat * X_PI)
        val theta = atan2(lat, lng) + 0.000003 * cos(lng * X_PI)
        return LatLngPoint(z * sin(theta) + 0.006, z * cos(theta) + 0.0065)
    }

    fun bd09ToGcj02(lat: Double, lng: Double): LatLngPoint {
        val x = lng - 0.0065
        val y = lat - 0.006
        val z = sqrt(x * x + y * y) - 0.00002 * sin(y * X_PI)
        val theta = atan2(y, x) - 0.000003 * cos(x * X_PI)
        return LatLngPoint(z * sin(theta), z * cos(theta))
    }

    fun toWgs84(lat: Double, lng: Double, source: CoordSystem): LatLngPoint {
        return when (source) {
            CoordSystem.WGS84 -> LatLngPoint(lat, lng)
            CoordSystem.GCJ02 -> gcj02ToWgs84Exact(lat, lng)
            CoordSystem.BD09 -> {
                val gcj = bd09ToGcj02(lat, lng)
                gcj02ToWgs84Exact(gcj.latitude, gcj.longitude)
            }
        }
    }

    fun fromWgs84(lat: Double, lng: Double, target: CoordSystem): LatLngPoint {
        return when (target) {
            CoordSystem.WGS84 -> LatLngPoint(lat, lng)
            CoordSystem.GCJ02 -> wgs84ToGcj02(lat, lng)
            CoordSystem.BD09 -> {
                val gcj = wgs84ToGcj02(lat, lng)
                gcj02ToBd09(gcj.latitude, gcj.longitude)
            }
        }
    }

    /**
     * Haversine distance in meters between two WGS-84 points.
     */
    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(rLat1) * cos(rLat2) * sin(dLng / 2) * sin(dLng / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_M * c
    }

    /**
     * Forward azimuth bearing in degrees [0, 360) from point 1 to point 2.
     */
    fun bearingDegrees(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
        if (lat1 == lat2 && lng1 == lng2) return 0f
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLambda = Math.toRadians(lng2 - lng1)
        val y = sin(dLambda) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLambda)
        val brng = Math.toDegrees(atan2(y, x))
        return ((brng + 360.0) % 360.0).toFloat()
    }

    /**
     * Move from (lat, lng) along [bearingDeg] (0 = North, 90 = East) by [distanceMeters].
     */
    fun destinationPoint(
        lat: Double,
        lng: Double,
        bearingDeg: Float,
        distanceMeters: Double
    ): LatLngPoint {
        if (distanceMeters <= 0.0) return LatLngPoint(lat, lng)
        val angularDist = distanceMeters / EARTH_RADIUS_M
        val bearingRad = Math.toRadians(bearingDeg.toDouble())
        val phi1 = Math.toRadians(lat)
        val lambda1 = Math.toRadians(lng)

        val sinPhi1 = sin(phi1)
        val cosPhi1 = cos(phi1)
        val sinAd = sin(angularDist)
        val cosAd = cos(angularDist)

        val sinPhi2 = (sinPhi1 * cosAd + cosPhi1 * sinAd * cos(bearingRad)).coerceIn(-1.0, 1.0)
        val phi2 = asin(sinPhi2)
        val y = sin(bearingRad) * sinAd * cosPhi1
        val x = cosAd - sinPhi1 * sinPhi2
        val lambda2 = lambda1 + atan2(y, x)

        val outLat = Math.toDegrees(phi2)
        var outLng = Math.toDegrees(lambda2)
        outLng = ((outLng + 540.0) % 360.0) - 180.0
        return LatLngPoint(outLat, outLng)
    }

    /**
     * Parse user text like "39.9042, 116.4074" or "116.4074,39.9042" (optional swap if |first| > 90).
     */
    fun parseCoordinateInput(raw: String): LatLngPoint? {
        val cleaned = raw.trim()
            .replace("，", ",")
            .replace(";", ",")
            .replace(Regex("\\s+"), ",")
        val parts = cleaned.split(",").filter { it.isNotBlank() }
        if (parts.size != 2) return null
        val a = parts[0].toDoubleOrNull() ?: return null
        val b = parts[1].toDoubleOrNull() ?: return null
        return when {
            isValidCoordinate(a, b) -> LatLngPoint(a, b)
            isValidCoordinate(b, a) -> LatLngPoint(b, a)
            else -> null
        }
    }

    private fun delta(lat: Double, lng: Double): Pair<Double, Double> {
        var dLat = transformLat(lng - 105.0, lat - 35.0)
        var dLng = transformLng(lng - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * PI
        var magic = sin(radLat)
        magic = 1 - EE * magic * magic
        val sqrtMagic = sqrt(magic)
        dLat = (dLat * 180.0) / ((EARTH_RADIUS_M * (1 - EE)) / (magic * sqrtMagic) * PI)
        dLng = (dLng * 180.0) / (EARTH_RADIUS_M / sqrtMagic * cos(radLat) * PI)
        return dLat to dLng
    }

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLng(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }
}
