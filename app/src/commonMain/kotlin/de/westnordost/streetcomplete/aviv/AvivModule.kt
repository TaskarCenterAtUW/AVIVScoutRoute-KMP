package de.westnordost.streetcomplete.aviv

import de.westnordost.streetcomplete.ApplicationConstants
import de.westnordost.streetcomplete.aviv.auth.SettingsTdeiSessionStore
import de.westnordost.streetcomplete.aviv.auth.TdeiAuthApi
import de.westnordost.streetcomplete.aviv.auth.TdeiLoginController
import de.westnordost.streetcomplete.aviv.auth.TdeiSessionStore
import de.westnordost.streetcomplete.aviv.auth.biometric.BiometricLogin
import de.westnordost.streetcomplete.aviv.auth.biometric.BiometricSwitchViewModel
import de.westnordost.streetcomplete.aviv.auth.biometric.createBiometricVault
import de.westnordost.streetcomplete.aviv.icons.CustomIconCache
import de.westnordost.streetcomplete.aviv.photos.PanoramaxApiClient
import de.westnordost.streetcomplete.aviv.photos.PendingPhotoUploader
import de.westnordost.streetcomplete.aviv.shell.AvivShellNavigator
import de.westnordost.streetcomplete.aviv.shell.AvivShellViewModel
import de.westnordost.streetcomplete.aviv.shell.isDebuggableBuild
import org.koin.core.module.dsl.viewModel
import io.ktor.client.HttpClient
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.userAgent
import de.westnordost.streetcomplete.aviv.workspace.CurrentWorkspaceStore
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceDetailsStore
import de.westnordost.streetcomplete.aviv.workspace.WorkspacesApi
import de.westnordost.streetcomplete.aviv.workspace.avivFilesDir
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceSwitcher
import de.westnordost.streetcomplete.aviv.workspace.createAppRestarter
import de.westnordost.streetcomplete.aviv.workspace.createAvivSettings
import kotlinx.io.files.Path
import org.koin.core.qualifier.named
import org.koin.dsl.module

/** Koin module of everything AVIV ScoutRoute adds; included from upstream's commonModule. */
val avivModule = module {
    single {
        // next to the platform's avatars cache directory, so no platform module needs changes
        val avatarsDir = get<Path>(named("AvatarsCacheDirectory"))
        CustomIconCache(get(), get(), Path(avatarsDir.parent ?: avatarsDir, "aviv_custom_icons"))
    }

    // workspaces: one database per workspace, see workspaceDatabaseName
    single<com.russhwolf.settings.Settings>(named("avivSettings")) { createAvivSettings() }
    single { CurrentWorkspaceStore(get(named("avivSettings"))) }
    single { AvivPreferences(get(named("avivSettings")), get(named("avivDebuggable"))) }
    single { WorkspaceSwitcher(get(), createAppRestarter()) }

    // TDEI login. The auth API has its own client without installTdeiAuth (a refresh must not
    // trigger another refresh)
    single(named("tdeiAuthClient")) {
        HttpClient { defaultRequest { userAgent(ApplicationConstants.USER_AGENT) } }
    }
    single { TdeiAuthApi(get(named("tdeiAuthClient"))) }
    single<TdeiSessionStore> { SettingsTdeiSessionStore(get(named("avivSettings"))) }
    single { TdeiLoginController(get(), get()) }
    single { BiometricLogin(createBiometricVault(), get(named("avivSettings"))) }
    viewModel { BiometricSwitchViewModel(get(), get()) }

    // workspaces API (uses the shared HttpClient, which adds the TDEI token)
    single { WorkspacesApi(get()) }
    single { WorkspaceDetailsStore(get(), Path(avivFilesDir(), "workspaces")) }

    // photos taken for long-form quests, until they are uploaded with their edit
    single(named("avivPhotosDir")) { Path(avivFilesDir(), "photos") }
    single { PanoramaxApiClient(get(), get()) }
    single { PendingPhotoUploader(get(), get(), get(), get(named("avivPhotosDir"))) }

    // "Add new feature" from the long-press menu (F11)
    single { de.westnordost.streetcomplete.aviv.createfeature.FeaturePresetsSource(get(), get()) }

    // imagery shown on the map instead of the default map (F8)
    single { de.westnordost.streetcomplete.aviv.imagery.SelectedImageryController() }

    // app shell: login, workspace list
    single(named("avivDebuggable")) { isDebuggableBuild() }
    single { AvivShellNavigator(get()) }
    viewModel { AvivShellViewModel(get(), get(), get(), get(), get(), get(), get()) }
}
