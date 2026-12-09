@file:Suppress("DEPRECATION")

package com.mockgo.app.core.simulation

import android.content.Context
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import com.mockgo.app.core.model.SimPoint
import com.mockgo.app.core.model.SimulationConfig

sealed class DriverResult {
    data object Ok : DriverResult()
    data class Error(val message: String, val isMockPermissionMissing: Boolean = false) : DriverResult()
}

interface TestProviderDriver {
    fun initProviders(config: SimulationConfig): DriverResult
    fun pushLocation(point: SimPoint, config: SimulationConfig): DriverResult
    fun releaseProviders()
}

interface LocationProviderGateway {
    fun addAndEnableTestProvider(provider: String)
    fun setTestProviderLocation(provider: String, location: Location)
    fun removeTestProvider(provider: String)
}

class SystemLocationProviderGateway(context: Context) : LocationProviderGateway {

    private val locationManager =
        context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    override fun addAndEnableTestProvider(provider: String) {
        try {
            locationManager.removeTestProvider(provider)
        } catch (_: IllegalArgumentException) {
            // Not yet registered
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val isFineProvider = provider == LocationManager.GPS_PROVIDER ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && provider == LocationManager.FUSED_PROVIDER)
            val powerUsage = if (provider == LocationManager.GPS_PROVIDER) {
                ProviderProperties.POWER_USAGE_HIGH
            } else {
                ProviderProperties.POWER_USAGE_LOW
            }
            val accuracy = if (isFineProvider) {
                ProviderProperties.ACCURACY_FINE
            } else {
                ProviderProperties.ACCURACY_COARSE
            }
            val props = ProviderProperties.Builder()
                .setHasAltitudeSupport(isFineProvider)
                .setHasSpeedSupport(isFineProvider)
                .setHasBearingSupport(isFineProvider)
                .setHasNetworkRequirement(provider == LocationManager.NETWORK_PROVIDER)
                .setHasSatelliteRequirement(provider == LocationManager.GPS_PROVIDER)
                .setPowerUsage(powerUsage)
                .setAccuracy(accuracy)
                .build()
            locationManager.addTestProvider(provider, props)
        } else {
            @Suppress("DEPRECATION")
            locationManager.addTestProvider(
                provider,
                provider == LocationManager.NETWORK_PROVIDER,
                provider == LocationManager.GPS_PROVIDER,
                false,
                false,
                provider == LocationManager.GPS_PROVIDER,
                provider == LocationManager.GPS_PROVIDER,
                provider == LocationManager.GPS_PROVIDER,
                Criteria.POWER_LOW,
                if (provider == LocationManager.GPS_PROVIDER) Criteria.ACCURACY_FINE else Criteria.ACCURACY_COARSE
            )
        }
        locationManager.setTestProviderEnabled(provider, true)
    }

    override fun setTestProviderLocation(provider: String, location: Location) {
        locationManager.setTestProviderLocation(provider, location)
    }

    override fun removeTestProvider(provider: String) {
        locationManager.setTestProviderEnabled(provider, false)
        locationManager.removeTestProvider(provider)
    }
}

/**
 * Standard Android LocationManager test provider driver using official ACCESS_MOCK_LOCATION APIs.
 * Requires the user to select this app in Android Developer Options -> Select mock location app.
 */
class AndroidTestProviderDriver(
    private val gateway: LocationProviderGateway
) : TestProviderDriver {

    constructor(context: Context) : this(SystemLocationProviderGateway(context))

    private val activeProviders = mutableSetOf<String>()

    override fun initProviders(config: SimulationConfig): DriverResult {
        val targets = buildList {
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
        }
        var initializedCount = 0
        var lastSecurityError: String? = null

        for (provider in targets) {
            try {
                gateway.addAndEnableTestProvider(provider)
                activeProviders.add(provider)
                initializedCount++
            } catch (se: SecurityException) {
                lastSecurityError = se.message ?: "未授予模拟位置权限"
            } catch (_: Exception) {
                // Continue trying remaining providers
            }
        }

        if (initializedCount == 0) {
            return DriverResult.Error(
                message = "请在系统“开发者选项 -> 选择模拟位置信息应用”中选择 MockGo（${lastSecurityError ?: "权限未开启"}）",
                isMockPermissionMissing = true
            )
        }
        return DriverResult.Ok
    }

    override fun pushLocation(point: SimPoint, config: SimulationConfig): DriverResult {
        if (activeProviders.isEmpty()) {
            val init = initProviders(config)
            if (init is DriverResult.Error) return init
        }
        val nowMs = System.currentTimeMillis()
        val elapsedNanos = SystemClock.elapsedRealtimeNanos()
        var pushed = 0
        var lastError: Throwable? = null

        for (provider in activeProviders.toList()) {
            try {
                val loc = Location(provider).apply {
                    latitude = point.latitude
                    longitude = point.longitude
                    altitude = point.altitude
                    time = nowMs
                    elapsedRealtimeNanos = elapsedNanos
                    val isFineProvider = provider == LocationManager.GPS_PROVIDER ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && provider == LocationManager.FUSED_PROVIDER)
                    accuracy = if (isFineProvider) {
                        point.horizontalAccuracy
                    } else {
                        config.networkAccuracy
                    }
                    bearing = point.bearing
                    speed = point.speed
                    verticalAccuracyMeters = point.verticalAccuracy
                    speedAccuracyMetersPerSecond = point.speedAccuracy
                    bearingAccuracyDegrees = 2.0f
                    extras = Bundle().apply {
                        putInt("satellites", point.satelliteCount)
                    }
                }
                gateway.setTestProviderLocation(provider, loc)
                pushed++
            } catch (se: SecurityException) {
                lastError = se
            } catch (t: Throwable) {
                lastError = t
            }
        }

        return if (pushed > 0) {
            DriverResult.Ok
        } else {
            val isSec = lastError is SecurityException
            DriverResult.Error(
                message = if (isSec) {
                    "模拟位置权限被拒绝，请在开发者选项中重新选择 MockGo"
                } else {
                    "模拟位置提交失败: ${lastError?.message ?: "未知错误"}"
                },
                isMockPermissionMissing = isSec
            )
        }
    }

    override fun releaseProviders() {
        for (provider in activeProviders.toList()) {
            runCatching {
                gateway.removeTestProvider(provider)
            }
        }
        activeProviders.clear()
    }
}
