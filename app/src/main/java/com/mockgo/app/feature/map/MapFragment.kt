package com.mockgo.app.feature.map

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mockgo.app.MockGoApp
import com.mockgo.app.R
import com.mockgo.app.core.data.PlaceSearchResult
import com.mockgo.app.core.model.CoordSystem
import com.mockgo.app.core.model.CoordinateConverter
import com.mockgo.app.core.model.SimulationConfig
import com.mockgo.app.core.model.SimulationMode
import com.mockgo.app.core.simulation.SimulationController
import com.mockgo.app.databinding.FragmentMapBinding
import com.mockgo.app.feature.settings.PermissionHelper
import com.mockgo.app.feature.settings.PermissionsActivity
import com.mockgo.app.feature.simulation.SimulationService
import kotlinx.coroutines.launch
import java.util.Locale

class MapFragment : Fragment() {

    private var _binding: FragmentMapBinding? = null
    private val binding get() = _binding!!

    private var selectedLat = 39.9042
    private var selectedLng = 116.4074
    private var selectedTitle = "默认位置 (天安门)"
    private var selectedAddress = ""
    private var mapHost: SmoothMapHost? = null
    private var privacyPromptShown = false

    private val searchAdapter = SearchResultAdapter { place ->
        binding.cardSearchResults.visibility = View.GONE
        focusLocation(place.latitude, place.longitude, place.name, place.address)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMapBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val app = requireActivity().application as MockGoApp
        val cfg = app.preferencesRepository.currentConfig()
        selectedLat = cfg.defaultLat
        selectedLng = cfg.defaultLng

        setupMap(cfg, savedInstanceState)
        setupSearch()
        setupControls()
        observeState()
        updateSelectedUi()
        maybePromptAmapPrivacy(cfg)
    }

    private fun setupMap(cfg: SimulationConfig, savedInstanceState: Bundle?) {
        val host = SmoothMapHost(
            context = requireContext(),
            container = binding.mapContainer,
            initialLatWgs = selectedLat,
            initialLngWgs = selectedLng,
            defaultZoom = 15f,
            primaryMarkerTitlePrefix = selectedTitle,
            onTapWgs = { lat, lng ->
                binding.cardSearchResults.visibility = View.GONE
                onMapPointPicked(lat, lng)
            },
            onLongPressWgs = { lat, lng ->
                onMapPointPicked(lat, lng)
            }
        )
        host.attach(cfg, savedInstanceState)
        host.setPrimaryMarker(selectedLat, selectedLng, selectedTitle, animateCamera = false)
        mapHost = host

        binding.cardAmap3dBanner.setOnClickListener { showAmap3dSetupOrPrivacyDialog() }
        updateAmapBanner(cfg)
    }

    private fun updateAmapBanner(cfg: SimulationConfig) {
        if (SmoothMapHost.shouldUseAmap3d(cfg)) {
            binding.cardAmap3dBanner.visibility = View.GONE
        } else {
            binding.cardAmap3dBanner.visibility = View.VISIBLE
            binding.tvAmap3dBanner.text = if (SmoothMapHost.effectiveAmapAndroidKey(cfg).isNotBlank()) {
                "点击同意隐私说明，即可启用高德 3D 矢量流畅地图 ›"
            } else {
                "当前为瓦片底图 · 点此配置高德 Android Key 升级 3D 矢量地图 ›"
            }
        }
    }

    private fun maybePromptAmapPrivacy(cfg: SimulationConfig) {
        if (privacyPromptShown || SmoothMapHost.isRobolectric()) return
        if (SmoothMapHost.effectiveAmapAndroidKey(cfg).isNotBlank() && !cfg.amapPrivacyAgreed) {
            privacyPromptShown = true
            showAmap3dSetupOrPrivacyDialog()
        }
    }

