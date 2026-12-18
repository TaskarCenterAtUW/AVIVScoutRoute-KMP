package de.westnordost.streetcomplete.aviv.shell

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.westnordost.streetcomplete.BuildConfig
import de.westnordost.streetcomplete.aviv.auth.LoginLink
import de.westnordost.streetcomplete.aviv.auth.TdeiAuthException
import de.westnordost.streetcomplete.aviv.auth.TdeiLoginController
import de.westnordost.streetcomplete.aviv.auth.TdeiSession
import de.westnordost.streetcomplete.aviv.auth.biometric.BiometricKind
import de.westnordost.streetcomplete.aviv.auth.biometric.BiometricLogin
import de.westnordost.streetcomplete.aviv.auth.biometric.BiometricResult
import de.westnordost.streetcomplete.aviv.auth.biometric.SavedLogin
import de.westnordost.streetcomplete.aviv.auth.parseLoginLink
import de.westnordost.streetcomplete.aviv.update.AppUpdate
import de.westnordost.streetcomplete.aviv.update.AppUpdateChecker
import de.westnordost.streetcomplete.aviv.update.appUpdateFor
import de.westnordost.streetcomplete.aviv.update.appUpdateUrl
import de.westnordost.streetcomplete.aviv.workspace.Environment
import de.westnordost.streetcomplete.aviv.workspace.Workspace
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceDetailsStore
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceRef
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceSwitcher
import de.westnordost.streetcomplete.aviv.workspace.WorkspacesApi
import de.westnordost.streetcomplete.aviv.workspace.parseLongForm
import de.westnordost.streetcomplete.data.user.UserLoginSource
import de.westnordost.streetcomplete.util.ktx.nowAsEpochMilliseconds
import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import de.westnordost.streetcomplete.aviv.workspace.CurrentWorkspaceStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import de.westnordost.streetcomplete.aviv.AvivPreferences

/** Lets other screens (e.g. the main menu) ask the app shell to show the workspace list. A
 *  singleton, because upstream's navigation gives screens their own view model stores.
 *
 *  On each app start the user selects a workspace first (no way back to the map before that),
 *  except on the (re)start right after a workspace was opened. */
class AvivShellNavigator(workspaceStore: CurrentWorkspaceStore) {
    private val selectOnStart = !workspaceStore.consumeJustOpened()
    val workspaceListRequested = MutableStateFlow(selectOnStart)
    /** The user has to select a workspace before seeing the map (app start) */
    var isSelectionRequired: Boolean = selectOnStart
        internal set
    fun showWorkspaceList() { workspaceListRequested.value = true }
}

/** Which screen the app shell shows in front of (or instead of) upstream's main screen */
enum class ShellScreen { Login, WorkspaceList, Main }

/** Something that went wrong, to be shown to the user */
sealed interface ShellError {
    data class Api(val exception: TdeiAuthException) : ShellError
    data object NoLongForm : ShellError
    /** The workspace of a login link is not one the app can open (the list doesn't show those) */
    data object WorkspaceNotAvailable : ShellError
    /** The login link is not valid (any more) */
    data object InvalidLoginLink : ShellError
    /** The server didn't accept the login link: it expired, or the server has a problem (TDEI
     *  answers 500 to both) */
    data object LoginLinkFailed : ShellError
    /** The biometric check failed. [message] is from the system, if it has one. */
    data class BiometricFailed(val message: String?) : ShellError
    /** The saved login is gone because the biometrics enrolled on the device changed */
    data object BiometricInvalidated : ShellError
    /** The password of the saved login was changed */
    data object SavedPasswordRejected : ShellError
}

/** Ask the user whether to save the [login] they just logged in with */
data class BiometricOffer(val environment: Environment, val login: SavedLogin, val kind: BiometricKind)

/** What the next [AvivShellViewModel] has to go on with after the app restarted in-process because
 *  another account took over. Only in memory: the offer and the link are secrets. */
internal object AfterAccountSwitch {
    private var biometricOffer: BiometricOffer? = null
    private var loginLink: String? = null
    private var workspace: WorkspaceRef? = null

