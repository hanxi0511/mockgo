package com.mockgo.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.mockgo.app.core.data.AppDatabase
import com.mockgo.app.core.data.GeocodingRepository
import com.mockgo.app.core.data.LocationRepository
import com.mockgo.app.core.data.PreferencesRepository
import com.mockgo.app.core.data.RouteRepository
import com.mockgo.app.core.simulation.SimulationController
import org.osmdroid.config.Configuration
import java.io.File

class MockGoApp : Application() {

    lateinit var database: AppDatabase
        private set
    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var locationRepository: LocationRepository
        private set
    lateinit var routeRepository: RouteRepository
        private set
    lateinit var geocodingRepository: GeocodingRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.getInstance(this)
        preferencesRepository = PreferencesRepository(this)
        locationRepository = LocationRepository(
            database.locationHistoryDao(),
            database.searchHistoryDao()
        )
        routeRepository = RouteRepository(database.routeDao())
        geocodingRepository = GeocodingRepository(this)

        SimulationController.updateConfig(preferencesRepository.currentConfig())
        initOsmdroid()
        createNotificationChannels()
    }

    private fun initOsmdroid() {
        val osmdroidBase = File(cacheDir, "osmdroid")
        val tileCache = File(osmdroidBase, "tiles")
        osmdroidBase.mkdirs()
        tileCache.mkdirs()
        val osmPrefs = getSharedPreferences("osmdroid_prefs", MODE_PRIVATE)
        Configuration.getInstance().apply {
            load(this@MockGoApp, osmPrefs)
            userAgentValue = "MockGo/1.0 (Android)"
            osmdroidBasePath = osmdroidBase
            osmdroidTileCache = tileCache
            tileDownloadThreads = 6
            tileFileSystemThreads = 4
            tileDownloadMaxQueueSize = 80
            tileFileSystemMaxQueueSize = 40
            cacheMapTileCount = 36
            cacheMapTileOvershoot = 16
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_SIMULATION,
                getString(R.string.notif_channel_simulation),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_simulation_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_SIMULATION = "mockgo_simulation"
    }
}
