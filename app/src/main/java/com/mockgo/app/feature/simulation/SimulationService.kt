package com.mockgo.app.feature.simulation

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.mockgo.app.MockGoApp
import com.mockgo.app.R
import com.mockgo.app.app.MainActivity
import com.mockgo.app.core.model.RouteWaypoint
import com.mockgo.app.core.model.SimulationMode
import com.mockgo.app.core.model.SimulationState
import com.mockgo.app.core.simulation.AndroidTestProviderDriver
import com.mockgo.app.core.simulation.DriverResult
import com.mockgo.app.core.simulation.SimulationController
import com.mockgo.app.core.simulation.TestProviderDriver
import com.mockgo.app.feature.settings.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

class SimulationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var driver: TestProviderDriver
    private lateinit var joystickManager: JoystickOverlayManager
    private var tickerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mockgo:simulation").apply {
            setReferenceCounted(false)
        }
        driver = AndroidTestProviderDriver(this)
        joystickManager = JoystickOverlayManager(
            context = this,
            onVectorChanged = { angle, strength ->
                SimulationController.setJoystickVector(angle, strength)
            },
            onCycleSpeedMode = {
                val app = application as MockGoApp
                val modes = com.mockgo.app.core.model.SpeedMode.entries
                val current = app.preferencesRepository.currentConfig().speedMode
                val next = modes[(modes.indexOf(current) + 1) % modes.size]
                app.preferencesRepository.update { it.copy(speedMode = next) }
                SimulationController.updateConfig(app.preferencesRepository.currentConfig())
            },
            onTogglePause = {
                val st = SimulationController.state.value
                if (st.mode == SimulationMode.ROUTE) {
                    if (st.isPaused) SimulationController.resumeRoute() else SimulationController.pauseRoute()
                }
                refreshNotification(SimulationController.state.value)
            },
            onStopSimulation = {
                stopSimulationAndSelf()
            },
            onHideJoystick = {
                joystickManager.hide()
                SimulationController.setJoystickVisible(false)
                refreshNotification(SimulationController.state.value)
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val app = application as MockGoApp
        val cfg = app.preferencesRepository.currentConfig()
        SimulationController.updateConfig(cfg)

        when (action) {
            ACTION_START_POINT -> {
                val lat = intent.getDoubleExtra(EXTRA_LAT, cfg.defaultLat)
                val lng = intent.getDoubleExtra(EXTRA_LNG, cfg.defaultLng)
                val alt = intent.getDoubleExtra(EXTRA_ALT, cfg.defaultAltitude)
                val showJoystick = intent.getBooleanExtra(EXTRA_SHOW_JOYSTICK, false)

                startForegroundSafe(buildNotification(SimulationController.state.value))
                SimulationController.startPoint(lat, lng, alt)
                if (showJoystick && PermissionHelper.hasOverlayPermission(this)) {
                    joystickManager.show(cfg)
                    SimulationController.setJoystickVisible(true)
                }
                startTicker()
            }

            ACTION_START_ROUTE -> {
                val routeId = intent.getLongExtra(EXTRA_ROUTE_ID, -1L)
                val routeName = intent.getStringExtra(EXTRA_ROUTE_NAME) ?: "模拟线路"
                val lats = intent.getDoubleArrayExtra(EXTRA_WAYPOINT_LATS)
                val lngs = intent.getDoubleArrayExtra(EXTRA_WAYPOINT_LNGS)
                val alts = intent.getDoubleArrayExtra(EXTRA_WAYPOINT_ALTS)
                startForegroundSafe(buildNotification(SimulationController.state.value))

                if (lats != null && lngs != null && lats.size >= 2 && lats.size == lngs.size) {
                    val wps = lats.indices.map { i ->
                        RouteWaypoint(
                            latitude = lats[i],
                            longitude = lngs[i],
                            altitude = alts?.getOrNull(i) ?: cfg.defaultAltitude
                        )
                    }
                    SimulationController.startRoute(routeName, wps)
                    startTicker()
                } else if (routeId > 0L) {
                    scope.launch {
                        val loaded = app.routeRepository.getRouteWithPoints(routeId)
                        if (loaded == null || loaded.points.size < 2) {
                            SimulationController.setError("线路点位不足，无法开始模拟")
                            stopSimulationAndSelf()
                            return@launch
                        }
                        val wps = loaded.points
                            .sortedBy { it.pointOrder }
                            .map { RouteWaypoint(it.latitude, it.longitude, it.altitude) }
                        SimulationController.startRoute(loaded.route.name, wps)
                        startTicker()
                    }
                } else {
                    stopSimulationAndSelf()
                }
            }

            ACTION_TOGGLE_JOYSTICK -> {
                if (SimulationController.state.value.mode == SimulationMode.IDLE) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (joystickManager.isShowing()) {
                    joystickManager.hide()
                    SimulationController.setJoystickVisible(false)
                } else if (PermissionHelper.hasOverlayPermission(this)) {
                    joystickManager.show(cfg)
                    SimulationController.setJoystickVisible(true)
                } else {
                    SimulationController.setError("未授予悬浮窗权限，无法显示摇杆")
                }
                refreshNotification(SimulationController.state.value)
            }

            ACTION_PAUSE_RESUME -> {
                val st = SimulationController.state.value
                if (st.mode == SimulationMode.ROUTE) {
                    if (st.isPaused) SimulationController.resumeRoute() else SimulationController.pauseRoute()
                }
                refreshNotification(SimulationController.state.value)
            }

            ACTION_STOP -> {
                stopSimulationAndSelf()
            }
        }
        return START_STICKY
    }

    private fun startForegroundSafe(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        val app = application as MockGoApp
        val initRes = driver.initProviders(app.preferencesRepository.currentConfig())
        if (initRes is DriverResult.Error) {
            SimulationController.setError(initRes.message)
            refreshNotification(SimulationController.state.value)
            return
        }
        SimulationController.setError(null)
        runCatching {
            if (wakeLock?.isHeld != true) {
                wakeLock?.acquire(4 * 60 * 60 * 1000L)
            }
        }

        tickerJob = scope.launch {
            var lastTickMs = System.currentTimeMillis()
            var lastNotifAtMs = 0L
            var lastNotifMode: SimulationMode? = null
            var lastNotifJoystick: Boolean? = null
            var lastNotifPaused: Boolean? = null
            var lastNotifError: String? = null
            var lastAppliedConfig: com.mockgo.app.core.model.SimulationConfig? = null

            while (isActive) {
                val cfg = app.preferencesRepository.currentConfig()
                if (cfg != lastAppliedConfig) {
                    lastAppliedConfig = cfg
                    SimulationController.updateConfig(cfg)
                    if (joystickManager.isShowing()) {
                        joystickManager.updateConfig(cfg)
                    }
                }

                val nowMs = System.currentTimeMillis()
                val deltaMs = (nowMs - lastTickMs).coerceAtLeast(50L)
                lastTickMs = nowMs

                val state = SimulationController.step(deltaMs)
                if (state.mode == SimulationMode.IDLE) {
                    break
                }
                val pt = state.currentPoint
                if (pt != null) {
                    val pushResult = driver.pushLocation(pt, cfg)
                    if (pushResult is DriverResult.Error) {
                        SimulationController.setError(pushResult.message)
                        refreshNotification(SimulationController.state.value)
                        break
                    }
                    joystickManager.updateState(state, cfg)
                }
                val statusChanged = state.mode != lastNotifMode ||
                    state.joystickVisible != lastNotifJoystick ||
                    state.isPaused != lastNotifPaused ||
                    state.lastError != lastNotifError
                if (statusChanged || nowMs - lastNotifAtMs >= 5000L) {
                    refreshNotification(state)
                    lastNotifAtMs = nowMs
                    lastNotifMode = state.mode
                    lastNotifJoystick = state.joystickVisible
                    lastNotifPaused = state.isPaused
                    lastNotifError = state.lastError
                }
                delay(cfg.updateIntervalMs)
            }
        }
    }

    private fun stopSimulationAndSelf() {
        tickerJob?.cancel()
        tickerJob = null
        releaseWakeLock()
        joystickManager.hide()
        driver.releaseProviders()
        SimulationController.stop()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
    }

    private fun refreshNotification(state: SimulationState) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun buildNotification(state: SimulationState): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, SimulationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val joystickIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, SimulationService::class.java).setAction(ACTION_TOGGLE_JOYSTICK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pt = state.currentPoint
        val statusText = when {
            state.lastError != null -> state.lastError
            state.mode == SimulationMode.ROUTE && pt != null -> {
                val pct = (state.routeProgress * 100).toInt()
                val pauseTag = if (state.isPaused) "已暂停" else "移动中"
                String.format(
                    Locale.US,
                    "线路「%s」%s (%d%%) · %.5f, %.5f",
                    state.activeRouteName ?: "线路",
                    pauseTag,
                    pct,
                    pt.latitude,
                    pt.longitude
                )
            }
            pt != null -> {
                val joyTag = if (state.joystickVisible) "摇杆已显示" else "摇杆已隐藏"
                String.format(
                    Locale.US,
                    "%s · %.5f, %.5f",
                    joyTag,
                    pt.latitude,
                    pt.longitude
                )
            }
            else -> "正在初始化位置模拟..."
        }

        val builder = NotificationCompat.Builder(this, MockGoApp.CHANNEL_SIMULATION)
            .setSmallIcon(R.drawable.ic_location_pin)
            .setContentTitle(getString(R.string.notif_sim_title))
            .setContentText(statusText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(statusText))
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                R.drawable.ic_joystick,
                if (state.joystickVisible) getString(R.string.action_hide_joystick) else getString(R.string.action_show_joystick),
                joystickIntent
            )
            .addAction(
                R.drawable.ic_stop,
                getString(R.string.action_stop_sim),
                stopIntent
            )

        if (state.mode == SimulationMode.ROUTE) {
            val pauseIntent = PendingIntent.getService(
                this,
                4,
                Intent(this, SimulationService::class.java).setAction(ACTION_PAUSE_RESUME),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                R.drawable.ic_route,
                if (state.isPaused) getString(R.string.action_resume) else getString(R.string.action_pause),
                pauseIntent
            )
        }

        return builder.build()
    }

    override fun onDestroy() {
        tickerJob?.cancel()
        releaseWakeLock()
        joystickManager.hide()
        driver.releaseProviders()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val NOTIFICATION_ID = 1001
        const val ACTION_START_POINT = "com.mockgo.app.action.START_POINT"
        const val ACTION_START_ROUTE = "com.mockgo.app.action.START_ROUTE"
        const val ACTION_TOGGLE_JOYSTICK = "com.mockgo.app.action.TOGGLE_JOYSTICK"
        const val ACTION_PAUSE_RESUME = "com.mockgo.app.action.PAUSE_RESUME"
        const val ACTION_STOP = "com.mockgo.app.action.STOP"

        const val EXTRA_LAT = "extra_lat"
        const val EXTRA_LNG = "extra_lng"
        const val EXTRA_ALT = "extra_alt"
        const val EXTRA_SHOW_JOYSTICK = "extra_show_joystick"
        const val EXTRA_ROUTE_ID = "extra_route_id"
        const val EXTRA_ROUTE_NAME = "extra_route_name"
        const val EXTRA_WAYPOINT_LATS = "extra_wp_lats"
        const val EXTRA_WAYPOINT_LNGS = "extra_wp_lngs"
        const val EXTRA_WAYPOINT_ALTS = "extra_wp_alts"

        fun startPoint(
            context: Context,
            lat: Double,
            lng: Double,
            altitude: Double,
            showJoystick: Boolean
        ) {
            val intent = Intent(context, SimulationService::class.java).apply {
                action = ACTION_START_POINT
                putExtra(EXTRA_LAT, lat)
                putExtra(EXTRA_LNG, lng)
                putExtra(EXTRA_ALT, altitude)
                putExtra(EXTRA_SHOW_JOYSTICK, showJoystick)
            }
            startForegroundCompat(context, intent)
        }

        fun startRoute(
            context: Context,
            name: String,
            waypoints: List<RouteWaypoint>
        ) {
            val intent = Intent(context, SimulationService::class.java).apply {
                action = ACTION_START_ROUTE
                putExtra(EXTRA_ROUTE_NAME, name)
                putExtra(EXTRA_WAYPOINT_LATS, waypoints.map { it.latitude }.toDoubleArray())
                putExtra(EXTRA_WAYPOINT_LNGS, waypoints.map { it.longitude }.toDoubleArray())
                putExtra(EXTRA_WAYPOINT_ALTS, waypoints.map { it.altitude }.toDoubleArray())
            }
            startForegroundCompat(context, intent)
        }

        fun toggleJoystick(context: Context) {
            val intent = Intent(context, SimulationService::class.java).setAction(ACTION_TOGGLE_JOYSTICK)
            startForegroundCompat(context, intent)
        }

        fun togglePauseRoute(context: Context) {
            val intent = Intent(context, SimulationService::class.java).setAction(ACTION_PAUSE_RESUME)
            startForegroundCompat(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, SimulationService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }

        private fun startForegroundCompat(context: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
