package com.mockgo.app.feature.route

import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.mockgo.app.MockGoApp
import com.mockgo.app.R
import com.mockgo.app.core.data.RouteRepository
import com.mockgo.app.core.model.GpxParser
import com.mockgo.app.core.model.RouteWaypoint
import com.mockgo.app.core.model.SimulationMode
import com.mockgo.app.core.simulation.SimulationController
import com.mockgo.app.databinding.FragmentRouteBinding
import com.mockgo.app.feature.map.SmoothMapHost
import com.mockgo.app.feature.settings.PermissionHelper
import com.mockgo.app.feature.settings.PermissionsActivity
import com.mockgo.app.feature.simulation.SimulationService
import kotlinx.coroutines.launch
import java.util.Locale

class RouteFragment : Fragment() {

    private var _binding: FragmentRouteBinding? = null
    private val binding get() = _binding!!

    private val waypoints = mutableListOf<RouteWaypoint>()
    private var currentRouteName = "自定义线路"
    private var editingRouteId: Long? = null

    private var routeMapHost: SmoothMapHost? = null

    private val gpxPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            requireContext().contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.onSuccess { xml ->
            if (xml == null) {
                Toast.makeText(requireContext(), "无法读取文件", Toast.LENGTH_SHORT).show()
                return@onSuccess
            }
            val alt = (requireActivity().application as MockGoApp).preferencesRepository.currentConfig().defaultAltitude
            when (val res = GpxParser.parse(xml, alt)) {
                is GpxParser.ParseResult.Success -> {
                    waypoints.clear()
                    waypoints.addAll(res.document.waypoints)
                    currentRouteName = res.document.name
                    editingRouteId = null
                    redrawRoute(centerOnFirst = true)
                    Toast.makeText(requireContext(), "已导入 ${waypoints.size} 个点", Toast.LENGTH_SHORT).show()
                }
                is GpxParser.ParseResult.Error -> {
                    Toast.makeText(requireContext(), res.message, Toast.LENGTH_LONG).show()
                }
            }
        }.onFailure {
            Toast.makeText(requireContext(), "读取 GPX 失败: ${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentRouteBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val app = requireActivity().application as MockGoApp
        val cfg = app.preferencesRepository.currentConfig()

        val host = SmoothMapHost(
            context = requireContext(),
            container = binding.routeMapContainer,
            initialLatWgs = cfg.defaultLat,
            initialLngWgs = cfg.defaultLng,
            defaultZoom = 14.5f,
            onTapWgs = { lat, lng ->
                val alt = app.preferencesRepository.currentConfig().defaultAltitude
                waypoints.add(RouteWaypoint(lat, lng, alt))
                redrawRoute(centerOnFirst = false)
            },
            onLongPressWgs = { _, _ -> }
        )
        host.attach(cfg, savedInstanceState)
        routeMapHost = host

        setupButtons()
        observeState()
        redrawRoute(centerOnFirst = false)
    }

    private fun setupButtons() {
        binding.btnRouteLayer.setOnClickListener {
            val app = requireActivity().application as MockGoApp
            SmoothMapHost.showLayerPickerDialog(requireContext(), app.preferencesRepository)
        }

        binding.btnRouteRecenter.setOnClickListener {
            routeMapHost?.recenterCamera()
        }

        binding.btnRouteUndo.setOnClickListener {
            if (waypoints.isNotEmpty()) {
                waypoints.removeAt(waypoints.lastIndex)
                redrawRoute(centerOnFirst = false)
            }
        }

        binding.btnRouteClear.setOnClickListener {
            waypoints.clear()
            editingRouteId = null
            redrawRoute(centerOnFirst = false)
        }

        binding.btnRouteGpx.setOnClickListener {
            gpxPicker.launch(arrayOf("application/gpx+xml", "text/xml", "application/xml", "*/*"))
        }

        binding.btnRouteSave.setOnClickListener {
            if (waypoints.size < 2) {
                Toast.makeText(requireContext(), "请至少添加 2 个途经点", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val et = EditText(requireContext()).apply { setText(currentRouteName) }
            AlertDialog.Builder(requireContext())
                .setTitle("保存线路")
                .setView(et)
                .setPositiveButton("保存") { _, _ ->
                    val name = et.text.toString().trim().ifBlank { "未命名线路" }
                    currentRouteName = name
                    val app = requireActivity().application as MockGoApp
                    val speed = app.preferencesRepository.currentConfig().currentSpeedMetersPerSec()
                    viewLifecycleOwner.lifecycleScope.launch {
                        editingRouteId = app.routeRepository.saveRoute(
                            name = name,
                            description = "${waypoints.size} 个节点",
                            waypoints = waypoints.toList(),
                            existingId = editingRouteId,
                            estimatedSpeedMps = speed
                        )
                        Toast.makeText(requireContext(), "线路已保存", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("取消", null)
                .show()
        }

        binding.btnRouteStartStop.setOnClickListener {
            val st = SimulationController.state.value
            if (st.mode == SimulationMode.ROUTE) {
                SimulationService.stop(requireContext())
                return@setOnClickListener
            }
            if (waypoints.size < 2) {
                Toast.makeText(requireContext(), "请至少添加 2 个途经点", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (!PermissionHelper.isMockLocationAllowed(requireContext())) {
                startActivity(Intent(requireContext(), PermissionsActivity::class.java))
                return@setOnClickListener
            }
            SimulationService.startRoute(requireContext(), currentRouteName, waypoints.toList())
        }

        binding.btnRoutePauseResume.setOnClickListener {
            SimulationService.togglePauseRoute(requireContext())
        }
    }

    fun loadSavedRoute(routeId: Long) {
        val app = requireActivity().application as MockGoApp
        viewLifecycleOwner.lifecycleScope.launch {
            val loaded = app.routeRepository.getRouteWithPoints(routeId) ?: return@launch
            currentRouteName = loaded.route.name
            editingRouteId = loaded.route.id
            waypoints.clear()
            waypoints.addAll(
                loaded.points.sortedBy { it.pointOrder }.map {
                    RouteWaypoint(it.latitude, it.longitude, it.altitude, it.speed.takeIf { s -> s > 0f })
                }
            )
            if (_binding != null) {
                redrawRoute(centerOnFirst = true)
            }
        }
    }

    private fun redrawRoute(centerOnFirst: Boolean) {
        routeMapHost?.renderRoute(waypoints, centerOnFirst)

        val dist = RouteRepository.calculateTotalDistance(waypoints)
        val speed = (requireActivity().application as MockGoApp).preferencesRepository
            .currentConfig()
            .currentSpeedMetersPerSec()
        val estSec = (dist / speed).toInt()
        binding.tvRouteStats.text = String.format(
            Locale.US,
            "点位: %d · 总长: %.0f m · 预计耗时: %d 秒",
            waypoints.size,
            dist,
            estSec
        )
    }

    private fun observeState() {
        val app = requireActivity().application as MockGoApp
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    app.preferencesRepository.config.collect { cfg ->
                        routeMapHost?.syncConfig(cfg)
                    }
                }
                launch {
                    SimulationController.state.collect { st ->
                        val inRoute = st.mode == SimulationMode.ROUTE
                        binding.btnRouteStartStop.text = if (inRoute) "停止线路模拟" else "开始线路模拟"
                        binding.btnRouteStartStop.backgroundTintList = ColorStateList.valueOf(
                            ContextCompat.getColor(
                                requireContext(),
                                if (inRoute) R.color.danger else R.color.primary
                            )
                        )
                        binding.btnRoutePauseResume.visibility = if (inRoute) View.VISIBLE else View.GONE
                        binding.btnRoutePauseResume.text = if (st.isPaused) "继续" else "暂停"

                        val pt = st.currentPoint
                        routeMapHost?.updateMovingMarker(
                            pt?.latitude,
                            pt?.longitude,
                            visible = inRoute && pt != null
                        )
                    }
                }
            }
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden) {
            routeMapHost?.onPause()
        } else {
            routeMapHost?.onResume()
        }
    }

    override fun onResume() {
        super.onResume()
        routeMapHost?.onResume()
    }

    override fun onPause() {
        routeMapHost?.onPause()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        routeMapHost?.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        routeMapHost?.onDestroy()
        routeMapHost = null
        _binding = null
        super.onDestroyView()
    }
}
