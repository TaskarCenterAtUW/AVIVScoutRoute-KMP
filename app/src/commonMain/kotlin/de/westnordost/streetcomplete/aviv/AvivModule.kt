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
import de.westnordost.streetcomplete.aviv.update.installedAppVersion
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
import de.westnordost.streetcomplete.data.upload.UploadProgressSource
import kotlinx.io.files.Path
import de.westnordost.streetcomplete.aviv.telemetry.AvivTelemetry
import de.westnordost.streetcomplete.aviv.telemetry.TelemetryUserUpdater
import org.koin.core.qualifier.named
import org.koin.dsl.module
import org.koin.dsl.onClose

/** Koin module of everything AVIV ScoutRoute adds; included from upstream's commonModule. */
val avivModule = module {
    single {
        // next to the platform's avatars cache directory, so no platform module needs changes
        val avatarsDir = get<Path>(named("AvatarsCacheDirectory"))
        CustomIconCache(get(), get(), Path(avatarsDir.parent ?: avatarsDir, "aviv_custom_icons"))
    }

    // workspaces: one database per workspace and user, see CurrentWorkspaceStore.databaseName
    single<com.russhwolf.settings.Settings>(named("avivSettings")) { createAvivSettings() }
    single {
        CurrentWorkspaceStore(get(named("avivSettings"))).also { it.onStart(get<TdeiSessionStore>().session) }
    }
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

    // telemetry (F13): created with Koin, i.e. also again after a workspace switch restarts it
    single(createdAtStart = true) {
        TelemetryUserUpdater(get()) { AvivTelemetry.instance }.also { it.start() }
    } onClose { it?.stop() }
    viewModel { BiometricSwitchViewModel(get(), get()) }

    // force update: a public file, so the client without the TDEI token
    single { de.westnordost.streetcomplete.aviv.update.AppUpdateChecker(get(named("tdeiAuthClient"))) }

    // workspaces API (uses the shared HttpClient, which adds the TDEI token)
    single { WorkspacesApi(get()) }
    single { WorkspaceDetailsStore(get(), Path(avivFilesDir(), "workspaces")) }

    // photos taken for long-form quests, until they are uploaded with their edit; one folder per
    // workspace and user (the edits are in its own database). The shared folder of before is "photos".
    single(named("avivPhotosDir")) {
        Path(avivFilesDir(), "photos", get<CurrentWorkspaceStore>().photosFolderName)
    }
    single {
        // the "Simulate Panoramax unreachable" switch is hidden in the profile for now: never
        // simulate, also if a tester left it on. To use it again, show the switch and pass
        // { preferences.isSimulatingPanoramaxUnreachable }
        PanoramaxApiClient(get(), get()) { false }
    }
    single { PendingPhotoUploader(get(), get(), get(), get(named("avivPhotosDir")), Path(avivFilesDir(), "photos")) }
    // photos that cannot be uploaded don't stop the other edits; the user is asked after 3 tries
    factory { de.westnordost.streetcomplete.aviv.photos.PhotoUploadFailuresDao(get()) }
    single { de.westnordost.streetcomplete.aviv.photos.PhotoUploadQueueImpl(get()) }
    single { de.westnordost.streetcomplete.aviv.photos.StuckPhotoUploadsController(get(), get(), get()) }

    // F6: tag conflicts held for the user (or the app's values win: the workspace's
    // "overrideConflicts"), notices about dropped edits
    factory { de.westnordost.streetcomplete.aviv.conflicts.PendingTagConflictsDao(get(), get()) }
    single {
        val workspaceStore = get<CurrentWorkspaceStore>()
        val detailsStore = get<WorkspaceDetailsStore>()
        de.westnordost.streetcomplete.aviv.conflicts.PendingTagConflictsController(get(), get(), get()) {
            workspaceStore.current?.let { detailsStore.get(it) }?.overrideConflicts == true
        }
    }
    factory { de.westnordost.streetcomplete.aviv.conflicts.DiscardedEditNoticesDao(get(), get()) }
    single { de.westnordost.streetcomplete.aviv.conflicts.DiscardedEditNoticesController(get()) }
    single { de.westnordost.streetcomplete.aviv.conflicts.ConflictReviewRequests() }

    // the quest's element is fetched before its form opens
    single { de.westnordost.streetcomplete.aviv.quests.QuestFreshCheck(get(), get()) }
    // multi-select: one answer for several quests of the same type (old app)
    single {
        val visibleQuests = get<de.westnordost.streetcomplete.data.quest.VisibleQuestsSource>()
        val surveyChecker = get<de.westnordost.streetcomplete.data.location.SurveyChecker>()
        de.westnordost.streetcomplete.aviv.multiselect.MultiSelectController(
            visibleQuests::get, get(), get(), surveyChecker::checkIsSurvey
        )
    }
    factory { de.westnordost.streetcomplete.aviv.quests.LongFormChangeRefresh(get(), get()) }

    // "Add new feature" from the long-press menu (F11)
    single { de.westnordost.streetcomplete.aviv.createfeature.FeaturePresetsSource(get(), get()) }

    // imagery shown on the map instead of the default map (F8)
    single { de.westnordost.streetcomplete.aviv.imagery.SelectedImageryController() }

    // app shell: login, workspace list
    single(named("avivDebuggable")) { isDebuggableBuild() }
    single { AvivShellNavigator(get()) }
    viewModel {
        val uploadProgress = get<UploadProgressSource>()
        AvivShellViewModel(
            get(), get(), get(), get(), get(), get(), get(),
            appUpdateChecker = get(),
            currentVersion = installedAppVersion(),
            isUploadInProgress = { uploadProgress.isUploadInProgress },
        )
    }
}