    fun setBiometricOffer(offer: BiometricOffer?) { biometricOffer = offer }
    fun setLoginLink(uri: String) { loginLink = uri }
    fun setWorkspace(ref: WorkspaceRef?) { workspace = ref }

    fun takeBiometricOffer(): BiometricOffer? = biometricOffer.also { biometricOffer = null }
    fun takeLoginLink(): String? = loginLink.also { loginLink = null }
    fun takeWorkspace(): WorkspaceRef? = workspace.also { workspace = null }
}

/** The optional update the user chose "Later" for. Survives the in-process restarts (opening a
 *  workspace), so it isn't asked again until the app is started anew. */
internal object AppUpdateDismissal {
    var latestVersion: String? = null
}

sealed interface WorkspacesState {
    data object WaitingForLocation : WorkspacesState
    data object Loading : WorkspacesState
    /** [workspaces]: the ones the app can open (like the old app: external app access, OSW),
     *  newest first. [projectGroupNames]: names of the user's project groups by id. */
    data class Loaded(
        val workspaces: List<Workspace>,
        val projectGroupNames: Map<String, String> = emptyMap(),
    ) : WorkspacesState
    data class Failed(val error: ShellError) : WorkspacesState
}

/** State of the app shell (F3 login, F4 workspace list). Replaces the old app's WorkSpaceActivity
 *  + WorkspaceViewModel + AppNavigator. */
