package de.westnordost.streetcomplete.aviv.workspace

import com.russhwolf.settings.ObservableSettings
import com.russhwolf.settings.Settings
import org.koin.core.scope.Scope

/** NSUserDefaults / java.util.prefs keep the value in memory for the running process and persist
 *  it themselves, so upstream's settings are fine here. */
actual fun Scope.createAvivSettings(): Settings = get<ObservableSettings>()

// createAppRestarter(): see AppRestarter.desktop.kt / AppRestarter.ios.kt
