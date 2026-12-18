package de.westnordost.streetcomplete.aviv.shell

import com.russhwolf.settings.PropertiesSettings
import de.westnordost.streetcomplete.aviv.AvivPreferences
import de.westnordost.streetcomplete.aviv.auth.SettingsTdeiSessionStore
import de.westnordost.streetcomplete.aviv.auth.TdeiAuthApi
import de.westnordost.streetcomplete.aviv.auth.TdeiLoginController
import de.westnordost.streetcomplete.aviv.auth.biometric.BiometricLogin
import de.westnordost.streetcomplete.aviv.auth.biometric.NoBiometricVault
import de.westnordost.streetcomplete.aviv.workspace.CurrentWorkspaceStore
import de.westnordost.streetcomplete.aviv.workspace.Environment
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceDetailsStore
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceRef
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceSwitcher
import de.westnordost.streetcomplete.data.user.UserLoginSource
import de.westnordost.streetcomplete.aviv.workspace.WorkspacesApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import java.nio.file.Files
import java.util.Properties
import kotlin.io.encoding.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val LONG_FORM = """[{"element_type":"Sidewalks"}]"""

/* No request leaves the test: the HttpClient runs on a MockEngine. */
class AvivShellViewModelTest {

    /** if set, answers to the workspace list request wait for it */
    private var listGate: CompletableDeferred<Unit>? = null
    private val listRequested = CompletableDeferred<Unit>()

    private val client = HttpClient(MockEngine { request ->
        val path = request.url.encodedPath
        respond(when {
            path.endsWith("/refresh-token") -> {
                refreshes++
                val sentCode = request.headers["refresh_token"]
                    ?: request.body.toByteArray().decodeToString().substringAfter("\"refreshToken\":\"").substringBefore('"')
                when (val code = sentCode) {
                    "failing" -> return@MockEngine respondError(HttpStatusCode.InternalServerError)
                    "rejected" -> return@MockEngine respondError(HttpStatusCode.Unauthorized)
                    else -> tokensOf(if (code == "bob") "bob" else "ann")
                }
            }
            path.endsWith("/authenticate") ->
                tokensOf(if ("bob@" in request.body.toByteArray().decodeToString()) "bob" else "ann")
            path.endsWith("/user-profile") ->
                if ("bob" in request.url.toString()) """{"id":"user-bob"}""" else """{"id":"user-ann"}"""
            path.endsWith("/mine") -> {
                listRequested.complete(Unit)
                listGate?.await()
                val environment = Environment.entries.first { request.url.toString().startsWith(it.workspaceBaseUrl + "/") }
                """[{"id":1,"title":"${environment.name}","type":"osw","externalAppAccess":1}]"""
            }
            path.substringBeforeLast('/').endsWith("/workspaces") -> {
                val id = path.substringAfterLast('/')
                if (id == "404") return@MockEngine respondError(HttpStatusCode.NotFound)
                val access = if (id == "5") 0 else 1
                """{"id":$id,"title":"w","type":"osw","externalAppAccess":$access,"longFormQuestDef":$LONG_FORM}"""
            }
            else -> "[]"
        })
    })

    private fun tokensOf(name: String): String {
        val payload = Base64.UrlSafe.encode("""{"email":"$name@example.org"}""".encodeToByteArray())
        return """{"access_token":"h.$payload.s","expires_in":3000,"refresh_expires_in":3000,"refresh_token":"r$refreshes"}"""
    }

    private val detailsDir = Files.createTempDirectory("aviv-test").toFile()

    @AfterTest fun cleanUp() { detailsDir.deleteRecursively() }

    private var refreshes = 0
    private var logins = 0
    @Volatile private var isUploading = false
    private var restarts = 0
    private val settings = PropertiesSettings(Properties())
    private val loginController = TdeiLoginController(SettingsTdeiSessionStore(settings), TdeiAuthApi(client, retryInitialDelayMillis = 1))
    private val workspaceStore = CurrentWorkspaceStore(settings)
    private val viewModel = createViewModel()

    private fun createViewModel() = AvivShellViewModel(
        loginController,
        WorkspacesApi(client),
        WorkspaceDetailsStore(SystemFileSystem, Path(detailsDir.path)),
        WorkspaceSwitcher(workspaceStore) { restarts++ },
        AvivShellNavigator(workspaceStore),
        AvivPreferences(settings),
        BiometricLogin(NoBiometricVault, settings),
        isUploadInProgress = { isUploading },
    )

