package de.westnordost.streetcomplete.aviv.workspace

import com.russhwolf.settings.ObservableSettings
import com.russhwolf.settings.Settings
import org.koin.core.scope.Scope
import kotlin.system.exitProcess

/** NSUserDefaults / java.util.prefs keep the value in memory for the running process and persist
 *  it themselves, so upstream's settings are fine here. */
actual fun Scope.createCurrentWorkspaceSettings(): Settings = get<ObservableSettings>()

/** TODO PHASE 6 (iOS): an iOS app can't restart itself. Reload the Koin modules and rebuild the
 *  root UI instead (and make sure no global state keeps the old database). Desktop is only a
 *  development target: it just quits, start it again. */
actual fun Scope.createAppRestarter(): AppRestarter = AppRestarter { exitProcess(0) }
