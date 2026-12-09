package com.mockgo.app.feature.settings

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.mockgo.app.MockGoApp
import com.mockgo.app.R
import com.mockgo.app.core.model.JoystickStyle
import com.mockgo.app.core.model.SimulationConfig
import com.mockgo.app.core.model.SpeedMode
import com.mockgo.app.core.simulation.SimulationController
import com.mockgo.app.databinding.ActivityMovementSettingsBinding

class MovementSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMovementSettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMovementSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setTitle(R.string.title_movement_settings)
        binding.toolbar.setNavigationIcon(R.drawable.ic_back)
        binding.toolbar.setNavigationOnClickListener { finish() }

        val repo = (application as MockGoApp).preferencesRepository
        bindConfig(repo.currentConfig())

        binding.btnSaveMovement.setOnClickListener {
            val minSat = binding.etMinSatellites.text.toString().toIntOrNull() ?: 8
            val maxSat = binding.etMaxSatellites.text.toString().toIntOrNull() ?: 16
            if (maxSat < minSat) {
                Toast.makeText(this, "最大卫星数不能小于最小卫星数", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val selectedMode = when (binding.rgSpeedMode.checkedRadioButtonId) {
                R.id.rb_run -> SpeedMode.RUN
                R.id.rb_bike -> SpeedMode.BIKE
                R.id.rb_drive -> SpeedMode.DRIVE
                else -> SpeedMode.WALK
            }
            val joyStyle = if (binding.rgJoystickStyle.checkedRadioButtonId == R.id.rb_joystick_dpad) {
                JoystickStyle.DPAD
            } else {
                JoystickStyle.CIRCLE
            }

            repo.update { old ->
                old.copy(
                    speedMode = selectedMode,
                    walkSpeed = binding.etWalkSpeed.text.toString().toFloatOrNull() ?: old.walkSpeed,
                    runSpeed = binding.etRunSpeed.text.toString().toFloatOrNull() ?: old.runSpeed,
                    bikeSpeed = binding.etBikeSpeed.text.toString().toFloatOrNull() ?: old.bikeSpeed,
                    driveSpeed = binding.etDriveSpeed.text.toString().toFloatOrNull() ?: old.driveSpeed,
                    updateIntervalMs = binding.etUpdateInterval.text.toString().toLongOrNull() ?: old.updateIntervalMs,
                    defaultAltitude = binding.etDefaultAlt.text.toString().toDoubleOrNull() ?: old.defaultAltitude,
                    defaultBearing = binding.etDefaultBearing.text.toString().toFloatOrNull() ?: old.defaultBearing,
                    gpsAccuracyBase = binding.etGpsAccuracy.text.toString().toFloatOrNull() ?: old.gpsAccuracyBase,
                    gpsVerticalAccuracy = binding.etVerticalAccuracy.text.toString().toFloatOrNull() ?: old.gpsVerticalAccuracy,
                    networkAccuracy = binding.etNetworkAccuracy.text.toString().toFloatOrNull() ?: old.networkAccuracy,
                    jitterMeters = binding.etJitterMeters.text.toString().toFloatOrNull() ?: old.jitterMeters,
                    minSatellites = minSat,
                    maxSatellites = maxSat,
                    joystickStyle = joyStyle,
                    joystickSizeDp = binding.etJoystickSize.text.toString().toIntOrNull() ?: old.joystickSizeDp,
                    loopRoute = binding.switchLoopRoute.isChecked
                )
            }
            SimulationController.updateConfig(repo.currentConfig())
            Toast.makeText(this, "模拟参数已保存", Toast.LENGTH_SHORT).show()
            finish()
        }

        binding.btnResetMovement.setOnClickListener {
            repo.resetDefaults()
            val cfg = repo.currentConfig()
            SimulationController.updateConfig(cfg)
            bindConfig(cfg)
            Toast.makeText(this, "已恢复默认参数", Toast.LENGTH_SHORT).show()
        }
    }

    private fun bindConfig(cfg: SimulationConfig) {
        when (cfg.speedMode) {
            SpeedMode.WALK -> binding.rgSpeedMode.check(R.id.rb_walk)
            SpeedMode.RUN -> binding.rgSpeedMode.check(R.id.rb_run)
            SpeedMode.BIKE -> binding.rgSpeedMode.check(R.id.rb_bike)
            SpeedMode.DRIVE -> binding.rgSpeedMode.check(R.id.rb_drive)
        }
        binding.etWalkSpeed.setText(cfg.walkSpeed.toString())
        binding.etRunSpeed.setText(cfg.runSpeed.toString())
        binding.etBikeSpeed.setText(cfg.bikeSpeed.toString())
        binding.etDriveSpeed.setText(cfg.driveSpeed.toString())
        binding.etUpdateInterval.setText(cfg.updateIntervalMs.toString())
        binding.etDefaultAlt.setText(cfg.defaultAltitude.toString())
        binding.etDefaultBearing.setText(cfg.defaultBearing.toString())
        binding.etGpsAccuracy.setText(cfg.gpsAccuracyBase.toString())
        binding.etVerticalAccuracy.setText(cfg.gpsVerticalAccuracy.toString())
        binding.etNetworkAccuracy.setText(cfg.networkAccuracy.toString())
        binding.etJitterMeters.setText(cfg.jitterMeters.toString())
        binding.etMinSatellites.setText(cfg.minSatellites.toString())
        binding.etMaxSatellites.setText(cfg.maxSatellites.toString())
        binding.rgJoystickStyle.check(
            if (cfg.joystickStyle == JoystickStyle.DPAD) R.id.rb_joystick_dpad else R.id.rb_joystick_circle
        )
        binding.etJoystickSize.setText(cfg.joystickSizeDp.toString())
        binding.switchLoopRoute.isChecked = cfg.loopRoute
    }
}
