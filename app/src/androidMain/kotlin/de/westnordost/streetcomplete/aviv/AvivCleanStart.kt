package de.westnordost.streetcomplete.aviv

import android.content.Context
import android.util.Log
import java.io.File
import java.security.KeyStore

/** Clean start (F19): the first time the new app runs after it replaced the old app (same
 *  application id, so it inherits the old app's data), delete the old app's data. Decided: users
 *  log in again and data is downloaded anew. The old app's last release must have uploaded
 *  everything before (that's a requirement on the old app, not checked here).
 *
 *  Must run before anything opens a database or reads the preferences, i.e. before Koin starts.
 *  Deleted (the old app's storage, as found in its code and on a device):
 *  - databases `aviv.db`, `aviv_v2.db` (schema version 30; upstream can't open it)
 *  - the default preferences file: upstream uses the same file name, and would otherwise read the
 *    old app's values as its own
 *  - `secure_prefs` and its Keystore key (saved TDEI credentials, F3 brings its own storage)
 *  - `files/custom_icons`, the whole cache directory, the old WorkManager job database
 *  Firebase's own files (installation id, Crashlytics, …) are kept on purpose: the new app will use
 *  the same Firebase project (F13).
 *
 *  On a fresh install there is nothing to delete. Runs once per [CLEAN_START_VERSION]. */
object AvivCleanStart {

    fun runIfNeeded(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getInt(KEY_DONE_VERSION, 0) >= CLEAN_START_VERSION) return
        try {
            deleteOldAppData(context)
        } catch (e: Exception) {
            // never block the app start: worst case, some old files stay around
            Log.w(TAG, "Clean start failed", e)
        }
        prefs.edit().putInt(KEY_DONE_VERSION, CLEAN_START_VERSION).commit()
    }

    private fun deleteOldAppData(context: Context) {
        val deleted = mutableListOf<String>()

        for (name in listOf("aviv.db", "aviv_v2.db")) {
            if (context.deleteDatabase(name)) deleted += name
        }

        for (name in listOf(context.packageName + "_preferences", "secure_prefs")) {
            if (File(context.dataDir, "shared_prefs/$name.xml").exists()) {
                context.deleteSharedPreferences(name)
                deleted += "$name.xml"
            }
        }

        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias("my_app_secure_key")) {
            keyStore.deleteEntry("my_app_secure_key")
            deleted += "keystore:my_app_secure_key"
        }

        File(context.filesDir, "custom_icons").let {
            if (it.exists() && it.deleteRecursively()) deleted += "files/custom_icons"
        }

        context.cacheDir.listFiles()?.forEach {
            if (it.deleteRecursively()) deleted += "cache/${it.name}"
        }

        // WorkManager isn't started yet (that happens with Koin); its old jobs refer to the old
        // app's worker classes
        context.noBackupFilesDir.listFiles { f -> f.name.startsWith("androidx.work.workdb") }
            ?.forEach { if (it.delete()) deleted += "no_backup/${it.name}" }

        Log.i(TAG, if (deleted.isEmpty()) "Nothing of the old app found" else "Deleted: $deleted")
    }

    private const val TAG = "AvivCleanStart"
    private const val PREFS_NAME = "aviv_app"
    private const val KEY_DONE_VERSION = "clean_start_done_version"
    /** Increase to run the clean start once more on all installs */
    private const val CLEAN_START_VERSION = 1
}
