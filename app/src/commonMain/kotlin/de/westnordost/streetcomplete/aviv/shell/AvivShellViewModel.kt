package de.westnordost.streetcomplete.aviv.shell

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.westnordost.streetcomplete.aviv.auth.LoginLink
import de.westnordost.streetcomplete.aviv.auth.TdeiAuthException
import de.westnordost.streetcomplete.aviv.auth.TdeiLoginController
import de.westnordost.streetcomplete.aviv.auth.TdeiSession
import de.westnordost.streetcomplete.aviv.auth.biometric.BiometricKind
import de.westnordost.streetcomplete.aviv.auth.biometric.BiometricLogin
import de.westnordost.streetcomplete.aviv.auth.biometric.BiometricResult
import de.westnordost.streetcomplete.aviv.auth.biometric.SavedLogin
import de.westnordost.streetcomplete.aviv.auth.parseLoginLink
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
import kotlinx.coroutines.flow.MutableStateFlow
import de.westnordost.streetcomplete.aviv.workspace.CurrentWorkspaceStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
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
    /** The login link is not valid (any more) */
    data object InvalidLoginLink : ShellError
    /** The biometric check failed. [message] is from the system, if it has one. */
    data class BiometricFailed(val message: String?) : ShellError
    /** The saved login is gone because the biometrics enrolled on the device changed */
    data object BiometricInvalidated : ShellError
    /** The password of the saved login was changed */
    data object SavedPasswordRejected : ShellError
}

/** Ask the user whether to save the [login] they just logged in with */
data class BiometricOffer(val environment: Environment, val login: SavedLogin, val kind: BiometricKind)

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
    private val now: () -> Long = ::nowAsEpochMilliseconds,
) : ViewModel() {

    private val session = MutableStateFlow(loginController.session)
    private val workspaceListRequested get() = navigator.workspaceListRequested

    val screen: StateFlow<ShellScreen> = combine(session, workspaceListRequested) { session, requested ->
        val workspace = workspaceSwitcher.current
        when {
            session == null -> ShellScreen.Login
            workspace == null || workspace.environment != session.environment || requested -> ShellScreen.WorkspaceList
            else -> ShellScreen.Main
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ShellScreen.Main)

    val currentSession: StateFlow<TdeiSession?> = session

    /** Whether the workspace list may be left with "back" (it was opened from the main screen) */
    val canDismissWorkspaceList: Boolean get() {
        if (navigator.isSelectionRequired) return false
        val s = session.value ?: return false
        val workspace = workspaceSwitcher.current ?: return false
        return workspace.environment == s.environment
    }

    /** Show "Session expired" (the session ended without the user logging out) */
    val isSessionExpiredShown = MutableStateFlow(false)

    /** The old app's debug mode: environment selection on the login screen */
    val debugMode: StateFlow<Boolean> = preferences.debugMode

    // login
    val environment = MutableStateFlow(Environment.PROD)
    val isLoggingIn = MutableStateFlow(false)
    val loginError = MutableStateFlow<ShellError?>(null)
    /** A login link was opened while logged in: its account is being logged in */
    val isSwitchingAccount = MutableStateFlow(false)
    /** Switching to the account of a login link failed (the previous login is kept) */
    val switchAccountError = MutableStateFlow<ShellError?>(null)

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

    /** The profile is shown in front of the workspace list (the old app's avatar → UserActivity) */
    val isProfileShown = MutableStateFlow(false)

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
    }

    override fun onCleared() {
        loginController.removeListener(loginListener)
    }

    fun logIn(username: String, password: String) {
        logIn {
            val session = loginController.logIn(environment.value, username, password)
            if (biometricLogin.shouldOffer(session.environment, session.email)) {
                val kind = biometricLogin.availableKind.value ?: return@logIn
                biometricOffer.value = BiometricOffer(session.environment, SavedLogin(session.email, password), kind)
            }
        }
    }

    /** Logs in with the saved login of the environment, after a biometric check */
    fun logInWithBiometrics() {
        val environment = environment.value
        logIn {
            when (val result = biometricLogin.load(environment)) {
                is BiometricResult.Success -> try {
                    loginController.logIn(environment, result.value.email, result.value.password)
                } catch (_: TdeiAuthException.InvalidCredentials) {
                    biometricLogin.delete(environment)
                    loginError.value = ShellError.SavedPasswordRejected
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

    /** The app was opened with the login link [uri]. If a user is logged in already, switches to the
     *  account of the link: the app restarts in-process (see [WorkspaceSwitcher]) and shows the new
     *  account's workspaces, whichever screen was open. If the link doesn't work, the current login
     *  stays as it is. */
    fun openLoginLink(uri: String) {
        val link = parseLoginLink(uri)
        if (link == null || link == LoginLink.WithoutCode) return
        val isSwitch = loginController.isLoggedIn
        val error = if (isSwitch) switchAccountError else loginError
        if (link !is LoginLink.Valid) {
            error.value = ShellError.InvalidLoginLink
            return
        }
        logIn(error) {
            isSwitchingAccount.value = isSwitch
            try {
                // also when logged out: the workspace that is still open is the previous account's
                if (isSwitch || workspaceSwitcher.current != null) {
                    val newSession = loginController.getSessionForRefreshToken(link.environment, link.code)
                    workspaceSwitcher.closeForAccountSwitch { loginController.replaceSession(newSession) }
                } else {
                    loginController.logInWithRefreshToken(link.environment, link.code)
                }
            } catch (e: TdeiAuthException) {
                // TDEI answers 500 (not 4xx) to an invalid or expired refresh token
                val isInvalid = e is TdeiAuthException.Rejected ||
                    e is TdeiAuthException.Unavailable && e.status == 500
                if (!isInvalid) throw e
                Log.w(TAG, "Login link rejected: ${e.message}")
                error.value = ShellError.InvalidLoginLink
            } finally {
                isSwitchingAccount.value = false
            }
        }
    }

    fun consumeSwitchAccountError() { switchAccountError.value = null }

    private fun logIn(error: MutableStateFlow<ShellError?> = loginError, block: suspend () -> Unit) {
        if (isLoggingIn.value) return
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
                            .filter { it.externalAppAccess == 1 && it.type == "osw" }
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
        val s = session.value ?: return
        if (openingWorkspaceId.value != null) return
        val ref = WorkspaceRef(s.environment, workspace.id)
        openWorkspaceJob = viewModelScope.launch {
            openingWorkspaceId.value = workspace.id
            openWorkspaceError.value = null
            try {
                val (details, body) = workspacesApi.getWorkspaceDetails(s.environment, workspace.id)
                if (details.parseLongForm() == null) {
                    openWorkspaceError.value = ShellError.NoLongForm
                    return@launch
                }
                val longFormChanged = workspaceDetailsStore.put(ref, body)
                if (longFormChanged) workspaceSwitcher.onLongFormChanged(ref)
                when {
                    ref != workspaceSwitcher.current -> {
                        Log.i(TAG, "Opening workspace $ref")
                        workspaceSwitcher.switchTo(ref)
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

    private fun refreshIfAccessTokenExpiresSoon() {
        val s = loginController.session ?: return
        if (s.accessTokenExpiresAt > now() + PROACTIVE_REFRESH_MARGIN) return
        viewModelScope.launch { loginController.refreshProactively() }
    }

    private companion object {
        const val TAG = "AvivShell"
        const val PROACTIVE_REFRESH_MARGIN = 60_000L
    }
}
