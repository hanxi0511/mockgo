package com.mockgo.app.app

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.mockgo.app.R
import com.mockgo.app.databinding.ActivityMainBinding
import com.mockgo.app.feature.history.HistoryFragment
import com.mockgo.app.feature.map.MapFragment
import com.mockgo.app.feature.route.RouteFragment
import com.mockgo.app.feature.settings.SettingsFragment

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val mapFragment by lazy { MapFragment() }
    private val routeFragment by lazy { RouteFragment() }
    private val historyFragment by lazy { HistoryFragment() }
    private val settingsFragment by lazy { SettingsFragment() }

    private var activeFragment: Fragment? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .add(R.id.nav_host_container, settingsFragment, TAG_SETTINGS).hide(settingsFragment)
                .add(R.id.nav_host_container, historyFragment, TAG_HISTORY).hide(historyFragment)
                .add(R.id.nav_host_container, routeFragment, TAG_ROUTE).hide(routeFragment)
                .add(R.id.nav_host_container, mapFragment, TAG_MAP)
                .commit()
            activeFragment = mapFragment
        } else {
            activeFragment = supportFragmentManager.fragments.firstOrNull { !it.isHidden }
        }

        binding.bottomNavigation.setOnItemSelectedListener { item ->
            val target = when (item.itemId) {
                R.id.menu_map -> mapFragment
                R.id.menu_route -> routeFragment
                R.id.menu_history -> historyFragment
                R.id.menu_settings -> settingsFragment
                else -> return@setOnItemSelectedListener false
            }
            switchTo(target)
            true
        }
    }

    fun openMapAt(latitude: Double, longitude: Double, name: String) {
        binding.bottomNavigation.selectedItemId = R.id.menu_map
        mapFragment.focusLocation(latitude, longitude, name)
    }

    fun openRouteInTab(routeId: Long) {
        binding.bottomNavigation.selectedItemId = R.id.menu_route
        routeFragment.loadSavedRoute(routeId)
    }

    private fun switchTo(target: Fragment) {
        if (target === activeFragment) return
        val tx = supportFragmentManager.beginTransaction()
        activeFragment?.let { tx.hide(it) }
        tx.show(target)
        tx.commit()
        activeFragment = target
    }

    companion object {
        private const val TAG_MAP = "tab_map"
        private const val TAG_ROUTE = "tab_route"
        private const val TAG_HISTORY = "tab_history"
        private const val TAG_SETTINGS = "tab_settings"
    }
}
