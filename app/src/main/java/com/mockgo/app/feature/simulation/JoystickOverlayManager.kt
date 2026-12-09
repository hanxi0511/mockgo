package com.mockgo.app.feature.simulation

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.mockgo.app.R
import com.mockgo.app.core.model.JoystickStyle
import com.mockgo.app.core.model.SimulationConfig
import com.mockgo.app.core.model.SimulationMode
import com.mockgo.app.core.model.SimulationState
import java.util.Locale

class JoystickOverlayManager(
    private val context: Context,
    private val onVectorChanged: (Float, Float) -> Unit,
    private val onCycleSpeedMode: () -> Unit,
    private val onTogglePause: () -> Unit,
    private val onStopSimulation: () -> Unit,
    private val onHideJoystick: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var tvCoords: TextView? = null
    private var btnSpeedMode: Button? = null
    private var btnPause: ImageButton? = null
    private var circularJoystick: CircularJoystickView? = null
    private var dpadContainer: View? = null
    private var lastJoystickPx: Int = -1
    private var lastSpeedLabel: String = ""
    private var lastIsCircleStyle: Boolean? = null

    fun isShowing(): Boolean = rootView != null

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    fun show(config: SimulationConfig) {
        if (rootView != null) {
            updateConfig(config)
            return
        }

        val themedContext = ContextThemeWrapper(context, R.style.Theme_MockGo)
        val view = LayoutInflater.from(themedContext).inflate(R.layout.overlay_joystick, null)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 260
        }

        val dragHandle = view.findViewById<View>(R.id.overlay_drag_handle)
        tvCoords = view.findViewById(R.id.tv_overlay_coords)
        btnSpeedMode = view.findViewById(R.id.btn_overlay_speed)
        btnPause = view.findViewById(R.id.btn_overlay_pause)
        val btnHide = view.findViewById<ImageButton>(R.id.btn_overlay_hide)
        val btnStop = view.findViewById<ImageButton>(R.id.btn_overlay_stop)
        circularJoystick = view.findViewById(R.id.circular_joystick)
        dpadContainer = view.findViewById(R.id.dpad_container)

        circularJoystick?.onVectorChanged = onVectorChanged

        bindDpadButton(view.findViewById(R.id.btn_dir_n), 0f)
        bindDpadButton(view.findViewById(R.id.btn_dir_e), 90f)
        bindDpadButton(view.findViewById(R.id.btn_dir_s), 180f)
        bindDpadButton(view.findViewById(R.id.btn_dir_w), 270f)

        btnSpeedMode?.setOnClickListener { onCycleSpeedMode() }
        btnPause?.setOnClickListener { onTogglePause() }
        btnHide.setOnClickListener { onHideJoystick() }
        btnStop.setOnClickListener { onStopSimulation() }

        var initialX = 0
        var initialY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        dragHandle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchStartX).toInt()
                    params.y = initialY + (event.rawY - touchStartY).toInt()
                    runCatching { windowManager.updateViewLayout(view, params) }
                    true
                }
                else -> false
            }
        }

        runCatching {
            windowManager.addView(view, params)
            rootView = view
            layoutParams = params
            updateConfig(config)
        }.onFailure {
            rootView = null
            layoutParams = null
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bindDpadButton(btn: View, bearingDeg: Float) {
        btn.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    onVectorChanged(bearingDeg, 1f)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    onVectorChanged(bearingDeg, 0f)
                    true
                }
                else -> false
            }
        }
    }

    fun updateConfig(config: SimulationConfig) {
        val speedText = String.format(
            Locale.US,
            "%s %.1fm/s",
            config.speedMode.label,
            config.currentSpeedMetersPerSec()
        )
        if (speedText != lastSpeedLabel) {
            lastSpeedLabel = speedText
            btnSpeedMode?.text = speedText
        }
        val isCircle = config.joystickStyle == JoystickStyle.CIRCLE
        if (lastIsCircleStyle != isCircle) {
            lastIsCircleStyle = isCircle
            circularJoystick?.visibility = if (isCircle) View.VISIBLE else View.GONE
            dpadContainer?.visibility = if (isCircle) View.GONE else View.VISIBLE
        }

        val density = context.resources.displayMetrics.density
        val px = (config.joystickSizeDp * density).toInt()
        if (px != lastJoystickPx) {
            lastJoystickPx = px
            circularJoystick?.layoutParams = (circularJoystick?.layoutParams as? LinearLayout.LayoutParams)?.apply {
                width = px
                height = px
            }
        }
    }

    fun updateState(state: SimulationState, config: SimulationConfig) {
        val pt = state.currentPoint
        if (pt != null) {
            tvCoords?.text = String.format(Locale.US, "%.5f, %.5f", pt.latitude, pt.longitude)
        }
        val showPause = state.mode == SimulationMode.ROUTE
        btnPause?.visibility = if (showPause) View.VISIBLE else View.GONE
        btnPause?.setImageResource(
            if (state.isPaused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause
        )
        updateConfig(config)
    }

    fun hide() {
        rootView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        rootView = null
        layoutParams = null
        tvCoords = null
        btnSpeedMode = null
        btnPause = null
        circularJoystick = null
        dpadContainer = null
        lastJoystickPx = -1
        lastSpeedLabel = ""
        lastIsCircleStyle = null
    }
}
