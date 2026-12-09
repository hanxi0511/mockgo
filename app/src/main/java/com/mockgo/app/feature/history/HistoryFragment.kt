package com.mockgo.app.feature.history

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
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
import com.mockgo.app.app.MainActivity
import com.mockgo.app.core.data.LocationHistoryEntity
import com.mockgo.app.core.data.RouteEntity
import com.mockgo.app.databinding.FragmentHistoryBinding
import com.mockgo.app.feature.route.RouteEditorActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryFragment : Fragment() {

    private enum class Tab { HISTORY, FAVORITES, ROUTES }

    private var _binding: FragmentHistoryBinding? = null
    private val binding get() = _binding!!

    private var currentTab = Tab.HISTORY
    private var queryText = ""
    private var listJob: Job? = null
    private var filterDebounceJob: Job? = null

    private val locationAdapter = LocationAdapter(
        onSelect = { item ->
            (activity as? MainActivity)?.openMapAt(item.latitude, item.longitude, item.name)
        },
        onToggleFav = { item ->
            val app = requireActivity().application as MockGoApp
            viewLifecycleOwner.lifecycleScope.launch {
                app.locationRepository.setFavorite(item.id, !item.isFavorite)
            }
        },
        onDelete = { item ->
            val app = requireActivity().application as MockGoApp
            viewLifecycleOwner.lifecycleScope.launch {
                app.locationRepository.deleteHistory(item.id)
            }
        }
    )

    private val routeAdapter = RouteAdapter(
        onSelect = { route ->
            val intent = Intent(requireContext(), RouteEditorActivity::class.java).apply {
                putExtra(RouteEditorActivity.EXTRA_ROUTE_ID, route.id)
            }
            startActivity(intent)
        },
        onToggleFav = { route ->
            val app = requireActivity().application as MockGoApp
            viewLifecycleOwner.lifecycleScope.launch {
                app.routeRepository.setFavorite(route.id, !route.isFavorite)
            }
        },
        onDelete = { route ->
            val app = requireActivity().application as MockGoApp
            viewLifecycleOwner.lifecycleScope.launch {
                app.routeRepository.deleteRoute(route.id)
            }
        }
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHistoryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.rvHistory.layoutManager = LinearLayoutManager(requireContext())

        binding.chipGroupTabs.setOnCheckedStateChangeListener { _, checkedIds ->
            currentTab = when (checkedIds.firstOrNull()) {
                R.id.chip_tab_favorites -> Tab.FAVORITES
                R.id.chip_tab_routes -> Tab.ROUTES
                else -> Tab.HISTORY
            }
            subscribeData()
        }

        binding.etFilterHistory.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val next = s?.toString()?.trim().orEmpty()
                if (next == queryText) return
                queryText = next
                filterDebounceJob?.cancel()
                filterDebounceJob = viewLifecycleOwner.lifecycleScope.launch {
                    if (next.isNotEmpty()) {
                        delay(180L)
                    }
                    subscribeData()
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.btnClearHistory.setOnClickListener { confirmClear() }
        subscribeData()
    }

    private fun subscribeData() {
        listJob?.cancel()
        val app = requireActivity().application as MockGoApp
        listJob = viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                when (currentTab) {
                    Tab.HISTORY -> {
                        if (binding.rvHistory.adapter !== locationAdapter) {
                            binding.rvHistory.adapter = locationAdapter
                        }
                        val flow = if (queryText.isBlank()) {
                            app.locationRepository.observeHistory()
                        } else {
                            app.locationRepository.searchHistory(queryText)
                        }
                        flow.collect { list ->
                            locationAdapter.submitList(list)
                            binding.tvEmptyHistory.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                        }
                    }

                    Tab.FAVORITES -> {
                        if (binding.rvHistory.adapter !== locationAdapter) {
                            binding.rvHistory.adapter = locationAdapter
                        }
                        app.locationRepository.observeFavorites().collect { list ->
                            val filtered = if (queryText.isBlank()) list else {
                                list.filter {
                                    it.name.contains(queryText, true) || it.address.contains(queryText, true)
                                }
                            }
                            locationAdapter.submitList(filtered)
                            binding.tvEmptyHistory.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
                        }
                    }

                    Tab.ROUTES -> {
                        if (binding.rvHistory.adapter !== routeAdapter) {
                            binding.rvHistory.adapter = routeAdapter
                        }
                        app.routeRepository.observeRoutes().collect { list ->
                            val filtered = if (queryText.isBlank()) list else {
                                list.filter { it.name.contains(queryText, true) }
                            }
                            routeAdapter.submitList(filtered)
                            binding.tvEmptyHistory.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
                        }
                    }
                }
            }
        }
    }

    private fun confirmClear() {
        val msg = when (currentTab) {
            Tab.HISTORY -> "确定清除全部传送位置历史吗？"
            Tab.FAVORITES -> "确定清除仅保留非收藏项外的所有历史吗？（此操作将清除所有位置记录）"
            Tab.ROUTES -> "确定清除所有已保存线路吗？"
        }
        val app = requireActivity().application as MockGoApp
        AlertDialog.Builder(requireContext())
            .setTitle("清除记录")
            .setMessage(msg)
            .setPositiveButton("确定") { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    when (currentTab) {
                        Tab.HISTORY -> app.locationRepository.clearNonFavorites()
                        Tab.FAVORITES -> app.locationRepository.clearAllHistory()
                        Tab.ROUTES -> app.routeRepository.clearAll()
                    }
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private class LocationAdapter(
        private val onSelect: (LocationHistoryEntity) -> Unit,
        private val onToggleFav: (LocationHistoryEntity) -> Unit,
        private val onDelete: (LocationHistoryEntity) -> Unit
    ) : ListAdapter<LocationHistoryEntity, RecordVH>(LOC_DIFF) {

        private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecordVH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_location_record, parent, false)
            return RecordVH(v)
        }

        override fun onBindViewHolder(holder: RecordVH, position: Int) {
            val item = getItem(position)
            holder.title.text = item.name
            holder.subtitle.text = item.address.ifBlank {
                String.format(Locale.US, "%.6f, %.6f", item.latitude, item.longitude)
            }
            holder.meta.text = String.format(
                Locale.US,
                "%.5f, %.5f · %s",
                item.latitude,
                item.longitude,
                fmt.format(Date(item.timestamp))
            )
            holder.fav.setImageResource(
                if (item.isFavorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border
            )
            holder.itemView.setOnClickListener { onSelect(item) }
            holder.fav.setOnClickListener { onToggleFav(item) }
            holder.delete.setOnClickListener { onDelete(item) }
        }

        companion object {
            private val LOC_DIFF = object : DiffUtil.ItemCallback<LocationHistoryEntity>() {
                override fun areItemsTheSame(a: LocationHistoryEntity, b: LocationHistoryEntity) = a.id == b.id
                override fun areContentsTheSame(a: LocationHistoryEntity, b: LocationHistoryEntity) = a == b
            }
        }
    }

    private class RouteAdapter(
        private val onSelect: (RouteEntity) -> Unit,
        private val onToggleFav: (RouteEntity) -> Unit,
        private val onDelete: (RouteEntity) -> Unit
    ) : ListAdapter<RouteEntity, RecordVH>(ROUTE_DIFF) {

        private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecordVH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_location_record, parent, false)
            return RecordVH(v)
        }

        override fun onBindViewHolder(holder: RecordVH, position: Int) {
            val item = getItem(position)
            holder.title.text = item.name
            holder.subtitle.text = String.format(
                Locale.US,
                "%d 个节点 · %.0f m · 约 %d 秒",
                item.pointCount,
                item.distance,
                item.duration
            )
            holder.meta.text = fmt.format(Date(item.timestamp))
            holder.fav.setImageResource(
                if (item.isFavorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border
            )
            holder.itemView.setOnClickListener { onSelect(item) }
            holder.fav.setOnClickListener { onToggleFav(item) }
            holder.delete.setOnClickListener { onDelete(item) }
        }

        companion object {
            private val ROUTE_DIFF = object : DiffUtil.ItemCallback<RouteEntity>() {
                override fun areItemsTheSame(a: RouteEntity, b: RouteEntity) = a.id == b.id
                override fun areContentsTheSame(a: RouteEntity, b: RouteEntity) = a == b
            }
        }
    }

    private class RecordVH(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.tv_item_title)
        val subtitle: TextView = v.findViewById(R.id.tv_item_subtitle)
        val meta: TextView = v.findViewById(R.id.tv_item_meta)
        val fav: ImageButton = v.findViewById(R.id.btn_item_fav)
        val delete: ImageButton = v.findViewById(R.id.btn_item_delete)
    }
}