class AvivShellViewModel(
    private val loginController: TdeiLoginController,
    private val workspacesApi: WorkspacesApi,
    private val workspaceDetailsStore: WorkspaceDetailsStore,
    private val workspaceSwitcher: WorkspaceSwitcher,
    private val navigator: AvivShellNavigator,
    private val preferences: AvivPreferences,
    private val biometricLogin: BiometricLogin,
    /** null: no update check (tests) */
    private val appUpdateChecker: AppUpdateChecker? = null,
    private val currentVersion: String = BuildConfig.VERSION_NAME,
    private val now: () -> Long = ::nowAsEpochMilliseconds,
    private val isUploadInProgress: () -> Boolean = { false },
) : ViewModel() {

    private val session = MutableStateFlow(loginController.session)
    private val workspaceListRequested get() = navigator.workspaceListRequested

    val screen: StateFlow<ShellScreen> = combine(session, workspaceListRequested) { session, requested ->
        when {
            session == null -> ShellScreen.Login
            !workspaceSwitcher.isOpenFor(session) || requested -> ShellScreen.WorkspaceList
            else -> ShellScreen.Main
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ShellScreen.Main)

    val currentSession: StateFlow<TdeiSession?> = session

    /** Whether the workspace list may be left with "back" (it was opened from the main screen) */
    val canDismissWorkspaceList: Boolean get() {
        if (navigator.isSelectionRequired) return false
        val s = session.value ?: return false
        return workspaceSwitcher.isOpenFor(s)
    }

    /** Show "Session expired" (the session ended without the user logging out) */
    val isSessionExpiredShown = MutableStateFlow(false)

    /** The old app's debug mode: environment selection on the login screen */
    val debugMode: StateFlow<Boolean> = preferences.debugMode

    // login
    val environment = MutableStateFlow(Environment.PROD)
    val isLoggingIn = MutableStateFlow(false)
    val loginError = MutableStateFlow<ShellError?>(null)
    /** A login link was opened while logged in: finding out whose it is */
    val isCheckingLoginLink = MutableStateFlow(false)
    /** Another account takes over, the app is about to restart in-process */
    val isSwitchingAccount = MutableStateFlow(false)
    /** The login link opened while logged in didn't work (the current login is kept) */
    val switchAccountError = MutableStateFlow<ShellError?>(null)
    /** opened while another login was running */
    private var queuedLoginLink: String? = null
    private var isRestarting = false

    /** null unless biometrics are available and there is a saved login for the environment */
    val savedLoginKind: StateFlow<BiometricKind?> = combine(
        environment, biometricLogin.savedEmails, biometricLogin.availableKind
    ) { environment, savedEmails, kind ->
        kind.takeIf { environment in savedEmails }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val biometricOffer = MutableStateFlow<BiometricOffer?>(null)
    /** Saving the login after the user accepted the offer failed */
    val biometricSaveError = MutableStateFlow<BiometricResult.Failed?>(null)

    // workspaces
    val workspaces = MutableStateFlow<WorkspacesState>(WorkspacesState.WaitingForLocation)
    val openingWorkspaceId = MutableStateFlow<Long?>(null)
    val openWorkspaceError = MutableStateFlow<ShellError?>(null)
    /** The project groups could not be loaded (the list itself is shown without their names) */
    val projectGroupsError = MutableStateFlow<ShellError?>(null)
    private var lastPosition: Pair<Double, Double>? = null
    private var loadWorkspacesJob: Job? = null
    private var openWorkspaceJob: Job? = null
    /** tries again to open the workspace that was opened last */
    private var retryOpenWorkspace: (() -> Unit)? = null

    /** The profile is shown in front of the workspace list (the old app's avatar → UserActivity) */
    val isProfileShown = MutableStateFlow(false)

    // force update: for the environment of the session, or (logged out) the one selected for login
    private val updateEnvironment: StateFlow<Environment> = combine(session, environment) { session, environment ->
        session?.environment ?: environment
    }.stateIn(viewModelScope, SharingStarted.Eagerly, environment.value)
    private val dismissedOptionalUpdate = MutableStateFlow(AppUpdateDismissal.latestVersion)
    private var appUpdateCheckJob: Job? = null

    /** Shown in front of everything. [AppUpdate.Required] can't be dismissed, and logging in is not
     *  possible then. [AppUpdate.Optional] is shown once per app session (per newest version). */
    val appUpdate: StateFlow<AppUpdate> = combine(
        appUpdateChecker?.versions ?: MutableStateFlow(null),
        updateEnvironment,
        dismissedOptionalUpdate,
    ) { versions, environment, dismissed ->
        val environmentVersions = versions?.get(environment)
        val update = appUpdateFor(currentVersion, environmentVersions)
        if (update == AppUpdate.Optional && environmentVersions?.latestVersion == dismissed) AppUpdate.None
        else update
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AppUpdate.None)

    /** Where "Update" leads to */
    val updateUrl: String get() = appUpdateUrl(updateEnvironment.value)

    private val loginListener = object : UserLoginSource.Listener {
        override fun onLoggedIn() { session.value = loginController.session }
        override fun onLoggedOut() {
            session.value = null
            isProfileShown.value = false
            biometricOffer.value = null
            clearWorkspaces()
        }
    }

    init {
        loginController.addListener(loginListener)
        loginController.checkSessionOnStart()
        session.value = loginController.session
        loginController.session?.let { environment.value = it.environment }
        if (!preferences.debugMode.value) environment.value = Environment.PROD
        refreshIfAccessTokenExpiresSoon()
        viewModelScope.launch {
            loginController.sessionExpired.collect { isSessionExpiredShown.value = true }
        }
        biometricOffer.value = AfterAccountSwitch.takeBiometricOffer()
            ?.takeIf { it.environment == session.value?.environment && it.login.email == session.value?.email }
        AfterAccountSwitch.takeWorkspace()
            ?.takeIf { it.environment == session.value?.environment }
            ?.let { openWorkspaceOfLink(it.id) }
        // after the above: a newer link wins
        AfterAccountSwitch.takeLoginLink()?.let { openLoginLink(it) }
    }

    override fun onCleared() {
        loginController.removeListener(loginListener)
    }

    fun logIn(username: String, password: String) {
        logIn {
            val session = loginController.getSessionForPassword(environment.value, username, password)
            val kind =
                if (biometricLogin.shouldOffer(session.environment, session.email)) biometricLogin.availableKind.value
                else null
            startSession(session, offer = kind?.let {
                BiometricOffer(session.environment, SavedLogin(session.email, password), it)
            })
        }
    }

    /** Logs in with [newSession]. If that is another user than the one whose workspace is open (also
     *  when that user has logged out), the workspace is closed and the app restarts in-process: the
     *  unsynced edits in it must not be uploaded as the new user. They stay in the previous user's
     *  database. [workspaceId]: the workspace to open after such a restart. */
    private suspend fun startSession(
        newSession: TdeiSession,
        offer: BiometricOffer? = null,
        workspaceId: Long? = null,
    ) {
        val isOtherUsersDataOpen = workspaceSwitcher.current != null && !workspaceSwitcher.isOpenFor(newSession)
        if (!loginController.isLoggedIn && !isOtherUsersDataOpen) {
            loginController.startSession(newSession)
            biometricOffer.value = offer
            return
        }
        isSwitchingAccount.value = true
        openWorkspaceJob?.cancel()
        // not cancellable: once the controller is retired, there is only the way forward
        withContext(NonCancellable) {
            loginController.retire()
            // the request that is running right now is finished and its result stored
            withTimeoutOrNull(UPLOAD_STOP_TIMEOUT) { while (isUploadInProgress()) delay(50) }
                ?: Log.w(TAG, "The upload is still running, switching the account anyway")
            AfterAccountSwitch.setBiometricOffer(offer)
            AfterAccountSwitch.setWorkspace(workspaceId?.let { WorkspaceRef(newSession.environment, it) })
            isRestarting = true
            workspaceSwitcher.closeForAccountSwitch { loginController.replaceSession(newSession) }
        }
    }

    /** Logs in with the saved login of the environment, after a biometric check */
    fun logInWithBiometrics() {
        val environment = environment.value
        logIn {
            when (val result = biometricLogin.load(environment)) {
                is BiometricResult.Success -> {
                    val session = try {
                        loginController.getSessionForPassword(environment, result.value.email, result.value.password)
                    } catch (_: TdeiAuthException.InvalidCredentials) {
                        biometricLogin.delete(environment)
                        loginError.value = ShellError.SavedPasswordRejected
                        return@logIn
                    }
                    startSession(session)
                }
                BiometricResult.Cancelled -> {}
                BiometricResult.Invalidated -> loginError.value = ShellError.BiometricInvalidated
                is BiometricResult.Failed -> loginError.value = ShellError.BiometricFailed(result.message)
            }
        }
    }

    fun acceptBiometricOffer() {
        val offer = biometricOffer.value ?: return
        biometricOffer.value = null
        viewModelScope.launch {
            biometricSaveError.value = biometricLogin.save(offer.environment, offer.login) as? BiometricResult.Failed
        }
    }

    fun declineBiometricOffer() {
        val offer = biometricOffer.value ?: return
        biometricOffer.value = null
        biometricLogin.decline(offer.environment)
    }

    fun consumeBiometricSaveError() { biometricSaveError.value = null }

    fun refreshBiometricAvailability() { biometricLogin.refreshAvailability() }

    /** The app was opened with the login link [uri]. If a user is logged in already: a link of the same
     *  account only renews its tokens, one of another account switches to it right away (user,
     *  2026-12-15): its unsynced edits stay in the previous user's database, see [startSession]. If the link doesn't work, the current login stays as it is.
     *  If the link has a workspace, that one is opened then. */
    fun openLoginLink(uri: String) {
        if (isRestarting) {
            AfterAccountSwitch.setLoginLink(uri)
            return
        }
        if (isLoggingIn.value) {
            queuedLoginLink = uri
            return
        }
        val link = parseLoginLink(uri)
        if (link == null || link == LoginLink.WithoutCode) return
        val wasLoggedIn = loginController.isLoggedIn
        val error = if (wasLoggedIn) switchAccountError else loginError
        if (link !is LoginLink.Valid) {
            error.value = ShellError.InvalidLoginLink
            return
        }
        openWorkspaceJob?.cancel() // it would restart the app, and the link would be lost
        logIn(error) {
            isCheckingLoginLink.value = wasLoggedIn
            try {
                val newSession = loginController.getSessionForRefreshToken(link.environment, link.code, link.client)
                val current = loginController.session
                when {
                    current == null -> startSession(newSession, workspaceId = link.workspaceId)
                    current.userId == newSession.userId && current.environment == newSession.environment -> {
                        loginController.renewSession(newSession)
                        session.value = newSession
                    }
                    else -> startSession(newSession, workspaceId = link.workspaceId)
                }
                // otherwise it is opened after the restart
                if (!isRestarting) link.workspaceId?.let { openWorkspaceOfLink(it) }
            } catch (e: TdeiAuthException) {
                Log.w(TAG, "Login link didn't work: ${e.message}")
                error.value = when {
                    e is TdeiAuthException.Rejected -> ShellError.InvalidLoginLink
                    // TDEI answers 500 (not 4xx) to an invalid or expired refresh token
                    e is TdeiAuthException.Unavailable && e.status == 500 -> ShellError.LoginLinkFailed
                    else -> throw e
                }
            } finally {
                isCheckingLoginLink.value = false
            }
        }
    }

    fun consumeSwitchAccountError() { switchAccountError.value = null }

    /** Fetches the force update config again (the app came to the foreground). The result shows in
     *  [appUpdate]. */
    fun checkForAppUpdate() {
        val checker = appUpdateChecker ?: return
        if (appUpdateCheckJob?.isActive == true) return
        appUpdateCheckJob = viewModelScope.launch { checker.check() }
    }

    /** "Later" on the optional update */
    fun dismissOptionalUpdate() {
        val latestVersion = appUpdateChecker?.versions?.value?.get(updateEnvironment.value)?.latestVersion
        AppUpdateDismissal.latestVersion = latestVersion
        dismissedOptionalUpdate.value = latestVersion
    }

    private fun logIn(error: MutableStateFlow<ShellError?> = loginError, block: suspend () -> Unit) {
        if (isLoggingIn.value || isRestarting) return
        // like GoInfoGame-iOS: no login while this version may not be used in the environment
        if (appUpdate.value == AppUpdate.Required) return
        isLoggingIn.value = true
        viewModelScope.launch {
            error.value = null
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: TdeiAuthException) {
                error.value = ShellError.Api(e)
            } finally {
                isLoggingIn.value = false
            }
            queuedLoginLink?.let {
                queuedLoginLink = null
                openLoginLink(it)
            }
        }
    }

    fun consumeLoginError() { loginError.value = null }

    /** Like the old app: switching debug mode off or on goes back to PROD */
    fun setDebugMode(enabled: Boolean) {
        preferences.setDebugMode(enabled)
        environment.value = Environment.PROD
    }

    fun showProfile() { isProfileShown.value = true }
    fun hideProfile() { isProfileShown.value = false }

    fun consumeSessionExpired() {
        loginController.consumeSessionExpired()
        isSessionExpiredShown.value = false
    }

    fun showWorkspaceList() { workspaceListRequested.value = true }

    fun dismissWorkspaceList() {
        navigator.isSelectionRequired = false
        workspaceListRequested.value = false
    }

    /** Loads the workspaces around the position and the user's project groups (at the same time,
     *  both results are applied together, like the old app) */
    fun loadWorkspaces(latitude: Double, longitude: Double) {
        val s = session.value ?: return
        lastPosition = latitude to longitude
        loadWorkspacesJob?.cancel()
        loadWorkspacesJob = viewModelScope.launch {
            workspaces.value = WorkspacesState.Loading
            projectGroupsError.value = null
            val groups = async { runCatchingApi { workspacesApi.getUserProjectGroups(s.environment, s.userId) } }
            val list = async { runCatchingApi { workspacesApi.getMyWorkspaces(s.environment, latitude, longitude) } }
            val groupsResult = groups.await()
            val listResult = list.await()
            groupsResult.exceptionOrNull()?.let { Log.w(TAG, "Loading project groups failed: $it", it.cause ?: it) }
            listResult.exceptionOrNull()?.let { Log.w(TAG, "Loading workspaces failed: $it", it.cause ?: it) }
            workspaces.value = listResult.fold(
                onSuccess = { all ->
                    WorkspacesState.Loaded(
                        workspaces = all
                            .filter { isOpenableInApp(it.type, it.externalAppAccess) }
                            .sortedByDescending { it.createdAt.orEmpty() },
                        projectGroupNames = groupsResult.getOrNull().orEmpty()
                            .associate { it.tdeiProjectGroupId to it.projectGroupName },
                    )
                },
                onFailure = { WorkspacesState.Failed(ShellError.Api(it as TdeiAuthException)) }
            )
            // shown only if the list itself loaded (both usually fail together, e.g. offline)
            if (listResult.isSuccess) {
                projectGroupsError.value = groupsResult.exceptionOrNull()?.let { ShellError.Api(it as TdeiAuthException) }
            }
        }
    }

    /** The workspaces belong to the session that ended: the next login may be another user or
     *  environment, so it must load its own. Also stops requests that are still running. */
    private fun clearWorkspaces() {
        loadWorkspacesJob?.cancel()
        openWorkspaceJob?.cancel()
        workspaces.value = WorkspacesState.WaitingForLocation
        projectGroupsError.value = null
        openWorkspaceError.value = null
        retryOpenWorkspace = null
    }

    /** Loads the workspaces again at the last position (pull to refresh, retry). Returns false if
     *  there is no position yet. */
    fun refreshWorkspaces(): Boolean {
        val (latitude, longitude) = lastPosition ?: return false
        loadWorkspaces(latitude, longitude)
        return true
    }

    fun consumeProjectGroupsError() { projectGroupsError.value = null }
    fun consumeOpenWorkspaceError() { openWorkspaceError.value = null }

    private suspend fun <T> runCatchingApi(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: TdeiAuthException) {
            Result.failure(e)
        }

    /** Gets the workspace's details, stores them and opens the workspace (the app restarts).
     *  Also for the workspace that is open (user, 2026-12-14): its long form is fetched again
     *  first, and if it changed, the workspace is opened anew with it. */
    fun openWorkspace(workspace: Workspace) {
        openWorkspace(workspace.id, isFromLink = false)
    }

    /** Opens the workspace a login link leads to. The workspace list is shown meanwhile: it has the
     *  progress and the error, and if it fails, the user can select another one there. */
    private fun openWorkspaceOfLink(id: Long) {
        val s = session.value ?: return
        val isOnMap = workspaceSwitcher.isOpenFor(s) && !workspaceListRequested.value
        // don't close what the user is doing there
        if (isOnMap && workspaceSwitcher.current == WorkspaceRef(s.environment, id)) return
        hideProfile()
        showWorkspaceList()
        openWorkspace(id, isFromLink = true)
    }

    fun retryOpenWorkspace() { retryOpenWorkspace?.invoke() }

    private fun openWorkspace(id: Long, isFromLink: Boolean) {
        val s = session.value ?: return
        if (openingWorkspaceId.value != null) return
        retryOpenWorkspace = { openWorkspace(id, isFromLink) }
        val ref = WorkspaceRef(s.environment, id)
        openWorkspaceJob = viewModelScope.launch {
            openingWorkspaceId.value = id
            openWorkspaceError.value = null
            try {
                val (details, body) = workspacesApi.getWorkspaceDetails(s.environment, id)
                // the list only has those the app can open
                if (isFromLink && !isOpenableInApp(details.type, details.externalAppAccess)) {
                    openWorkspaceError.value = ShellError.WorkspaceNotAvailable
                    return@launch
                }
                if (details.parseLongForm() == null) {
                    openWorkspaceError.value = ShellError.NoLongForm
                    return@launch
                }
                val longFormChanged = workspaceDetailsStore.put(ref, body)
                if (longFormChanged) workspaceSwitcher.onLongFormChanged(ref)
                when {
                    ref != workspaceSwitcher.current || !workspaceSwitcher.isOpenFor(s) -> {
                        Log.i(TAG, "Opening workspace $ref")
                        workspaceSwitcher.switchTo(ref, s.userId)
                    }
                    longFormChanged -> {
                        Log.i(TAG, "Opening workspace $ref anew, its long form changed")
                        workspaceSwitcher.reopen()
                    }
                    else -> dismissWorkspaceList()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: TdeiAuthException) {
                openWorkspaceError.value = ShellError.Api(e)
            } finally {
                openingWorkspaceId.value = null
            }
        }
    }

    private fun isOpenableInApp(type: String?, externalAppAccess: Int): Boolean =
        externalAppAccess == 1 && type == "osw"

    private fun refreshIfAccessTokenExpiresSoon() {
        val s = loginController.session ?: return
        if (s.accessTokenExpiresAt > now() + PROACTIVE_REFRESH_MARGIN) return
        viewModelScope.launch { loginController.refreshProactively() }
    }

    private companion object {
        const val TAG = "AvivShell"
        const val PROACTIVE_REFRESH_MARGIN = 60_000L
        const val UPLOAD_STOP_TIMEOUT = 15_000L
    }
}
