package com.mockgo.app.core.data

import android.content.Context
import android.content.SharedPreferences
import com.mockgo.app.core.model.CoordSystem
import com.mockgo.app.core.model.JoystickStyle
import com.mockgo.app.core.model.MapLayerType
import com.mockgo.app.core.model.SimulationConfig
import com.mockgo.app.core.model.SpeedMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class PreferencesRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<SimulationConfig> = _config.asStateFlow()

    fun currentConfig(): SimulationConfig = _config.value

    fun update(transform: (SimulationConfig) -> SimulationConfig) {
        val next = sanitize(transform(_config.value))
        saveConfig(next)
        _config.value = next
    }

    fun resetDefaults() {
        val defaults = SimulationConfig()
        saveConfig(defaults)
        _config.value = defaults
    }

    private fun sanitize(cfg: SimulationConfig): SimulationConfig {
        val minSat = cfg.minSatellites.coerceIn(1, 32)
        val maxSat = cfg.maxSatellites.coerceIn(minSat, 32)
        return cfg.copy(
            walkSpeed = cfg.walkSpeed.coerceIn(0.2f, 20f),
            runSpeed = cfg.runSpeed.coerceIn(0.5f, 30f),
            bikeSpeed = cfg.bikeSpeed.coerceIn(1f, 50f),
            driveSpeed = cfg.driveSpeed.coerceIn(1f, 120f),
            updateIntervalMs = cfg.updateIntervalMs.coerceIn(100L, 5000L),
            gpsAccuracyBase = cfg.gpsAccuracyBase.coerceIn(0.5f, 200f),
            gpsVerticalAccuracy = cfg.gpsVerticalAccuracy.coerceIn(0.5f, 200f),
            networkAccuracy = cfg.networkAccuracy.coerceIn(1f, 500f),
            speedAccuracyFactor = cfg.speedAccuracyFactor.coerceIn(0.1f, 10f),
            minSatellites = minSat,
            maxSatellites = maxSat,
            jitterMeters = cfg.jitterMeters.coerceIn(0f, 50f),
            joystickSizeDp = cfg.joystickSizeDp.coerceIn(100, 220),
            defaultBearing = ((cfg.defaultBearing % 360f) + 360f) % 360f,
            amapWebKey = cfg.amapWebKey.trim(),
            amapAndroidKey = cfg.amapAndroidKey.trim()
        )
    }

    private fun loadConfig(): SimulationConfig {
        val defaults = SimulationConfig()
        return sanitize(
            SimulationConfig(
                speedMode = enumOrDefault(prefs.getString(KEY_SPEED_MODE, null), defaults.speedMode),
                walkSpeed = prefs.getFloat(KEY_WALK_SPEED, defaults.walkSpeed),
                runSpeed = prefs.getFloat(KEY_RUN_SPEED, defaults.runSpeed),
                bikeSpeed = prefs.getFloat(KEY_BIKE_SPEED, defaults.bikeSpeed),
                driveSpeed = prefs.getFloat(KEY_DRIVE_SPEED, defaults.driveSpeed),
                updateIntervalMs = prefs.getLong(KEY_UPDATE_INTERVAL, defaults.updateIntervalMs),
                defaultAltitude = prefs.getFloat(KEY_DEFAULT_ALT, defaults.defaultAltitude.toFloat()).toDouble(),
                defaultBearing = prefs.getFloat(KEY_DEFAULT_BEARING, defaults.defaultBearing),
                gpsAccuracyBase = prefs.getFloat(KEY_GPS_ACC, defaults.gpsAccuracyBase),
                gpsVerticalAccuracy = prefs.getFloat(KEY_GPS_VERT_ACC, defaults.gpsVerticalAccuracy),
                networkAccuracy = prefs.getFloat(KEY_NET_ACC, defaults.networkAccuracy),
                speedAccuracyFactor = prefs.getFloat(KEY_SPEED_ACC, defaults.speedAccuracyFactor),
                minSatellites = prefs.getInt(KEY_MIN_SAT, defaults.minSatellites),
                maxSatellites = prefs.getInt(KEY_MAX_SAT, defaults.maxSatellites),
                jitterMeters = prefs.getFloat(KEY_JITTER, defaults.jitterMeters),
                joystickStyle = enumOrDefault(prefs.getString(KEY_JOYSTICK_STYLE, null), defaults.joystickStyle),
                joystickSizeDp = prefs.getInt(KEY_JOYSTICK_SIZE, defaults.joystickSizeDp),
                loopRoute = prefs.getBoolean(KEY_LOOP_ROUTE, defaults.loopRoute),
                saveHistory = prefs.getBoolean(KEY_SAVE_HISTORY, defaults.saveHistory),
                displayCoordSystem = enumOrDefault(
                    prefs.getString(KEY_COORD_SYS, null),
                    defaults.displayCoordSystem
                ),
                mapLayerType = enumOrDefault(prefs.getString(KEY_MAP_TYPE, null), defaults.mapLayerType),
                amapWebKey = prefs.getString(KEY_AMAP_WEB_KEY, null).orEmpty(),
                amapAndroidKey = prefs.getString(KEY_AMAP_ANDROID_KEY, null).orEmpty(),
                amapPrivacyAgreed = prefs.getBoolean(KEY_AMAP_PRIVACY_AGREED, defaults.amapPrivacyAgreed),
                defaultLat = prefs.getFloat(KEY_DEFAULT_LAT, defaults.defaultLat.toFloat()).toDouble(),
                defaultLng = prefs.getFloat(KEY_DEFAULT_LNG, defaults.defaultLng.toFloat()).toDouble()
            )
        )
    }

    private fun saveConfig(cfg: SimulationConfig) {
        prefs.edit()
            .putString(KEY_SPEED_MODE, cfg.speedMode.name)
            .putFloat(KEY_WALK_SPEED, cfg.walkSpeed)
            .putFloat(KEY_RUN_SPEED, cfg.runSpeed)
            .putFloat(KEY_BIKE_SPEED, cfg.bikeSpeed)
            .putFloat(KEY_DRIVE_SPEED, cfg.driveSpeed)
            .putLong(KEY_UPDATE_INTERVAL, cfg.updateIntervalMs)
            .putFloat(KEY_DEFAULT_ALT, cfg.defaultAltitude.toFloat())
            .putFloat(KEY_DEFAULT_BEARING, cfg.defaultBearing)
            .putFloat(KEY_GPS_ACC, cfg.gpsAccuracyBase)
            .putFloat(KEY_GPS_VERT_ACC, cfg.gpsVerticalAccuracy)
            .putFloat(KEY_NET_ACC, cfg.networkAccuracy)
            .putFloat(KEY_SPEED_ACC, cfg.speedAccuracyFactor)
            .putInt(KEY_MIN_SAT, cfg.minSatellites)
            .putInt(KEY_MAX_SAT, cfg.maxSatellites)
            .putFloat(KEY_JITTER, cfg.jitterMeters)
            .putString(KEY_JOYSTICK_STYLE, cfg.joystickStyle.name)
            .putInt(KEY_JOYSTICK_SIZE, cfg.joystickSizeDp)
            .putBoolean(KEY_LOOP_ROUTE, cfg.loopRoute)
            .putBoolean(KEY_SAVE_HISTORY, cfg.saveHistory)
            .putString(KEY_COORD_SYS, cfg.displayCoordSystem.name)
            .putString(KEY_MAP_TYPE, cfg.mapLayerType.name)
            .putString(KEY_AMAP_WEB_KEY, cfg.amapWebKey)
            .putString(KEY_AMAP_ANDROID_KEY, cfg.amapAndroidKey)
            .putBoolean(KEY_AMAP_PRIVACY_AGREED, cfg.amapPrivacyAgreed)
            .putFloat(KEY_DEFAULT_LAT, cfg.defaultLat.toFloat())
            .putFloat(KEY_DEFAULT_LNG, cfg.defaultLng.toFloat())
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T {
        if (raw.isNullOrBlank()) return default
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
    }

    companion object {
        private const val PREFS_NAME = "mockgo_prefs"
        private const val KEY_SPEED_MODE = "speed_mode"
        private const val KEY_WALK_SPEED = "speed_walk"
        private const val KEY_RUN_SPEED = "speed_run"
        private const val KEY_BIKE_SPEED = "speed_bike"
        private const val KEY_DRIVE_SPEED = "speed_drive"
        private const val KEY_UPDATE_INTERVAL = "update_interval"
        private const val KEY_DEFAULT_ALT = "default_alt"
        private const val KEY_DEFAULT_BEARING = "default_bearing"
        private const val KEY_GPS_ACC = "gps_accuracy_base"
        private const val KEY_GPS_VERT_ACC = "gps_vertical_accuracy"
        private const val KEY_NET_ACC = "network_accuracy"
        private const val KEY_SPEED_ACC = "speed_accuracy_factor"
        private const val KEY_MIN_SAT = "min_satellites"
        private const val KEY_MAX_SAT = "max_satellites"
        private const val KEY_JITTER = "jitter_meters"
        private const val KEY_JOYSTICK_STYLE = "joystick_style"
        private const val KEY_JOYSTICK_SIZE = "joystick_size"
        private const val KEY_LOOP_ROUTE = "loop_route"
        private const val KEY_SAVE_HISTORY = "save_history"
        private const val KEY_COORD_SYS = "coord_system"
        private const val KEY_MAP_TYPE = "map_type"
        private const val KEY_AMAP_WEB_KEY = "amap_web_key"
        private const val KEY_AMAP_ANDROID_KEY = "amap_android_key"
        private const val KEY_AMAP_PRIVACY_AGREED = "amap_privacy_agreed"
        private const val KEY_DEFAULT_LAT = "default_lat"
        private const val KEY_DEFAULT_LNG = "default_lng"
    }
}
