package de.westnordost.streetcomplete.aviv.shell

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.westnordost.streetcomplete.aviv.auth.TdeiAuthException
import de.westnordost.streetcomplete.aviv.auth.TdeiLoginController
import de.westnordost.streetcomplete.aviv.auth.TdeiSession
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

    // workspaces
    val workspaces = MutableStateFlow<WorkspacesState>(WorkspacesState.WaitingForLocation)
    val openingWorkspaceId = MutableStateFlow<Long?>(null)
    val openWorkspaceError = MutableStateFlow<ShellError?>(null)
    /** The project groups could not be loaded (the list itself is shown without their names) */
    val projectGroupsError = MutableStateFlow<ShellError?>(null)
    private var lastPosition: Pair<Double, Double>? = null

    /** The profile is shown in front of the workspace list (the old app's avatar → UserActivity) */
    val isProfileShown = MutableStateFlow(false)

    private val loginListener = object : UserLoginSource.Listener {
        override fun onLoggedIn() { session.value = loginController.session }
        override fun onLoggedOut() {
            session.value = null
            isProfileShown.value = false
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
        if (isLoggingIn.value) return
        viewModelScope.launch {
            isLoggingIn.value = true
            loginError.value = null
            try {
                loginController.logIn(environment.value, username, password)
            } catch (e: CancellationException) {
                throw e
            } catch (e: TdeiAuthException) {
                loginError.value = ShellError.Api(e)
            } finally {
                isLoggingIn.value = false
            }
        }
    }

    fun logOut() {
        loginController.logOut()
        workspaces.value = WorkspacesState.WaitingForLocation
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
        viewModelScope.launch {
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
        viewModelScope.launch {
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
