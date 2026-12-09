package com.mockgo.app.integration

import android.content.Context
import android.location.Location
import android.location.LocationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mockgo.app.app.MainActivity
import com.mockgo.app.core.data.AppDatabase
import com.mockgo.app.core.data.LocationRepository
import com.mockgo.app.core.data.PreferencesRepository
import com.mockgo.app.core.data.RouteRepository
import com.mockgo.app.core.model.RouteWaypoint
import com.mockgo.app.core.model.SimPoint
import com.mockgo.app.core.model.SimulationConfig
import com.mockgo.app.core.simulation.AndroidTestProviderDriver
import com.mockgo.app.core.simulation.DriverResult
import com.mockgo.app.core.simulation.LocationProviderGateway
import com.mockgo.app.feature.route.RouteEditorActivity
import com.mockgo.app.feature.settings.AboutActivity
import com.mockgo.app.feature.settings.GeneralSettingsActivity
import com.mockgo.app.feature.settings.MovementSettingsActivity
import com.mockgo.app.feature.settings.PermissionsActivity
import com.mockgo.app.feature.simulation.JoystickOverlayManager
import com.mockgo.app.feature.simulation.SimulationService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppDatabaseAndIntegrationTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `location and route repositories persist and query correctly`() = runTest {
        val locRepo = LocationRepository(db.locationHistoryDao(), db.searchHistoryDao())
        val routeRepo = RouteRepository(db.routeDao())

        val id1 = locRepo.recordTeleport("天安门", "北京市东城区", 39.9087, 116.3975, 40.0, isFavorite = false)
        val id2 = locRepo.recordTeleport("西湖", "杭州市西湖区", 30.2428, 120.1490, 20.0, isFavorite = true)

        assertEquals(2, locRepo.observeHistory().first().size)
        assertEquals(1, locRepo.observeFavorites().first().size)

        locRepo.setFavorite(id1, true)
        assertEquals(2, locRepo.observeFavorites().first().size)

        locRepo.setFavorite(id2, false)
        locRepo.clearNonFavorites()
        val remaining = locRepo.observeHistory().first()
        assertEquals(1, remaining.size)
        assertEquals("天安门", remaining.first().name)

        val wps = listOf(
            RouteWaypoint(39.9000, 116.4000, 35.0),
            RouteWaypoint(39.9050, 116.4050, 38.0)
        )
        val routeId = routeRepo.saveRoute("测试路线", "desc", wps)
        val loaded = routeRepo.getRouteWithPoints(routeId)
        assertNotNull(loaded)
        assertEquals("测试路线", loaded!!.route.name)
        assertEquals(2, loaded.points.size)
        assertTrue(loaded.route.distance > 500.0)
    }

    @Test
    fun `preferences repository sanitizes bounds and persists updates`() {
        val prefs = PreferencesRepository(context)
        prefs.resetDefaults()
        prefs.update {
            it.copy(
                minSatellites = 18,
                maxSatellites = 10,
                walkSpeed = 0.01f,
                updateIntervalMs = 10L,
                amapAndroidKey = " test_android_key ",
                amapPrivacyAgreed = true
            )
        }
        val cfg = prefs.currentConfig()
        assertEquals(18, cfg.minSatellites)
        assertEquals(18, cfg.maxSatellites)
        assertEquals(0.2f, cfg.walkSpeed, 0.001f)
        assertEquals(100L, cfg.updateIntervalMs)
        assertEquals("test_android_key", cfg.amapAndroidKey)
        assertTrue(cfg.amapPrivacyAgreed)
    }

    @Test
    fun `test provider driver constructs location payload and handles security errors`() {
        val pushedLocations = mutableMapOf<String, Location>()
        val removedProviders = mutableListOf<String>()
        val fakeGateway = object : LocationProviderGateway {
            override fun addAndEnableTestProvider(provider: String) = Unit
            override fun setTestProviderLocation(provider: String, location: Location) {
                pushedLocations[provider] = location
            }
            override fun removeTestProvider(provider: String) {
                removedProviders.add(provider)
            }
        }

        val driver = AndroidTestProviderDriver(fakeGateway)
        val cfg = SimulationConfig(networkAccuracy = 25.0f)
        assertTrue(driver.initProviders(cfg) is DriverResult.Ok)

        val pushResult = driver.pushLocation(
            SimPoint(
                latitude = 39.9042,
                longitude = 116.4074,
                altitude = 45.0,
                bearing = 90f,
                speed = 3.5f,
                horizontalAccuracy = 4.0f,
                verticalAccuracy = 6.0f,
                speedAccuracy = 0.4f,
                satelliteCount = 13
            ),
            cfg
        )
        assertTrue(pushResult is DriverResult.Ok)

        val gpsLoc = pushedLocations[LocationManager.GPS_PROVIDER]
        val netLoc = pushedLocations[LocationManager.NETWORK_PROVIDER]
        assertNotNull(gpsLoc)
        assertNotNull(netLoc)
        assertEquals(39.9042, gpsLoc!!.latitude, 1e-5)
        assertEquals(116.4074, gpsLoc.longitude, 1e-5)
        assertEquals(45.0, gpsLoc.altitude, 0.01)
        assertEquals(4.0f, gpsLoc.accuracy, 0.01f)
        assertEquals(25.0f, netLoc!!.accuracy, 0.01f)
        assertEquals(13, gpsLoc.extras?.getInt("satellites"))

        driver.releaseProviders()
        assertEquals(3, removedProviders.size)
        assertNotNull(pushedLocations[LocationManager.FUSED_PROVIDER])

        // Verify SecurityException maps to missing mock permission error
        val deniedDriver = AndroidTestProviderDriver(object : LocationProviderGateway {
            override fun addAndEnableTestProvider(provider: String) {
                throw SecurityException("mock denied")
            }
            override fun setTestProviderLocation(provider: String, location: Location) = Unit
            override fun removeTestProvider(provider: String) = Unit
        })
        val deniedResult = deniedDriver.initProviders(cfg)
        assertTrue(deniedResult is DriverResult.Error && deniedResult.isMockPermissionMissing)

        // Verify system LocationManager gateway initializes cleanly without throwing
        val realDriver = AndroidTestProviderDriver(context)
        assertTrue(realDriver.initProviders(cfg) is DriverResult.Ok)
        assertTrue(realDriver.pushLocation(SimPoint(39.9042, 116.4074), cfg) is DriverResult.Ok)
        realDriver.releaseProviders()
    }

    @Test
    fun `all activities launch and bind layouts without crash`() {
        val main = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertNotNull(main)
        assertEquals(4, main.supportFragmentManager.fragments.size)

        assertNotNull(Robolectric.buildActivity(MovementSettingsActivity::class.java).setup().get())
        assertNotNull(Robolectric.buildActivity(GeneralSettingsActivity::class.java).setup().get())
        assertNotNull(Robolectric.buildActivity(PermissionsActivity::class.java).setup().get())
        assertNotNull(Robolectric.buildActivity(AboutActivity::class.java).setup().get())
        assertNotNull(Robolectric.buildActivity(RouteEditorActivity::class.java).setup().get())
    }

    @Test
    fun `joystick overlay inflates cleanly from SimulationService context`() {
        val service = Robolectric.setupService(SimulationService::class.java)
        val manager = JoystickOverlayManager(
            context = service,
            onVectorChanged = { _, _ -> },
            onCycleSpeedMode = {},
            onTogglePause = {},
            onStopSimulation = {},
            onHideJoystick = {}
        )
        manager.show(SimulationConfig())
        assertTrue(manager.isShowing())
        manager.hide()
    }
}
