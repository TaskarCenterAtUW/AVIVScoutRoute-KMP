package de.westnordost.streetcomplete.aviv.update

import de.westnordost.streetcomplete.aviv.workspace.Environment
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** Force update (like GoInfoGame-iOS' ForceUpdateManager). A public JSON file lists, per platform
 *  ("android", "ios") and per environment ("dev", "stage", "prod"), the lowest version the app may
 *  still be used with and the newest one:
 *
 *  ```
 *  { "android": { "prod": { "min_required_version": "2.0.0", "latest_version": "2.1.0" }, … }, "ios": { … } }
 *  ```
 *  Compared with the version of the installed app, see [installedAppVersion]. */
@Serializable
data class AppVersions(
    @SerialName("min_required_version") val minRequiredVersion: String,
    @SerialName("latest_version") val latestVersion: String,
)

enum class AppUpdate {
    None,
    /** A newer version is available: the user may update or go on ("soft update") */
    Optional,
    /** This version may not be used any more: the user has to update ("force update") */
    Required,
}

private val json = Json { ignoreUnknownKeys = true }

/** The versions for [platformKey] by environment, from the config file [text]. An environment
 *  missing in the file (or the whole platform) means: no update. Throws on invalid JSON. */
fun parseAppUpdateConfig(text: String, platformKey: String): Map<Environment, AppVersions> {
    val platform = json.parseToJsonElement(text).jsonObject[platformKey]?.jsonObject ?: return emptyMap()
    return Environment.entries.mapNotNull { environment ->
        platform[environment.configKey]?.let { environment to json.decodeFromJsonElement(AppVersions.serializer(), it) }
    }.toMap()
}

private val Environment.configKey: String get() = name.lowercase()

/** Whether [currentVersion] has to / may be updated according to [versions] */
fun appUpdateFor(currentVersion: String, versions: AppVersions?): AppUpdate = when {
    versions == null -> AppUpdate.None
    compareVersions(currentVersion, versions.minRequiredVersion) < 0 -> AppUpdate.Required
    compareVersions(currentVersion, versions.latestVersion) < 0 -> AppUpdate.Optional
    else -> AppUpdate.None
}

/** Compares version names like "2.0.10" number by number (so 2.0.10 > 2.0.9). A missing number is 0
 *  (2.0 == 2.0.0); anything after a number's digits is ignored (2.1-beta == 2.1). */
fun compareVersions(a: String, b: String): Int {
    val aParts = a.versionNumbers()
    val bParts = b.versionNumbers()
    for (i in 0 until maxOf(aParts.size, bParts.size)) {
        val result = aParts.getOrElse(i) { 0 }.compareTo(bParts.getOrElse(i) { 0 })
        if (result != 0) return result
    }
    return 0
}

private fun String.versionNumbers(): List<Int> =
    trim().split('.').map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
