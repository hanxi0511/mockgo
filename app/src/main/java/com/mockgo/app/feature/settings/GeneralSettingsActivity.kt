package com.mockgo.app.feature.settings

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.mockgo.app.MockGoApp
import com.mockgo.app.R
import com.mockgo.app.core.model.CoordSystem
import com.mockgo.app.core.model.MapLayerType
import com.mockgo.app.core.simulation.SimulationController
import com.mockgo.app.databinding.ActivityGeneralSettingsBinding
import kotlinx.coroutines.launch

class GeneralSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGeneralSettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityGeneralSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setTitle(R.string.title_general_settings)
        binding.toolbar.setNavigationIcon(R.drawable.ic_back)
        binding.toolbar.setNavigationOnClickListener { finish() }

        val app = application as MockGoApp
        val cfg = app.preferencesRepository.currentConfig()

        binding.rgMapLayer.check(
            when (cfg.mapLayerType) {
                MapLayerType.TOPO -> R.id.rb_layer_topo
                MapLayerType.SATELLITE -> R.id.rb_layer_satellite
                MapLayerType.STANDARD -> R.id.rb_layer_standard
            }
        )
        binding.etAmapAndroidKey.setText(cfg.amapAndroidKey)
        binding.etAmapWebKey.setText(cfg.amapWebKey)
        binding.rgCoordSys.check(
            when (cfg.displayCoordSystem) {
                CoordSystem.GCJ02 -> R.id.rb_coord_gcj02
                CoordSystem.BD09 -> R.id.rb_coord_bd09
                CoordSystem.WGS84 -> R.id.rb_coord_wgs84
            }
        )
        binding.switchSaveHistory.isChecked = cfg.saveHistory

        binding.btnSaveGeneral.setOnClickListener {
            val layer = when (binding.rgMapLayer.checkedRadioButtonId) {
                R.id.rb_layer_topo -> MapLayerType.TOPO
                R.id.rb_layer_satellite -> MapLayerType.SATELLITE
                else -> MapLayerType.STANDARD
            }
            val coord = when (binding.rgCoordSys.checkedRadioButtonId) {
                R.id.rb_coord_gcj02 -> CoordSystem.GCJ02
                R.id.rb_coord_bd09 -> CoordSystem.BD09
                else -> CoordSystem.WGS84
            }
            val enteredAndroidKey = binding.etAmapAndroidKey.text.toString().trim()
            app.preferencesRepository.update { old ->
                old.copy(
                    mapLayerType = layer,
                    amapWebKey = binding.etAmapWebKey.text.toString().trim(),
                    amapAndroidKey = enteredAndroidKey,
                    amapPrivacyAgreed = old.amapPrivacyAgreed || enteredAndroidKey.isNotEmpty(),
                    displayCoordSystem = coord,
                    saveHistory = binding.switchSaveHistory.isChecked
                )
            }
            SimulationController.updateConfig(app.preferencesRepository.currentConfig())
            Toast.makeText(this, "通用设置已保存", Toast.LENGTH_SHORT).show()
            finish()
        }

        binding.btnClearNonFav.setOnClickListener {
            lifecycleScope.launch {
                app.locationRepository.clearNonFavorites()
                Toast.makeText(this@GeneralSettingsActivity, "已清除非收藏位置历史", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnClearSearchHistory.setOnClickListener {
            lifecycleScope.launch {
                app.locationRepository.clearSearchHistory()
                Toast.makeText(this@GeneralSettingsActivity, "搜索历史已清除", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
