package de.westnordost.streetcomplete.aviv.shell

import com.russhwolf.settings.PropertiesSettings
import de.westnordost.streetcomplete.aviv.AvivPreferences
import de.westnordost.streetcomplete.aviv.auth.SettingsTdeiSessionStore
import de.westnordost.streetcomplete.aviv.auth.TdeiAuthApi
import de.westnordost.streetcomplete.aviv.auth.TdeiLoginController
import de.westnordost.streetcomplete.aviv.auth.biometric.BiometricLogin
import de.westnordost.streetcomplete.aviv.auth.biometric.NoBiometricVault
import de.westnordost.streetcomplete.aviv.update.AppUpdate
import de.westnordost.streetcomplete.aviv.update.AppUpdateChecker
import de.westnordost.streetcomplete.aviv.workspace.CurrentWorkspaceStore
import de.westnordost.streetcomplete.aviv.workspace.Environment
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceDetailsStore
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceSwitcher
import de.westnordost.streetcomplete.aviv.workspace.WorkspacesApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import java.util.Properties
import kotlin.io.encoding.Base64
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/* No request leaves the test: the HttpClient runs on a MockEngine. */
class AppUpdateViewModelTest {

    private var configAvailable = true

    private val client = HttpClient(MockEngine { request ->
        val path = request.url.encodedPath
        when {
            path.endsWith("app-force-update.json") ->
                if (configAvailable) respond(CONFIG) else respondError(HttpStatusCode.NotFound)
            path.endsWith("/authenticate") -> {
                val payload = Base64.UrlSafe.encode("""{"email":"ann@example.org"}""".encodeToByteArray())
                respond("""{"access_token":"h.$payload.s","expires_in":3000,"refresh_expires_in":3000,"refresh_token":"r"}""")
            }
            path.endsWith("/user-profile") -> respond("""{"id":"user-ann"}""")
            else -> respond("[]")
        }
    })

    private val settings = PropertiesSettings(Properties())
    private val loginController = TdeiLoginController(SettingsTdeiSessionStore(settings), TdeiAuthApi(client, retryInitialDelayMillis = 1))
    private val workspaceStore = CurrentWorkspaceStore(settings)
    /** shared like the Koin single: survives the in-process restart */
    private val checker = AppUpdateChecker(client, platformKey = "android")

    private fun createViewModel() = AvivShellViewModel(
        loginController,
        WorkspacesApi(client),
        WorkspaceDetailsStore(SystemFileSystem, Path("unused")),
        WorkspaceSwitcher(workspaceStore) {},
        AvivShellNavigator(workspaceStore),
        AvivPreferences(settings),
        BiometricLogin(NoBiometricVault, settings),
        appUpdateChecker = checker,
        currentVersion = "2.0.0",
    )

    @BeforeTest fun resetDismissal() { AppUpdateDismissal.latestVersion = null }

    private fun test(block: suspend () -> Unit): Unit = runBlocking { withTimeout(10_000) { block() } }

    @Test fun `required update for the selected environment blocks the login`() = test {
        val viewModel = createViewModel()
        assertEquals(AppUpdate.None, viewModel.appUpdate.value) // not checked yet
        viewModel.checkForAppUpdate()
        viewModel.appUpdate.first { it == AppUpdate.Required } // PROD

        viewModel.logIn("ann@example.org", "secret")
        delay(200)
        assertNull(loginController.session)
    }

    @Test fun `optional update can be dismissed and does not block the login`() = test {
        val viewModel = createViewModel()
        viewModel.environment.value = Environment.DEV
        viewModel.checkForAppUpdate()
        viewModel.appUpdate.first { it == AppUpdate.Optional }

        viewModel.dismissOptionalUpdate()
        viewModel.appUpdate.first { it == AppUpdate.None }
        // also after an in-process restart (a new view model)
        val restarted = createViewModel().also { it.environment.value = Environment.DEV }
        delay(200)
        assertEquals(AppUpdate.None, restarted.appUpdate.value)

        viewModel.logIn("ann@example.org", "secret")
        viewModel.currentSession.first { it != null }
        assertNotNull(loginController.session)
    }

    @Test fun `logged in, the environment of the session counts`() = test {
        val viewModel = createViewModel()
        viewModel.environment.value = Environment.STAGE
        viewModel.logIn("ann@example.org", "secret")
        viewModel.currentSession.first { it != null }

        viewModel.checkForAppUpdate()
        delay(200)
        assertEquals(AppUpdate.None, viewModel.appUpdate.value) // STAGE has no update
    }

    @Test fun `no config, no update`() = test {
        configAvailable = false
        val viewModel = createViewModel()
        viewModel.checkForAppUpdate()
        delay(200)
        assertEquals(AppUpdate.None, viewModel.appUpdate.value)
    }

    private companion object {
        const val CONFIG = """{
            "ios": { "prod": { "min_required_version": "9.0.0", "latest_version": "9.0.0" } },
            "android": {
                "prod": { "min_required_version": "3.0.0", "latest_version": "3.0.0" },
                "stage": { "min_required_version": "1.0.0", "latest_version": "2.0.0" },
                "dev": { "min_required_version": "1.0.0", "latest_version": "2.1.0" }
            }
        }"""
    }
}