    private fun showAmap3dSetupOrPrivacyDialog() {
        val app = requireActivity().application as MockGoApp
        val cfg = app.preferencesRepository.currentConfig()
        val existingKey = SmoothMapHost.effectiveAmapAndroidKey(cfg)
        val ctx = requireContext()

        if (existingKey.isNotBlank() && !cfg.amapPrivacyAgreed) {
            AlertDialog.Builder(ctx)
                .setTitle("高德 3D 矢量地图隐私确认")
                .setMessage(
                    "高德地图 Android 3D SDK 需要联网加载矢量底图资源。\n\n" +
                        "同意后即可启用与原版相同的 OpenGL 3D 矢量流畅地图（所有模拟坐标仍自动在 WGS-84 与 GCJ-02 间精确换算）。"
                )
                .setPositiveButton("同意并启用") { _, _ ->
                    app.preferencesRepository.update { it.copy(amapPrivacyAgreed = true) }
                }
                .setNegativeButton("暂不启用", null)
                .show()
            return
        }

        val info = "请在高德开放平台 (lbs.amap.com) 创建平台类型为「Android平台」的 Key：\n\n" +
            "• PackageName：${SmoothMapHost.APP_PACKAGE_NAME}\n" +
            "• 安全码 SHA1：${SmoothMapHost.DEBUG_SIGNING_SHA1}"
        val input = EditText(ctx).apply {
            hint = "粘贴高德「Android平台」Key"
            setText(cfg.amapAndroidKey)
            setSingleLine(true)
            setPadding(48, 24, 48, 16)
        }
        AlertDialog.Builder(ctx)
            .setTitle("启用高德 3D 矢量流畅地图")
            .setMessage(info)
            .setView(input)
            .setPositiveButton("保存并启用") { _, _ ->
                val entered = input.text?.toString()?.trim().orEmpty()
                if (entered.isNotEmpty()) {
                    app.preferencesRepository.update {
                        it.copy(amapAndroidKey = entered, amapPrivacyAgreed = true)
                    }
                    Toast.makeText(ctx, "已切换为高德 3D 矢量地图", Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("复制SHA1") { _, _ ->
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("MockGo SHA1", SmoothMapHost.DEBUG_SIGNING_SHA1))
                Toast.makeText(ctx, "SHA1 已复制到剪贴板", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun onMapPointPicked(lat: Double, lng: Double) {
        selectedLat = lat
        selectedLng = lng
        selectedTitle = "地图选点"
        selectedAddress = ""
        updateMarkerAndCenter(animate = false)
        updateSelectedUi()

        val app = requireActivity().application as MockGoApp
        val key = app.preferencesRepository.currentConfig().amapWebKey
        viewLifecycleOwner.lifecycleScope.launch {
            val addr = app.geocodingRepository.reverseGeocode(lat, lng, key)
            if (addr.isNotBlank() && _binding != null && selectedLat == lat && selectedLng == lng) {
                selectedAddress = addr
                selectedTitle = addr.substringBefore(",").ifBlank { "地图选点" }
                updateSelectedUi()
            }
        }
    }

    private fun setupSearch() {
        binding.rvSearchResults.layoutManager = LinearLayoutManager(requireContext())
        binding.rvSearchResults.adapter = searchAdapter

        binding.btnSearch.setOnClickListener { runSearch() }
        binding.btnClearSearch.setOnClickListener {
            binding.etSearch.setText("")
            binding.cardSearchResults.visibility = View.GONE
        }
        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                binding.btnClearSearch.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        binding.etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                runSearch()
                true
            } else {
                false
            }
        }
    }

    private fun runSearch() {
        val query = binding.etSearch.text?.toString()?.trim().orEmpty()
        if (query.isEmpty()) {
            binding.cardSearchResults.visibility = View.GONE
            return
        }
        val app = requireActivity().application as MockGoApp
        val cfg = app.preferencesRepository.currentConfig()
        viewLifecycleOwner.lifecycleScope.launch {
            if (cfg.saveHistory) {
                app.locationRepository.recordSearchKeyword(query)
            }
            val list = app.geocodingRepository.search(query, cfg.amapWebKey)
            if (_binding == null) return@launch
            if (list.isEmpty()) {
                binding.cardSearchResults.visibility = View.GONE
                if (cfg.amapWebKey.isBlank()) {
                    showAmapKeyQuickSetupDialog()
                } else {
                    Toast.makeText(
                        requireContext(),
                        "未找到匹配地点，请尝试简称（如「锦业一路」）或检查高德 Web 服务 Key",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } else {
                searchAdapter.submitList(list)
                binding.tvAmapKeyTip.visibility = if (cfg.amapWebKey.isBlank()) View.VISIBLE else View.GONE
                binding.tvAmapKeyTip.setOnClickListener { showAmapKeyQuickSetupDialog() }
                binding.cardSearchResults.visibility = View.VISIBLE
            }
        }
    }

    private fun showAmapKeyQuickSetupDialog() {
        val ctx = requireContext()
        val input = android.widget.EditText(ctx).apply {
            hint = "粘贴免费高德 Web 服务 Key (lbs.amap.com)"
            setSingleLine(true)
            setPadding(48, 32, 48, 24)
        }
        androidx.appcompat.app.AlertDialog.Builder(ctx)
            .setTitle("未搜到该详细地名")
            .setMessage(
                "当前使用免 Key 的 OpenStreetMap/Photon 检索，道路与地标齐全，但部分具体公司或大厦名称可能未收录。\n\n" +
                    "• 搜企业/大楼（如「陕西省移动公司」）：可在 lbs.amap.com 免费申请个人「Web 服务」Key 并在此填入；\n" +
                    "• 也可尝试简写关键词或路名（如「锦业一路」「陕西移动」）。"
            )
            .setView(input)
            .setPositiveButton("保存并重搜") { _, _ ->
                val entered = input.text?.toString()?.trim().orEmpty()
                if (entered.isNotEmpty()) {
                    val app = requireActivity().application as MockGoApp
                    app.preferencesRepository.update { it.copy(amapWebKey = entered) }
                    runSearch()
                }
            }
            .setNegativeButton("暂不填写", null)
            .show()
    }

    private fun setupControls() {
        binding.btnMapLayer.setOnClickListener { showMapLayerDialog() }
        binding.btnRecenter.setOnClickListener {
            mapHost?.recenterCamera()
            Toast.makeText(requireContext(), "已定位到当前目标点", Toast.LENGTH_SHORT).show()
        }
        binding.fabCoordInput.setOnClickListener { showCoordinateDialog() }

        binding.fabToggleJoystick.setOnClickListener {
            val st = SimulationController.state.value
            if (st.mode == SimulationMode.IDLE) {
                Toast.makeText(requireContext(), "请先开始模拟位置", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (!PermissionHelper.hasOverlayPermission(requireContext())) {
                Toast.makeText(requireContext(), "需要悬浮窗权限才能显示摇杆", Toast.LENGTH_SHORT).show()
                startActivity(PermissionHelper.openOverlaySettingsIntent(requireContext()))
                return@setOnClickListener
            }
            SimulationService.toggleJoystick(requireContext())
        }

        binding.btnToggleSimulation.setOnClickListener {
            val st = SimulationController.state.value
            if (st.mode != SimulationMode.IDLE) {
                SimulationService.stop(requireContext())
            } else {
                startPointSimulation(showJoystick = false)
            }
        }

        binding.btnJoystickMode.setOnClickListener {
            if (!PermissionHelper.hasOverlayPermission(requireContext())) {
                Toast.makeText(requireContext(), "请先开启悬浮窗权限", Toast.LENGTH_SHORT).show()
                startActivity(PermissionHelper.openOverlaySettingsIntent(requireContext()))
                return@setOnClickListener
            }
            val st = SimulationController.state.value
            if (st.mode != SimulationMode.IDLE) {
                SimulationService.toggleJoystick(requireContext())
            } else {
                startPointSimulation(showJoystick = true)
            }
        }

        binding.btnFavoritePoint.setOnClickListener {
            val app = requireActivity().application as MockGoApp
            val alt = app.preferencesRepository.currentConfig().defaultAltitude
            viewLifecycleOwner.lifecycleScope.launch {
                app.locationRepository.recordTeleport(
                    name = selectedTitle,
                    address = selectedAddress,
                    latitude = selectedLat,
                    longitude = selectedLng,
                    altitude = alt,
                    isFavorite = true
                )
                Toast.makeText(requireContext(), "已收藏当前点位", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun startPointSimulation(showJoystick: Boolean) {
        val ctx = requireContext()
        if (!PermissionHelper.isLocationServiceEnabled(ctx)) {
            Toast.makeText(ctx, "请先打开手机定位服务", Toast.LENGTH_SHORT).show()
            startActivity(PermissionHelper.openLocationSourceSettingsIntent())
            return
        }
        if (!PermissionHelper.isMockLocationAllowed(ctx)) {
            AlertDialog.Builder(ctx)
                .setTitle("需要模拟位置权限")
                .setMessage("请在系统“开发者选项 -> 选择模拟位置信息应用”中选择 MockGo，然后返回重试。")
                .setPositiveButton("去设置") { _, _ ->
                    startActivity(Intent(ctx, PermissionsActivity::class.java))
                }
                .setNegativeButton("取消", null)
                .show()
            return
        }

        val app = requireActivity().application as MockGoApp
        val cfg = app.preferencesRepository.currentConfig()
        SimulationService.startPoint(ctx, selectedLat, selectedLng, cfg.defaultAltitude, showJoystick)

        if (cfg.saveHistory) {
            viewLifecycleOwner.lifecycleScope.launch {
                app.locationRepository.recordTeleport(
                    name = selectedTitle,
                    address = selectedAddress,
                    latitude = selectedLat,
                    longitude = selectedLng,
                    altitude = cfg.defaultAltitude,
                    isFavorite = false
                )
            }
        }
    }

    private fun showCoordinateDialog() {
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etCoords = EditText(requireContext()).apply {
            hint = "纬度,经度（如 39.9042,116.4074）"
            setText(String.format(Locale.US, "%.6f, %.6f", selectedLat, selectedLng))
        }
        val rg = RadioGroup(requireContext()).apply {
            orientation = RadioGroup.HORIZONTAL
        }
        val rbWgs = android.widget.RadioButton(requireContext()).apply { id = View.generateViewId(); text = "WGS-84" }
        val rbGcj = android.widget.RadioButton(requireContext()).apply { id = View.generateViewId(); text = "GCJ-02" }
        val rbBd = android.widget.RadioButton(requireContext()).apply { id = View.generateViewId(); text = "BD-09" }
        rg.addView(rbWgs)
        rg.addView(rbGcj)
        rg.addView(rbBd)
        rg.check(rbWgs.id)

        container.addView(etCoords)
        container.addView(rg)

        AlertDialog.Builder(requireContext())
            .setTitle("输入目标坐标")
            .setView(container)
            .setPositiveButton("确定") { _, _ ->
                val parsed = CoordinateConverter.parseCoordinateInput(etCoords.text.toString())
                if (parsed == null) {
                    Toast.makeText(requireContext(), "坐标格式无效", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val srcSys = when (rg.checkedRadioButtonId) {
                    rbGcj.id -> CoordSystem.GCJ02
                    rbBd.id -> CoordSystem.BD09
                    else -> CoordSystem.WGS84
                }
                val wgs = CoordinateConverter.toWgs84(parsed.latitude, parsed.longitude, srcSys)
                focusLocation(wgs.latitude, wgs.longitude, "手动坐标 (${srcSys.name})")
            }
            .setNegativeButton("取消", null)
            .show()
    }

    fun focusLocation(lat: Double, lng: Double, title: String, address: String = "") {
        selectedLat = lat
        selectedLng = lng
        selectedTitle = title
        selectedAddress = address
        if (_binding != null) {
            updateMarkerAndCenter(animate = true)
            updateSelectedUi()
        }
    }

    private fun updateMarkerAndCenter(animate: Boolean) {
        mapHost?.setPrimaryMarker(selectedLat, selectedLng, selectedTitle, animateCamera = animate)
    }

    private fun updateSelectedUi() {
        val app = requireActivity().application as MockGoApp
        val cfg = app.preferencesRepository.currentConfig()
        val displayPt = CoordinateConverter.fromWgs84(selectedLat, selectedLng, cfg.displayCoordSystem)
        binding.tvSelectedTitle.text = selectedTitle
        binding.tvSelectedCoords.text = String.format(
            Locale.US,
            "%s: %.6f, %.6f  | 海拔 %.0fm",
            cfg.displayCoordSystem.name,
            displayPt.latitude,
            displayPt.longitude,
            cfg.defaultAltitude
        )
    }

    private fun observeState() {
        val app = requireActivity().application as MockGoApp
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    app.preferencesRepository.config.collect { cfg ->
                        mapHost?.syncConfig(cfg)
                        updateAmapBanner(cfg)
                        updateSelectedUi()
                    }
                }
                launch {
                    SimulationController.state.collect { st ->
                        val active = st.mode != SimulationMode.IDLE
                        val ctx = requireContext()
                        binding.btnToggleSimulation.text = if (active) {
                            getString(R.string.action_stop_sim)
                        } else {
                            getString(R.string.action_start_sim)
                        }
                        binding.btnToggleSimulation.backgroundTintList = ColorStateList.valueOf(
                            ContextCompat.getColor(
                                ctx,
                                if (active) R.color.danger else R.color.primary
                            )
                        )
                        binding.btnJoystickMode.text = when {
                            !active -> "带摇杆启动"
                            st.joystickVisible -> getString(R.string.action_hide_joystick)
                            else -> getString(R.string.action_show_joystick)
                        }

                        binding.tvSimStatus.backgroundTintList = ColorStateList.valueOf(
                            ContextCompat.getColor(
                                ctx,
                                when {
                                    st.lastError != null -> R.color.danger_container
                                    active -> R.color.success_container
                                    else -> R.color.surface_variant
                                }
                            )
                        )
                        binding.tvSimStatus.setTextColor(
                            ContextCompat.getColor(
                                ctx,
                                when {
                                    st.lastError != null -> R.color.danger
                                    active -> R.color.success
                                    else -> R.color.text_secondary
                                }
                            )
                        )
                        binding.tvSimStatus.text = when {
                            st.lastError != null -> "错误：${st.lastError}"
                            st.mode == SimulationMode.ROUTE ->
                                "● 线路模拟中 (${(st.routeProgress * 100).toInt()}%)"
                            st.mode == SimulationMode.POINT -> {
                                val pt = st.currentPoint
                                if (pt != null) {
                                    String.format(
                                        Locale.US,
                                        "● 位置模拟中 · 卫星 %d",
                                        pt.satelliteCount
                                    )
                                } else "● 位置模拟中"
                            }
                            else -> "○ 未开启模拟"
                        }
                        if (active && st.currentPoint != null) {
                            val pt = st.currentPoint
                            mapHost?.updatePrimaryMarkerOnly(pt.latitude, pt.longitude)
                        }
                    }
                }
            }
        }
    }

    private fun showMapLayerDialog() {
        val app = requireActivity().application as MockGoApp
        SmoothMapHost.showLayerPickerDialog(requireContext(), app.preferencesRepository)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden) {
            mapHost?.onPause()
        } else {
            mapHost?.onResume()
        }
    }

    override fun onResume() {
        super.onResume()
        mapHost?.onResume()
        val st = SimulationController.state.value
        if (st.mode != SimulationMode.IDLE && st.currentPoint != null) {
            mapHost?.setPrimaryMarker(
                st.currentPoint.latitude,
                st.currentPoint.longitude,
                selectedTitle,
                animateCamera = true
            )
        }
    }

    override fun onPause() {
        mapHost?.onPause()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapHost?.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        mapHost?.onDestroy()
        mapHost = null
        _binding = null
        super.onDestroyView()
    }

    private class SearchResultAdapter(
        private val onClick: (PlaceSearchResult) -> Unit
    ) : ListAdapter<PlaceSearchResult, SearchResultAdapter.VH>(DIFF) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_search_result, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = getItem(position)
            holder.name.text = item.name
            holder.addr.text = item.address
            holder.itemView.setOnClickListener { onClick(item) }
        }

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val name: TextView = v.findViewById(R.id.tv_place_name)
            val addr: TextView = v.findViewById(R.id.tv_place_address)
        }

        companion object {
            private val DIFF = object : DiffUtil.ItemCallback<PlaceSearchResult>() {
                override fun areItemsTheSame(oldItem: PlaceSearchResult, newItem: PlaceSearchResult): Boolean =
                    oldItem.name == newItem.name &&
                        oldItem.latitude == newItem.latitude &&
                        oldItem.longitude == newItem.longitude

                override fun areContentsTheSame(oldItem: PlaceSearchResult, newItem: PlaceSearchResult): Boolean =
                    oldItem == newItem
            }
        }
    }
}
