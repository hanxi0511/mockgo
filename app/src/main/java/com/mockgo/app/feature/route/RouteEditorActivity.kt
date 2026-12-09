package com.mockgo.app.feature.route

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mockgo.app.MockGoApp
import com.mockgo.app.R
import com.mockgo.app.core.model.GpxParser
import com.mockgo.app.core.model.RouteWaypoint
import com.mockgo.app.databinding.ActivityRouteEditorBinding
import com.mockgo.app.feature.settings.PermissionHelper
import com.mockgo.app.feature.settings.PermissionsActivity
import com.mockgo.app.feature.simulation.SimulationService
import kotlinx.coroutines.launch
import java.util.Locale

class RouteEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRouteEditorBinding
    private var routeId: Long = -1L
    private val waypoints = mutableListOf<RouteWaypoint>()

    private val adapter = WaypointAdapter { index ->
        if (index in waypoints.indices) {
            waypoints.removeAt(index)
            refreshList()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRouteEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setTitle(R.string.title_route_editor)
        binding.toolbar.setNavigationIcon(R.drawable.ic_back)
        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.rvWaypoints.layoutManager = LinearLayoutManager(this)
        binding.rvWaypoints.adapter = adapter

        routeId = intent.getLongExtra(EXTRA_ROUTE_ID, -1L)
        if (routeId > 0L) {
            loadRoute(routeId)
        }

        binding.btnExportGpx.setOnClickListener {
            if (waypoints.size < 2) {
                Toast.makeText(this, "至少需要 2 个点位才能导出", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val name = binding.etRouteName.text.toString().trim().ifBlank { "MockGo线路" }
            val gpx = GpxParser.export(name, waypoints)
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("MockGo GPX", gpx))
            AlertDialog.Builder(this)
                .setTitle("GPX 已复制到剪贴板")
                .setMessage(gpx.take(800))
                .setPositiveButton("确定", null)
                .show()
        }

        binding.btnSaveRouteChanges.setOnClickListener { saveChanges() }

        binding.btnStartRouteFromEditor.setOnClickListener {
            if (waypoints.size < 2) {
                Toast.makeText(this, "线路点位不足 2 个", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (!PermissionHelper.isMockLocationAllowed(this)) {
                startActivity(Intent(this, PermissionsActivity::class.java))
                return@setOnClickListener
            }
            val name = binding.etRouteName.text.toString().trim().ifBlank { "模拟线路" }
            SimulationService.startRoute(this, name, waypoints.toList())
            Toast.makeText(this, "已启动线路模拟", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun loadRoute(id: Long) {
        val app = application as MockGoApp
        lifecycleScope.launch {
            val loaded = app.routeRepository.getRouteWithPoints(id) ?: return@launch
            binding.etRouteName.setText(loaded.route.name)
            waypoints.clear()
            waypoints.addAll(
                loaded.points.sortedBy { it.pointOrder }.map {
                    RouteWaypoint(it.latitude, it.longitude, it.altitude, it.speed.takeIf { s -> s > 0f })
                }
            )
            refreshList()
        }
    }

    private fun saveChanges() {
        if (waypoints.size < 2) {
            Toast.makeText(this, "至少需要保留 2 个点位", Toast.LENGTH_SHORT).show()
            return@saveChanges
        }
        val app = application as MockGoApp
        val name = binding.etRouteName.text.toString().trim().ifBlank { "未命名线路" }
        val speed = app.preferencesRepository.currentConfig().currentSpeedMetersPerSec()
        lifecycleScope.launch {
            routeId = app.routeRepository.saveRoute(
                name = name,
                description = "${waypoints.size} 个节点",
                waypoints = waypoints.toList(),
                existingId = routeId.takeIf { it > 0 },
                estimatedSpeedMps = speed
            )
            Toast.makeText(this@RouteEditorActivity, "线路保存成功", Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshList() {
        adapter.submitList(waypoints.mapIndexed { idx, wp -> idx to wp })
    }

    private class WaypointAdapter(
        private val onDelete: (Int) -> Unit
    ) : androidx.recyclerview.widget.ListAdapter<Pair<Int, RouteWaypoint>, WaypointAdapter.VH>(DIFF) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_waypoint, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val (idx, wp) = getItem(position)
            holder.index.text = "#${idx + 1}"
            holder.coords.text = String.format(Locale.US, "%.6f, %.6f", wp.latitude, wp.longitude)
            holder.alt.text = String.format(Locale.US, "海拔: %.1f m", wp.altitude)
            holder.delete.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onDelete(pos)
            }
        }

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val index: TextView = v.findViewById(R.id.tv_wp_index)
            val coords: TextView = v.findViewById(R.id.tv_wp_coords)
            val alt: TextView = v.findViewById(R.id.tv_wp_alt)
            val delete: ImageButton = v.findViewById(R.id.btn_wp_delete)
        }

        companion object {
            private val DIFF = object : androidx.recyclerview.widget.DiffUtil.ItemCallback<Pair<Int, RouteWaypoint>>() {
                override fun areItemsTheSame(a: Pair<Int, RouteWaypoint>, b: Pair<Int, RouteWaypoint>) = a.first == b.first
                override fun areContentsTheSame(a: Pair<Int, RouteWaypoint>, b: Pair<Int, RouteWaypoint>) = a == b
            }
        }
    }

    companion object {
        const val EXTRA_ROUTE_ID = "extra_route_id"
    }
}