    private suspend fun logInWithLink(env: String) {
        viewModel.openLoginLink("avivscr://?code=abc&env=$env")
        viewModel.currentSession.first { it != null }
        viewModel.isLoggingIn.first { !it }
    }

    private suspend fun loadedTitles(): List<String> =
        viewModel.workspaces.filterIsInstance<WorkspacesState.Loaded>().first().workspaces.map { it.title }

    @Test fun `logging out clears the workspaces, so the next environment loads its own`(): Unit = runBlocking {
        withTimeout(10_000) {
            logInWithLink("prod")
            viewModel.loadWorkspaces(1.0, 2.0)
            assertEquals(listOf("PROD"), loadedTitles())

            loginController.logOut() // as the profile's logout button does
            assertEquals(WorkspacesState.WaitingForLocation, viewModel.workspaces.value)

            logInWithLink("dev")
            assertEquals(WorkspacesState.WaitingForLocation, viewModel.workspaces.value)
            viewModel.loadWorkspaces(1.0, 2.0)
            assertEquals(listOf("DEV"), loadedTitles())
        }
    }

    private fun test(block: suspend () -> Unit): Unit = runBlocking { withTimeout(10_000) { block() } }

    private suspend fun openLink(link: String) {
        viewModel.openLoginLink(link)
        viewModel.isLoggingIn.first { !it }
    }

    /** ann (user-ann) is logged in to DEV and has a workspace open */
    private suspend fun annHasOpenWorkspace(): WorkspaceRef {
        logInWithLink("dev")
        loginController.addListener(object : UserLoginSource.Listener {
            override fun onLoggedIn() { logins++ }
            override fun onLoggedOut() {}
        })
        return WorkspaceRef(Environment.DEV, 1).also { workspaceStore.set(it, "user-ann") }
    }

    private fun assertSwitchedTo(userId: String) {
        assertEquals(userId, loginController.session?.userId)
        assertNull(workspaceStore.current)
        assertEquals(1, restarts)
        assertEquals(0, logins) // would upload the previous account's edits
        assertTrue(loginController.isRetired)
    }

    @Test fun `a login link of another account switches to it right away`() = test {
        annHasOpenWorkspace()
        openLink("avivscr://?code=bob&env=dev")
        assertSwitchedTo("user-bob")
        assertNull(viewModel.switchAccountError.value)
    }

    @Test fun `the same user in another environment is another account`() = test {
        annHasOpenWorkspace()
        openLink("avivscr://?code=ann&env=prod")
        assertSwitchedTo("user-ann")
        assertEquals(Environment.PROD, loginController.session?.environment)
    }

    @Test fun `a login link of the same account only renews the tokens`() = test {
        val workspace = annHasOpenWorkspace()
        val refreshesBefore = refreshes

        openLink("avivscr://?code=ann&env=dev")
        assertEquals(refreshesBefore + 1, refreshes)
        assertEquals("r$refreshes", loginController.session?.refreshToken)
        assertEquals(loginController.session, viewModel.currentSession.value)
        assertEquals(workspace, workspaceStore.current)
        assertEquals(0, restarts)
        assertFalse(loginController.isRetired)
    }

    @Test fun `switching waits until the upload has stopped`() = test {
        annHasOpenWorkspace()
        isUploading = true
        viewModel.openLoginLink("avivscr://?code=bob&env=dev")
        viewModel.isSwitchingAccount.first { it }
        delay(200)
        assertTrue(loginController.isRetired) // so the upload does not go on
        assertEquals("user-ann", loginController.session?.userId)
        assertEquals(0, restarts)

        isUploading = false
        viewModel.isLoggingIn.first { !it }
        assertSwitchedTo("user-bob")
    }

    @Test fun `logging in as another user closes the previous user's workspace`() = test {
        annHasOpenWorkspace()
        loginController.logOut()
        viewModel.environment.value = Environment.DEV
        viewModel.logIn("bob@example.org", "pw")
        viewModel.isLoggingIn.first { !it }
        assertSwitchedTo("user-bob")
    }

    @Test fun `a login link after logging out closes the previous user's workspace`() = test {
        annHasOpenWorkspace()
        loginController.logOut()
        openLink("avivscr://?code=bob&env=dev")
        assertSwitchedTo("user-bob")
    }

    @Test fun `logging in again as the same user goes on with the workspace`() = test {
        val workspace = annHasOpenWorkspace()
        loginController.logOut()
        viewModel.environment.value = Environment.DEV
        viewModel.logIn("ann@example.org", "pw")
        viewModel.isLoggingIn.first { !it }
        assertEquals("user-ann", loginController.session?.userId)
        assertEquals(workspace, workspaceStore.current)
        assertEquals(0, restarts)
        assertEquals(1, logins)
    }

