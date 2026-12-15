package de.westnordost.streetcomplete.aviv.update

import de.westnordost.streetcomplete.BuildConfig
import de.westnordost.streetcomplete.aviv.workspace.Environment
import org.koin.core.scope.Scope

/** Desktop is only a development target: not in the config, so never an update */
actual val appUpdatePlatformKey: String = "desktop"

actual fun Scope.installedAppVersion(): String = BuildConfig.VERSION_NAME

actual fun appUpdateUrl(environment: Environment): String = environment.firebaseUpdateUrl
