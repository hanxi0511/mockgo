package com.mockgo.app.core.model

enum class SpeedMode(val label: String, val defaultMetersPerSec: Float) {
    WALK("步行", 1.5f),
    RUN("跑步", 3.5f),
    BIKE("骑行", 6.5f),
    DRIVE("驾车", 15.0f)
}

enum class JoystickStyle {
    CIRCLE,
    DPAD
}

enum class CoordSystem(val label: String) {
    WGS84("WGS-84 (GPS原始)"),
    GCJ02("GCJ-02 (国测局)"),
    BD09("BD-09 (百度)")
}

enum class MapLayerType(val label: String) {
    STANDARD("标准地图 (矢量/街道)"),
    TOPO("夜间矢量 / 备选街道"),
    SATELLITE("卫星影像")
}

enum class SimulationMode {
    IDLE,
    POINT,
    ROUTE
}

data class SimPoint(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double = 35.0,
    val bearing: Float = 0f,
    val speed: Float = 0f,
    val horizontalAccuracy: Float = 5.0f,
    val verticalAccuracy: Float = 8.0f,
    val speedAccuracy: Float = 0.5f,
    val satelliteCount: Int = 12
)

data class RouteWaypoint(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double = 35.0,
    val speedOverride: Float? = null
)

data class SimulationConfig(
    val speedMode: SpeedMode = SpeedMode.WALK,
    val walkSpeed: Float = 1.5f,
    val runSpeed: Float = 3.5f,
    val bikeSpeed: Float = 6.5f,
    val driveSpeed: Float = 15.0f,
    val updateIntervalMs: Long = 500L,
    val defaultAltitude: Double = 35.0,
    val defaultBearing: Float = 0f,
    val gpsAccuracyBase: Float = 5.0f,
    val gpsVerticalAccuracy: Float = 8.0f,
    val networkAccuracy: Float = 20.0f,
    val speedAccuracyFactor: Float = 0.5f,
    val minSatellites: Int = 8,
    val maxSatellites: Int = 16,
    val jitterMeters: Float = 0.5f,
    val joystickStyle: JoystickStyle = JoystickStyle.CIRCLE,
    val joystickSizeDp: Int = 140,
    val loopRoute: Boolean = false,
    val saveHistory: Boolean = true,
    val displayCoordSystem: CoordSystem = CoordSystem.WGS84,
    val mapLayerType: MapLayerType = MapLayerType.STANDARD,
    val amapWebKey: String = "",
    val amapAndroidKey: String = "",
    val amapPrivacyAgreed: Boolean = false,
    val defaultLat: Double = 39.9042,
    val defaultLng: Double = 116.4074
) {
    fun currentSpeedMetersPerSec(): Float = when (speedMode) {
        SpeedMode.WALK -> walkSpeed
        SpeedMode.RUN -> runSpeed
        SpeedMode.BIKE -> bikeSpeed
        SpeedMode.DRIVE -> driveSpeed
    }.coerceAtLeast(0.1f)
}

data class SimulationState(
    val mode: SimulationMode = SimulationMode.IDLE,
    val isPaused: Boolean = false,
    val joystickVisible: Boolean = false,
    val currentPoint: SimPoint? = null,
    val activeRouteName: String? = null,
    val routeProgress: Float = 0f,
    val routeDistanceTotalM: Double = 0.0,
    val routeDistanceTraveledM: Double = 0.0,
    val lastError: String? = null
)
