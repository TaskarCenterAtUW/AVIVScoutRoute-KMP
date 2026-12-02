package de.westnordost.streetcomplete.aviv.workspace

import android.content.Context
import com.russhwolf.settings.Settings
import com.russhwolf.settings.SharedPreferencesSettings
import org.koin.android.ext.koin.androidContext
import org.koin.core.scope.Scope

/** Own preferences file, committed synchronously: upstream's settings use apply(), whose write
 *  could be lost if the process is ended right after. */
actual fun Scope.createAvivSettings(): Settings =
    SharedPreferencesSettings(
        androidContext().getSharedPreferences("aviv_settings", Context.MODE_PRIVATE),
        commit = true
    )

/** In-process restart, see [InProcessAppRestart] and [RestartableActivityContent] */
actual fun Scope.createAppRestarter(): AppRestarter = AppRestarter { InProcessAppRestart.request() }

actual fun Scope.avivFilesDir(): kotlinx.io.files.Path =
    kotlinx.io.files.Path(androidContext().filesDir.path, "aviv")
