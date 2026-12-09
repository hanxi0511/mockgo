package com.mockgo.app.core.simulation

import com.mockgo.app.core.model.RouteWaypoint
import com.mockgo.app.core.model.SimulationConfig
import com.mockgo.app.core.model.SimulationState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide simulation state bridge connecting UI fragments, SimulationService, and JoystickOverlay.
 */
object SimulationController {

    private val engine = SimulationEngine()
    private val lock = Any()

    private val _state = MutableStateFlow(SimulationState())
    val state: StateFlow<SimulationState> = _state.asStateFlow()

    fun updateConfig(config: SimulationConfig) {
        synchronized(lock) {
            engine.updateConfig(config)
            _state.value = engine.snapshot(_state.value.lastError)
        }
    }

    fun startPoint(lat: Double, lng: Double, altitude: Double? = null, bearing: Float? = null) {
        synchronized(lock) {
            _state.value = engine.startPoint(lat, lng, altitude, bearing)
        }
    }

    fun startRoute(name: String, waypoints: List<RouteWaypoint>) {
        synchronized(lock) {
            _state.value = engine.startRoute(name, waypoints)
        }
    }

    fun pauseRoute() {
        synchronized(lock) {
            engine.pauseRoute()
            _state.value = engine.snapshot()
        }
    }

    fun resumeRoute() {
        synchronized(lock) {
            engine.resumeRoute()
            _state.value = engine.snapshot()
        }
    }

    fun setJoystickVisible(visible: Boolean) {
        synchronized(lock) {
            engine.setJoystickVisible(visible)
            _state.value = engine.snapshot(_state.value.lastError)
        }
    }

    fun setJoystickVector(angleDeg: Float, strength: Float) {
        synchronized(lock) {
            engine.setJoystickVector(angleDeg, strength)
        }
    }

    fun step(deltaMs: Long): SimulationState {
        synchronized(lock) {
            val next = engine.step(deltaMs)
            _state.value = next
            return next
        }
    }

    fun setError(message: String?) {
        synchronized(lock) {
            _state.value = engine.snapshot(message)
        }
    }

    fun stop() {
        synchronized(lock) {
            _state.value = engine.stop()
        }
    }
}
