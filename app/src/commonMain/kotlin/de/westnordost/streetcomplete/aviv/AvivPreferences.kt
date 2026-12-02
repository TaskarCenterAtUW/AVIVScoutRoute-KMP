package de.westnordost.streetcomplete.aviv

import com.russhwolf.settings.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Preferences that AVIV ScoutRoute adds, stored in the (synchronously written) AVIV settings. */
class AvivPreferences(private val settings: Settings) {

    private val _lowBandwidthMode = MutableStateFlow(settings.getBoolean(LOW_BANDWIDTH_MODE, false))

    /** Like the old app's "Low Bandwidth Mode": quest images (long-form question and choice
     *  images) are not loaded. */
    val lowBandwidthMode: StateFlow<Boolean> = _lowBandwidthMode.asStateFlow()

    fun setLowBandwidthMode(enabled: Boolean) {
        settings.putBoolean(LOW_BANDWIDTH_MODE, enabled)
        _lowBandwidthMode.value = enabled
    }

    private companion object {
        const val LOW_BANDWIDTH_MODE = "aviv.low_bandwidth_mode"
    }
}
