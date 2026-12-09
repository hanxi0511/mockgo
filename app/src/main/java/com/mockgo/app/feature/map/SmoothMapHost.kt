package com.mockgo.app.feature.map

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.widget.FrameLayout
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapsInitializer
import com.amap.api.maps.TextureMapView
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.Marker as AmapMarker
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.maps.model.Polyline as AmapPolyline
import com.amap.api.maps.model.PolylineOptions
import com.mockgo.app.BuildConfig
import com.mockgo.app.core.data.PreferencesRepository
import com.mockgo.app.core.model.CoordinateConverter
import com.mockgo.app.core.model.MapLayerType
import com.mockgo.app.core.model.RouteWaypoint
import com.mockgo.app.core.model.SimulationConfig
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker as OsmMarker
import org.osmdroid.views.overlay.Polyline as OsmPolyline

/**
 * Dual-engine map host storing and emitting all coordinates in pure WGS-84.
 *
 * Uses AMap 3D Vector SDK ([TextureMapView]) whenever privacy consent and an Android platform key
 * are available (converting WGS-84 <-> GCJ-02 seamlessly), and falls back to DPI-scaled OSMDroid
 * when running without an Android key or under Robolectric unit tests.
 */
class SmoothMapHost(
    private val context: Context,
    private val container: FrameLayout,
    initialLatWgs: Double,
    initialLngWgs: Double,
    private var defaultZoom: Float,
    private val primaryMarkerTitlePrefix: String = "",
    private val onTapWgs: (Double, Double) -> Unit,
    private val onLongPressWgs: (Double, Double) -> Unit
) {
    private var usingAmap = false
    private var activeKey = ""
    private var activeLayerType = MapLayerType.STANDARD

    private var primaryLatWgs = initialLatWgs
    private var primaryLngWgs = initialLngWgs
    private var primaryTitle = primaryMarkerTitlePrefix
    private var hasPrimaryMarker = false

    private var routeWaypoints: List<RouteWaypoint> = emptyList()
    private var movingLatWgs: Double? = null
    private var movingLngWgs: Double? = null

    // AMap state
    private var amapView: TextureMapView? = null
    private var aMap: AMap? = null
    private var amapPrimaryMarker: AmapMarker? = null
    private var amapRoutePolyline: AmapPolyline? = null
    private val amapRouteMarkers = mutableListOf<AmapMarker>()
    private var amapMovingMarker: AmapMarker? = null

    // OSMDroid fallback state
    private var osmView: MapView? = null
    private var osmPrimaryMarker: OsmMarker? = null
    private var osmRoutePolyline: OsmPolyline? = null
    private val osmRouteMarkers = mutableListOf<OsmMarker>()
    private var osmMovingMarker: OsmMarker? = null

    private var lastSavedState: Bundle? = null
    private var isResumed = false

    fun attach(cfg: SimulationConfig, savedInstanceState: Bundle?) {
        lastSavedState = savedInstanceState
        activeLayerType = cfg.mapLayerType
        val wantAmap = shouldUseAmap3d(cfg)
        val key = effectiveAmapAndroidKey(cfg)

        if (wantAmap && (!usingAmap || amapView == null || activeKey != key)) {
            buildAmapView(key, savedInstanceState)
        } else if (!wantAmap && (usingAmap || osmView == null)) {
            buildOsmView(cfg.mapLayerType)
        } else {
            setLayerType(cfg.mapLayerType)
        }
    }

    fun syncConfig(cfg: SimulationConfig) {
        val wantAmap = shouldUseAmap3d(cfg)
        val key = effectiveAmapAndroidKey(cfg)
        if (wantAmap != usingAmap || (wantAmap && key != activeKey)) {
            attach(cfg, lastSavedState)
        } else {
            setLayerType(cfg.mapLayerType)
        }
    }

    private fun buildAmapView(apiKey: String, savedInstanceState: Bundle?) {
        teardownCurrentView()
        val initialized = runCatching {
            MapsInitializer.updatePrivacyShow(context.applicationContext, true, true)
            MapsInitializer.updatePrivacyAgree(context.applicationContext, true)
            if (apiKey.isNotBlank()) {
                MapsInitializer.setApiKey(apiKey)
            }
            val view = TextureMapView(context)
            container.addView(
                view,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            view.onCreate(savedInstanceState)
            val map = view.map
            map.uiSettings.apply {
                isZoomControlsEnabled = false
                isCompassEnabled = true
                isScaleControlsEnabled = true
                isRotateGesturesEnabled = true
                isTiltGesturesEnabled = true
            }
            map.showBuildings(true)
            map.showMapText(true)
            map.setOnMapClickListener { gcj ->
                val wgs = CoordinateConverter.gcj02ToWgs84Exact(gcj.latitude, gcj.longitude)
                onTapWgs(wgs.latitude, wgs.longitude)
            }
            map.setOnMapLongClickListener { gcj ->
                val wgs = CoordinateConverter.gcj02ToWgs84Exact(gcj.latitude, gcj.longitude)
                onLongPressWgs(wgs.latitude, wgs.longitude)
            }

            amapView = view
            aMap = map
            usingAmap = true
            activeKey = apiKey

            applyAmapLayer(activeLayerType)
            val center = toAmapLatLng(primaryLatWgs, primaryLngWgs)
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(center, defaultZoom))
            if (hasPrimaryMarker) {
                redrawAmapPrimaryMarker(animate = false, zoom = null)
            }
            if (routeWaypoints.isNotEmpty()) {
                redrawAmapRoute(centerOnFirst = false)
            }
            val mLat = movingLatWgs
            val mLng = movingLngWgs
            if (mLat != null && mLng != null) {
                updateMovingMarker(mLat, mLng, visible = true)
            }
            if (isResumed) {
                view.onResume()
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to initialize AMap TextureMapView, falling back to OSMDroid", err)
        }.isSuccess

        if (!initialized) {
            buildOsmView(activeLayerType)
        }
    }

    private fun buildOsmView(layerType: MapLayerType) {
        teardownCurrentView()
        val view = MapView(context).apply {
            setUseDataConnection(true)
            isTilesScaledToDpi = true
            setMultiTouchControls(true)
            setFlingEnabled(true)
            setTileSource(MapTileSources.fromLayerType(layerType))
            controller.setZoom(defaultZoom.toDouble())
            controller.setCenter(GeoPoint(primaryLatWgs, primaryLngWgs))
        }
        val tapOverlay = MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                onTapWgs(p.latitude, p.longitude)
                return true
            }

            override fun longPressHelper(p: GeoPoint): Boolean {
                onLongPressWgs(p.latitude, p.longitude)
                return true
            }
        })
        view.overlays.add(0, tapOverlay)
        container.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        osmView = view
        usingAmap = false
        activeKey = ""

        if (hasPrimaryMarker) {
            redrawOsmPrimaryMarker(animate = false, zoom = null)
        }
        if (routeWaypoints.isNotEmpty()) {
            redrawOsmRoute(centerOnFirst = false)
        }
        val mLat = movingLatWgs
        val mLng = movingLngWgs
        if (mLat != null && mLng != null) {
            updateMovingMarker(mLat, mLng, visible = true)
        }
        if (isResumed) {
            view.onResume()
        }
    }

    private fun teardownCurrentView() {
        amapRouteMarkers.forEach { it.remove() }
        amapRouteMarkers.clear()
        amapRoutePolyline?.remove()
        amapRoutePolyline = null
        amapPrimaryMarker?.remove()
        amapPrimaryMarker = null
        amapMovingMarker?.remove()
        amapMovingMarker = null
        runCatching { amapView?.onPause() }
        runCatching { amapView?.onDestroy() }
        amapView = null
        aMap = null

        osmRouteMarkers.clear()
        osmRoutePolyline = null
        osmPrimaryMarker = null
        osmMovingMarker = null
        runCatching { osmView?.onPause() }
        runCatching { osmView?.onDetach() }
        osmView = null

        container.removeAllViews()
    }

    fun setLayerType(layerType: MapLayerType) {
        activeLayerType = layerType
        if (usingAmap) {
            applyAmapLayer(layerType)
        } else {
            osmView?.setTileSource(MapTileSources.fromLayerType(layerType))
        }
    }

    private fun applyAmapLayer(layerType: MapLayerType) {
        val map = aMap ?: return
        map.mapType = when (layerType) {
            MapLayerType.STANDARD -> AMap.MAP_TYPE_NORMAL
            MapLayerType.TOPO -> AMap.MAP_TYPE_NIGHT
            MapLayerType.SATELLITE -> AMap.MAP_TYPE_SATELLITE
        }
    }

    fun setPrimaryMarker(
        latWgs: Double,
        lngWgs: Double,
        title: String,
        animateCamera: Boolean,
        zoom: Float? = null
    ) {
        primaryLatWgs = latWgs
        primaryLngWgs = lngWgs
        primaryTitle = title
        hasPrimaryMarker = true
        if (usingAmap) {
            redrawAmapPrimaryMarker(animateCamera, zoom)
        } else {
            redrawOsmPrimaryMarker(animateCamera, zoom)
        }
    }

    fun updatePrimaryMarkerOnly(latWgs: Double, lngWgs: Double) {
        if (hasPrimaryMarker &&
            kotlin.math.abs(primaryLatWgs - latWgs) <= 1e-7 &&
            kotlin.math.abs(primaryLngWgs - lngWgs) <= 1e-7
        ) {
            return
        }
        primaryLatWgs = latWgs
        primaryLngWgs = lngWgs
        hasPrimaryMarker = true
        if (usingAmap) {
            val ll = toAmapLatLng(latWgs, lngWgs)
            if (amapPrimaryMarker == null) {
                redrawAmapPrimaryMarker(animate = false, zoom = null)
            } else {
                amapPrimaryMarker?.position = ll
            }
        } else {
            val gp = GeoPoint(latWgs, lngWgs)
            if (osmPrimaryMarker == null) {
                redrawOsmPrimaryMarker(animate = false, zoom = null)
            } else {
                osmPrimaryMarker?.position = gp
                osmView?.invalidate()
            }
        }
    }

    private fun redrawAmapPrimaryMarker(animate: Boolean, zoom: Float?) {
        val map = aMap ?: return
        val ll = toAmapLatLng(primaryLatWgs, primaryLngWgs)
        val existing = amapPrimaryMarker
        if (existing == null) {
            amapPrimaryMarker = map.addMarker(
                MarkerOptions()
                    .position(ll)
                    .title(primaryTitle)
                    .anchor(0.5f, 1.0f)
            )
        } else {
            existing.position = ll
            existing.title = primaryTitle
        }
        if (animate) {
            val targetZoom = zoom ?: map.cameraPosition?.zoom?.coerceAtLeast(defaultZoom) ?: defaultZoom
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(ll, targetZoom), 320L, null)
        }
    }

    fun recenterCamera() {
        if (usingAmap) {
            val map = aMap ?: return
            val ll = toAmapLatLng(primaryLatWgs, primaryLngWgs)
            val targetZoom = map.cameraPosition?.zoom?.coerceAtLeast(defaultZoom) ?: defaultZoom
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(ll, targetZoom), 320L, null)
        } else {
            val view = osmView ?: return
            view.controller.animateTo(GeoPoint(primaryLatWgs, primaryLngWgs))
        }
    }

    private fun redrawOsmPrimaryMarker(animate: Boolean, zoom: Float?) {
        val view = osmView ?: return
        val gp = GeoPoint(primaryLatWgs, primaryLngWgs)
        val existing = osmPrimaryMarker
        if (existing == null) {
            osmPrimaryMarker = OsmMarker(view).apply {
                position = gp
                setAnchor(OsmMarker.ANCHOR_CENTER, OsmMarker.ANCHOR_BOTTOM)
                title = primaryTitle
            }.also { view.overlays.add(it) }
        } else {
            existing.position = gp
            existing.title = primaryTitle
        }
        if (animate) {
            if (zoom != null) {
                view.controller.setZoom(zoom.toDouble())
            }
            view.controller.animateTo(gp)
        }
        view.invalidate()
    }

    fun renderRoute(waypoints: List<RouteWaypoint>, centerOnFirst: Boolean) {
        routeWaypoints = waypoints.toList()
        if (usingAmap) {
            redrawAmapRoute(centerOnFirst)
        } else {
            redrawOsmRoute(centerOnFirst)
        }
    }

    private fun redrawAmapRoute(centerOnFirst: Boolean) {
        val map = aMap ?: return
        amapRouteMarkers.forEach { it.remove() }
        amapRouteMarkers.clear()

        val gcjPoints = routeWaypoints.map { toAmapLatLng(it.latitude, it.longitude) }
        val line = amapRoutePolyline ?: map.addPolyline(
            PolylineOptions()
                .width(10f)
                .color(0xFF2563EB.toInt())
        ).also { amapRoutePolyline = it }

        if (gcjPoints.size >= 2) {
            line.isVisible = true
            line.points = gcjPoints
        } else {
            line.isVisible = false
            line.points = emptyList()
        }

        gcjPoints.forEachIndexed { idx, ll ->
            val m = map.addMarker(
                MarkerOptions()
                    .position(ll)
                    .title("点 #${idx + 1}")
                    .anchor(0.5f, 0.5f)
            )
            if (m != null) amapRouteMarkers.add(m)
        }

        if (centerOnFirst && gcjPoints.isNotEmpty()) {
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(gcjPoints.first(), defaultZoom))
        }
    }

    private fun redrawOsmRoute(centerOnFirst: Boolean) {
        val view = osmView ?: return
        osmRouteMarkers.forEach { view.overlays.remove(it) }
        osmRouteMarkers.clear()

        val geoPoints = routeWaypoints.map { GeoPoint(it.latitude, it.longitude) }
        val line = osmRoutePolyline ?: OsmPolyline(view).apply {
            outlinePaint.strokeWidth = 8f
            outlinePaint.color = 0xFF2563EB.toInt()
        }.also {
            osmRoutePolyline = it
            view.overlays.add(it)
        }
        line.setPoints(geoPoints)

        geoPoints.forEachIndexed { idx, gp ->
            val m = OsmMarker(view).apply {
                position = gp
                title = "点 #${idx + 1}"
                setAnchor(OsmMarker.ANCHOR_CENTER, OsmMarker.ANCHOR_CENTER)
            }
            osmRouteMarkers.add(m)
            view.overlays.add(m)
        }
        if (centerOnFirst && geoPoints.isNotEmpty()) {
            view.controller.animateTo(geoPoints.first())
        }
        view.invalidate()
    }

    fun updateMovingMarker(latWgs: Double?, lngWgs: Double?, visible: Boolean) {
        if (!visible || latWgs == null || lngWgs == null) {
            movingLatWgs = null
            movingLngWgs = null
            if (usingAmap) {
                amapMovingMarker?.remove()
                amapMovingMarker = null
            } else {
                osmMovingMarker?.let { osmView?.overlays?.remove(it) }
                osmMovingMarker = null
                osmView?.invalidate()
            }
            return
        }
        movingLatWgs = latWgs
        movingLngWgs = lngWgs
        if (usingAmap) {
            val map = aMap ?: return
            val ll = toAmapLatLng(latWgs, lngWgs)
            val m = amapMovingMarker
            if (m == null) {
                amapMovingMarker = map.addMarker(
                    MarkerOptions()
                        .position(ll)
                        .title("模拟位置")
                        .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE))
                )
            } else {
                m.position = ll
            }
        } else {
            val view = osmView ?: return
            val gp = GeoPoint(latWgs, lngWgs)
            val m = osmMovingMarker
            if (m == null) {
                osmMovingMarker = OsmMarker(view).apply {
                    position = gp
                    title = "模拟位置"
                }.also { view.overlays.add(it) }
            } else {
                m.position = gp
            }
            view.invalidate()
        }
    }

    fun onResume() {
        isResumed = true
        runCatching { amapView?.onResume() }
        runCatching { osmView?.onResume() }
    }

    fun onPause() {
        isResumed = false
        runCatching { amapView?.onPause() }
        runCatching { osmView?.onPause() }
    }

    fun onSaveInstanceState(outState: Bundle) {
        lastSavedState = outState
        runCatching { amapView?.onSaveInstanceState(outState) }
    }

    fun onDestroy() {
        isResumed = false
        teardownCurrentView()
    }

    private fun toAmapLatLng(latWgs: Double, lngWgs: Double): LatLng {
        val gcj = CoordinateConverter.wgs84ToGcj02(latWgs, lngWgs)
        return LatLng(gcj.latitude, gcj.longitude)
    }

    companion object {
        private const val TAG = "SmoothMapHost"
        const val APP_PACKAGE_NAME = "com.mockgo.app"
        const val DEBUG_SIGNING_SHA1 = "65:80:8A:88:66:16:29:DA:F2:3F:A1:D6:CB:97:D6:1F:E7:D7:DA:5E"

        fun isRobolectric(): Boolean =
            "robolectric".equals(Build.FINGERPRINT, ignoreCase = true)

        fun effectiveAmapAndroidKey(cfg: SimulationConfig): String =
            cfg.amapAndroidKey.trim().ifBlank { BuildConfig.AMAP_ANDROID_KEY.trim() }

        fun shouldUseAmap3d(cfg: SimulationConfig): Boolean =
            !isRobolectric() && cfg.amapPrivacyAgreed && effectiveAmapAndroidKey(cfg).isNotBlank()

        fun showLayerPickerDialog(context: Context, prefs: PreferencesRepository) {
            val layers = MapLayerType.entries
            val current = prefs.currentConfig().mapLayerType
            val names = layers.map { it.label }.toTypedArray()
            android.app.AlertDialog.Builder(context)
                .setTitle("选择地图图层")
                .setSingleChoiceItems(names, layers.indexOf(current)) { dialog, which ->
                    val chosen = layers[which]
                    prefs.update { it.copy(mapLayerType = chosen) }
                    dialog.dismiss()
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }
}