    @Test fun `a login link that doesn't work keeps the current login and workspace`() = test {
        val workspace = annHasOpenWorkspace()
        val session = loginController.session

        for ((link, error) in listOf(
            "avivscr://?code=failing&env=dev" to ShellError.LoginLinkFailed, // expired, or a server error
            "avivscr://?code=rejected&env=dev" to ShellError.InvalidLoginLink,
            "avivscr://?code=bob&env=moon" to ShellError.InvalidLoginLink,
        )) {
            openLink(link)
            assertEquals<ShellError?>(error, viewModel.switchAccountError.value)
            viewModel.consumeSwitchAccountError()
        }
        assertEquals(session, loginController.session)
        assertEquals(workspace, workspaceStore.current)
        assertEquals(0, restarts)
    }

    @Test fun `a login link opened during another login is handled afterwards`() = test {
        viewModel.logIn("ann@example.org", "pw")
        viewModel.openLoginLink("avivscr://?code=bob&env=prod")
        while (loginController.session?.userId != "user-bob") delay(20)
        assertEquals(1, restarts)
    }

    @Test fun `a login link opened while the app restarts is handled after it`() = test {
        annHasOpenWorkspace()
        openLink("avivscr://?code=bob&env=dev")
        viewModel.openLoginLink("avivscr://?code=ann&env=dev")
        assertEquals("user-bob", loginController.session?.userId)

        createViewModel()
        while (loginController.session?.userId != "user-ann") delay(20)
        assertEquals(2, restarts)
    }

    private val workspacesLink = "avivscr://?env=dev&client=tdei-workspaces"

    private suspend fun awaitWorkspace(id: Long) {
        while (workspaceStore.current?.id != id || restarts == 0) delay(20)
    }

    @Test fun `a link with a workspace opens it after logging in`() = test {
        openLink("$workspacesLink&code=ann&workspace_id=42")
        awaitWorkspace(42)
        assertEquals("tdei-workspaces", loginController.session?.client)
        assertEquals("user-ann", workspaceStore.currentUserId)
        assertEquals(1, restarts)
        assertTrue(workspaceStore.consumeJustOpened()) // so the map is shown, not the list
    }

    @Test fun `a link of the same account opens another workspace`() = test {
        annHasOpenWorkspace()
        openLink("$workspacesLink&code=ann&workspace_id=42")
        awaitWorkspace(42)
        assertFalse(loginController.isRetired)
    }

    @Test fun `a link to the workspace on the map stays there`() = test {
        annHasOpenWorkspace()
        viewModel.dismissWorkspaceList()
        openLink("$workspacesLink&code=ann&workspace_id=1")
        delay(200)
        assertEquals(ShellScreen.Main, viewModel.screen.value)
        assertEquals(0, restarts)
    }

    @Test fun `a link of another account opens its workspace after the restart`() = test {
        annHasOpenWorkspace()
        openLink("$workspacesLink&code=bob&workspace_id=42")
        assertSwitchedTo("user-bob")

        createViewModel()
        awaitWorkspace(42)
        assertEquals("user-bob", workspaceStore.currentUserId)
        assertEquals(2, restarts)
    }

    @Test fun `a workspace of a link that can't be opened leads to the list`() = test {
        annHasOpenWorkspace()
        viewModel.dismissWorkspaceList()
        openLink("$workspacesLink&code=ann&workspace_id=5") // no access for apps
        assertEquals(ShellError.WorkspaceNotAvailable, viewModel.openWorkspaceError.first { it != null })
        viewModel.consumeOpenWorkspaceError()
        openLink("$workspacesLink&code=ann&workspace_id=404")
        assertTrue(viewModel.openWorkspaceError.first { it != null } is ShellError.Api)
        viewModel.screen.first { it == ShellScreen.WorkspaceList }
        assertEquals(1, workspaceStore.current?.id)
        assertEquals(0, restarts)
    }

    @Test fun `a list that is still loading at logout is dropped`(): Unit = runBlocking {
        withTimeout(10_000) {
            val gate = CompletableDeferred<Unit>()
            listGate = gate
            logInWithLink("prod")
            viewModel.loadWorkspaces(1.0, 2.0)
            listRequested.await()

            loginController.logOut()
            gate.complete(Unit)
            delay(300)
            assertEquals(WorkspacesState.WaitingForLocation, viewModel.workspaces.value)
        }
    }
}
