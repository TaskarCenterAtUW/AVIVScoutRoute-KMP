package de.westnordost.streetcomplete.aviv.shell

import com.russhwolf.settings.PropertiesSettings
import de.westnordost.streetcomplete.aviv.AvivPreferences
import de.westnordost.streetcomplete.aviv.auth.SettingsTdeiSessionStore
import de.westnordost.streetcomplete.aviv.auth.TdeiAuthApi
import de.westnordost.streetcomplete.aviv.auth.TdeiLoginController
import de.westnordost.streetcomplete.aviv.workspace.CurrentWorkspaceStore
import de.westnordost.streetcomplete.aviv.workspace.Environment
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceDetailsStore
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceSwitcher
import de.westnordost.streetcomplete.aviv.workspace.WorkspacesApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import java.util.Properties
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals

/* No request leaves the test: the HttpClient runs on a MockEngine. */
class AvivShellViewModelTest {

    /** if set, answers to the workspace list request wait for it */
    private var listGate: CompletableDeferred<Unit>? = null
    private val listRequested = CompletableDeferred<Unit>()

    private val client = HttpClient(MockEngine { request ->
        val path = request.url.encodedPath
        respond(when {
            path.endsWith("/refresh-token") -> {
                val payload = Base64.UrlSafe.encode("""{"email":"ann@example.org"}""".encodeToByteArray())
                """{"access_token":"h.$payload.s","expires_in":3000,"refresh_expires_in":3000,"refresh_token":"r"}"""
            }
            path.endsWith("/user-profile") -> """{"id":"user-1"}"""
            path.endsWith("/mine") -> {
                listRequested.complete(Unit)
                listGate?.await()
                val environment = Environment.entries.first { request.url.toString().startsWith(it.workspaceBaseUrl + "/") }
                """[{"id":1,"title":"${environment.name}","type":"osw","externalAppAccess":1}]"""
            }
            else -> "[]"
        })
    })

    private val settings = PropertiesSettings(Properties())
    private val loginController = TdeiLoginController(SettingsTdeiSessionStore(settings), TdeiAuthApi(client))
    private val workspaceStore = CurrentWorkspaceStore(settings)
    private val viewModel = AvivShellViewModel(
        loginController,
        WorkspacesApi(client),
        WorkspaceDetailsStore(SystemFileSystem, Path("unused")),
        WorkspaceSwitcher(workspaceStore) {},
        AvivShellNavigator(workspaceStore),
        AvivPreferences(settings),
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
