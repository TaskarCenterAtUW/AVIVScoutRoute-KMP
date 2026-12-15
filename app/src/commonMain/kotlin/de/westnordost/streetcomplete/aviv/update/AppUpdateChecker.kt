package de.westnordost.streetcomplete.aviv.update

import de.westnordost.streetcomplete.aviv.workspace.APP_UPDATE_VERSION_CHECKER_URL
import de.westnordost.streetcomplete.aviv.workspace.Environment
import de.westnordost.streetcomplete.util.logs.Log
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.koin.core.scope.Scope

/** Fetches the force update config (see [AppVersions]) for this platform. */
class AppUpdateChecker(
    private val httpClient: HttpClient,
    private val platformKey: String = appUpdatePlatformKey,
    private val url: String = APP_UPDATE_VERSION_CHECKER_URL,
) {
    private val _versions = MutableStateFlow<Map<Environment, AppVersions>?>(null)
    /** null until fetched once. The last fetched values stay if a later fetch fails. */
    val versions: StateFlow<Map<Environment, AppVersions>?> = _versions.asStateFlow()

    /** Fetches the config. Like GoInfoGame-iOS, a failure (offline, invalid file) is only logged:
     *  the app can be used as long as the config can't be read. */
    suspend fun check() {
        try {
            val response = httpClient.get(url)
            if (!response.status.isSuccess()) {
                Log.w(TAG, "Checking for an app update failed: HTTP ${response.status.value}")
                return
            }
            _versions.value = parseAppUpdateConfig(response.bodyAsText(), platformKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Checking for an app update failed: ${e.message}", e)
        }
    }

    private companion object {
        const val TAG = "AppUpdateChecker"
    }
}

/** The key of this platform in the config: "android" or "ios" */
expect val appUpdatePlatformKey: String

/** The version of the installed app, which the store knows it by: Android's versionName
 *  (`aviv.versionName` in gradle.properties), iOS' CFBundleShortVersionString (MARKETING_VERSION in
 *  iosApp/Configuration/Config.xcconfig). Compared with the config's versions. */
expect fun Scope.installedAppVersion(): String

/** Where "Update" leads to for [environment] */
expect fun appUpdateUrl(environment: Environment): String
