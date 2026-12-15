package de.westnordost.streetcomplete.aviv.update

import de.westnordost.streetcomplete.BuildConfig
import de.westnordost.streetcomplete.aviv.workspace.Environment
import org.koin.android.ext.koin.androidContext
import org.koin.core.scope.Scope

actual val appUpdatePlatformKey: String = "android"

actual fun Scope.installedAppVersion(): String {
    val context = androidContext()
    return context.packageManager.getPackageInfo(context.packageName, 0).versionName
        ?: BuildConfig.VERSION_NAME
}

/** Not on the Play Store yet: Firebase App Distribution, like the old app */
actual fun appUpdateUrl(environment: Environment): String = environment.firebaseUpdateUrl
