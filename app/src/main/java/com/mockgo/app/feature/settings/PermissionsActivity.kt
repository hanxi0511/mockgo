package com.mockgo.app.feature.settings

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.mockgo.app.R
import com.mockgo.app.databinding.ActivityPermissionsBinding

class PermissionsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPermissionsBinding

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPermissionsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setTitle(R.string.title_permissions)
        binding.toolbar.setNavigationIcon(R.drawable.ic_back)
        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.btnReqLocation.setOnClickListener {
            val reqs = mutableListOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                reqs.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            permLauncher.launch(reqs.toTypedArray())
        }

        binding.btnReqOverlay.setOnClickListener {
            startActivity(PermissionHelper.openOverlaySettingsIntent(this))
        }

        binding.btnOpenDevOptions.setOnClickListener {
            runCatching {
                startActivity(PermissionHelper.openDeveloperSettingsIntent())
            }.onFailure {
                startActivity(PermissionHelper.openAppDetailsIntent(this))
            }
        }

        binding.btnOpenLocSettings.setOnClickListener {
            startActivity(PermissionHelper.openLocationSourceSettingsIntent())
        }

        binding.btnIgnoreBattery.setOnClickListener {
            runCatching {
                startActivity(PermissionHelper.openBatteryOptimizationIntent(this))
            }.onFailure {
                startActivity(PermissionHelper.openAppDetailsIntent(this))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun refreshStatus() {
        val status = buildString {
            appendLine("1. 精确位置权限：${tag(PermissionHelper.hasFineLocation(this@PermissionsActivity))}")
            appendLine("2. 后台定位权限：${tag(PermissionHelper.hasBackgroundLocation(this@PermissionsActivity))}")
            appendLine("3. 通知栏权限：${tag(PermissionHelper.hasNotificationPermission(this@PermissionsActivity))}")
            appendLine("4. 悬浮窗权限（摇杆）：${tag(PermissionHelper.hasOverlayPermission(this@PermissionsActivity))}")
            appendLine("5. 系统定位开关：${tag(PermissionHelper.isLocationServiceEnabled(this@PermissionsActivity))}")
            appendLine("6. 模拟位置信息应用：${tag(PermissionHelper.isMockLocationAllowed(this@PermissionsActivity))}")
            append("7. 忽略电池优化（后台保活）：${tag(PermissionHelper.isIgnoringBatteryOptimizations(this@PermissionsActivity))}")
        }
        binding.tvPermSummary.text = status
    }

    private fun tag(ok: Boolean): String = if (ok) "已就绪" else "未开启"
}
