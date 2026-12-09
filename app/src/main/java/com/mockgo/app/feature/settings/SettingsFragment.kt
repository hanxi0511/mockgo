package com.mockgo.app.feature.settings

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.mockgo.app.MockGoApp
import com.mockgo.app.databinding.FragmentSettingsBinding
import java.util.Locale

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.rowMovementSettings.setOnClickListener {
            startActivity(Intent(requireContext(), MovementSettingsActivity::class.java))
        }
        binding.rowGeneralSettings.setOnClickListener {
            startActivity(Intent(requireContext(), GeneralSettingsActivity::class.java))
        }
        binding.rowPermissions.setOnClickListener {
            startActivity(Intent(requireContext(), PermissionsActivity::class.java))
        }
        binding.rowAbout.setOnClickListener {
            startActivity(Intent(requireContext(), AboutActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshSummary()
    }

    private fun refreshSummary() {
        val ctx = requireContext()
        val mockOk = PermissionHelper.isMockLocationAllowed(ctx)
        val overlayOk = PermissionHelper.hasOverlayPermission(ctx)
        val locOk = PermissionHelper.hasFineLocation(ctx)
        binding.tvSettingsEnvStatus.text = String.format(
            "模拟位置权限：%s | 悬浮窗：%s | 定位：%s",
            if (mockOk) "已授权" else "未设置",
            if (overlayOk) "已授权" else "未授权",
            if (locOk) "已授权" else "未授权"
        )

        val cfg = (requireActivity().application as MockGoApp).preferencesRepository.currentConfig()
        binding.tvSettingsConfigSummary.text = String.format(
            Locale.US,
            "速度模式：%s (%.1f m/s) · 间隔：%d ms · 坐标系：%s",
            cfg.speedMode.label,
            cfg.currentSpeedMetersPerSec(),
            cfg.updateIntervalMs,
            cfg.displayCoordSystem.name
        )
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
