package de.westnordost.streetcomplete.aviv.workspace

import android.content.Context
import android.content.Intent
import com.russhwolf.settings.Settings
import com.russhwolf.settings.SharedPreferencesSettings
import org.koin.android.ext.koin.androidContext
import org.koin.core.scope.Scope

/** Own preferences file, committed synchronously: upstream's settings use apply(), whose write
 *  could be lost when the process is ended right after (see [createAppRestarter]). */
actual fun Scope.createAvivSettings(): Settings =
    SharedPreferencesSettings(
        androidContext().getSharedPreferences("aviv_settings", Context.MODE_PRIVATE),
        commit = true
    )

/** Starts the launcher activity in a new task and ends this process, so the app starts fresh. */
actual fun Scope.createAppRestarter(): AppRestarter {
    val context = androidContext()
    return AppRestarter {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        Runtime.getRuntime().exit(0)
    }
}

actual fun Scope.avivFilesDir(): kotlinx.io.files.Path =
    kotlinx.io.files.Path(androidContext().filesDir.path, "aviv")
