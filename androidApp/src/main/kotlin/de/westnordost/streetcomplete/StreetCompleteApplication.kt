package de.westnordost.streetcomplete

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import de.westnordost.streetcomplete.data.CacheTrimmer
import de.westnordost.streetcomplete.util.error_reporting.CrashReportsUncaughtExceptionHandler
import org.koin.android.ext.android.get
import org.koin.android.ext.android.inject
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.startKoin

class StreetCompleteApplication : Application(), de.westnordost.streetcomplete.aviv.workspace.KoinRestartable {

    private val crashReportsUncaughtExceptionHandler: CrashReportsUncaughtExceptionHandler by inject()
    // AVIV: get() instead of `by inject()`, because Koin is restarted when another workspace is opened
    private val cacheTrimmer: CacheTrimmer get() = get()
    private val applicationInitializer: ApplicationInitializer get() = get()
    private val appLocaleUpdater: AppLocaleUpdater by inject()

    override fun onCreate() {
        super.onCreate()

        // AVIV: delete the old app's data on the first start after the update (before Koin opens anything)
        de.westnordost.streetcomplete.aviv.AvivCleanStart.runIfNeeded(this)

        startAppKoin()

        // AVIV: Crashlytics collects crashes instead of upstream's "StreetComplete crashed" dialog (F13)
        if (!de.westnordost.streetcomplete.aviv.AvivFeatures.hideUpstreamFeatures) {
            crashReportsUncaughtExceptionHandler.install()
        }

        applicationInitializer.initialize()
    }

    private fun startAppKoin() {
        startKoin {
            androidContext(this@StreetCompleteApplication)
            workManagerFactory()
            modules(androidModule, commonModule)
        }
    }

    /** AVIV: in-process restart when another workspace is opened, see `InProcessAppRestart`.
     *  (The crash handler stays installed: it only writes a file.) */
    override fun restartKoin() {
        // the DatabaseLogger writes to the database that is closed by stopKoin()
        de.westnordost.streetcomplete.util.logs.Log.instances.clear()
        org.koin.core.context.stopKoin()
        startAppKoin()
        applicationInitializer.initialize()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // the system resets the default locales to the new configuration
        appLocaleUpdater.update()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        when (level) {
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE,
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                // very low on memory -> drop caches
                cacheTrimmer.clearCaches()
            }
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,
            ComponentCallbacks2.TRIM_MEMORY_MODERATE,
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                // memory needed, but not critical -> trim only
                cacheTrimmer.trimCaches()
            }
        }
    }
}
