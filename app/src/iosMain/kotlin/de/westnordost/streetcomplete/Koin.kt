package de.westnordost.streetcomplete

import de.westnordost.streetcomplete.data.IosPeriodicCleaner
import de.westnordost.streetcomplete.util.logs.Log
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin

// called from iOSApp.swift
// AVIV: debuggable = Swift's `#if DEBUG` (shows the environment selector on the login screen)
// AVIV: autoCaptureLauncher = the PointNMap camera, implemented in Swift (PointNMapAutoCaptureLauncher.swift)
fun initKoin(
    debuggable: Boolean = false,
    autoCaptureLauncher: de.westnordost.streetcomplete.aviv.longform.AutoCaptureLauncher? = null,
) {
    de.westnordost.streetcomplete.aviv.shell.iosDebuggableBuild = debuggable
    de.westnordost.streetcomplete.aviv.longform.autoCaptureLauncher = autoCaptureLauncher
    val koin = startAppKoin()
    // AVIV: iOS allows registering a background task only once per launch, so not on restartKoin().
    // The task gets the Cleaner from whichever Koin runs then (see iosModule).
    koin.get<IosPeriodicCleaner>().register()
}

private fun startAppKoin(): org.koin.core.Koin {
    val koinApp = startKoin {
        modules(iosModule, commonModule)
    }
    val koin = koinApp.koin
    koin.get<ApplicationInitializer>().initialize()
    return koin
}

/** AVIV: in-process restart on iOS (opening another workspace), see `InProcessAppRestart` */
internal fun restartKoin() {
    // the DatabaseLogger writes to the database that is closed by stopKoin()
    Log.instances.clear()
    stopKoin()
    startAppKoin()
}
