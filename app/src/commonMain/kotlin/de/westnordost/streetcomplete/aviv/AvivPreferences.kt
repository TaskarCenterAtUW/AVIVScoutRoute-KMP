package de.westnordost.streetcomplete.aviv

import com.russhwolf.settings.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Preferences that AVIV ScoutRoute adds, stored in the (synchronously written) AVIV settings. */
class AvivPreferences(private val settings: Settings, debuggableBuild: Boolean = false) {

    private val _lowBandwidthMode = MutableStateFlow(settings.getBoolean(LOW_BANDWIDTH_MODE, false))

    /** Like the old app's "Low Bandwidth Mode": quest images (long-form question and choice
     *  images) are not loaded. */
    val lowBandwidthMode: StateFlow<Boolean> = _lowBandwidthMode.asStateFlow()

    fun setLowBandwidthMode(enabled: Boolean) {
        settings.putBoolean(LOW_BANDWIDTH_MODE, enabled)
        _lowBandwidthMode.value = enabled
    }

    private val _debugMode = MutableStateFlow(settings.getBoolean(DEBUG_MODE, debuggableBuild))

    /** The old app's debug mode (tap the version on the login screen 7 times): environment
     *  selection on the login screen and the debug entries in the profile. Unlike in the old app it
     *  is on by default in debuggable builds. */
    val debugMode: StateFlow<Boolean> = _debugMode.asStateFlow()

    fun setDebugMode(enabled: Boolean) {
        settings.putBoolean(DEBUG_MODE, enabled)
        _debugMode.value = enabled
    }

    private val _simulatePanoramaxUnreachable =
        MutableStateFlow(settings.getBoolean(SIMULATE_PANORAMAX_UNREACHABLE, false))

    /** Debug (profile, debug mode only): photo uploads fail as if Panoramax could not be reached,
     *  to test what happens with answers whose photo can't be uploaded. Stored, so that it lasts
     *  over several syncs and app starts; only in effect while the debug mode is on. */
    val simulatePanoramaxUnreachable: StateFlow<Boolean> = _simulatePanoramaxUnreachable.asStateFlow()

    val isSimulatingPanoramaxUnreachable: Boolean
        get() = _debugMode.value && _simulatePanoramaxUnreachable.value

    fun setSimulatePanoramaxUnreachable(enabled: Boolean) {
        settings.putBoolean(SIMULATE_PANORAMAX_UNREACHABLE, enabled)
        _simulatePanoramaxUnreachable.value = enabled
    }

    private companion object {
        const val LOW_BANDWIDTH_MODE = "aviv.low_bandwidth_mode"
        const val DEBUG_MODE = "aviv.debug_mode"
        const val SIMULATE_PANORAMAX_UNREACHABLE = "aviv.debug.simulate_panoramax_unreachable"
    }
}
