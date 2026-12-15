package de.westnordost.streetcomplete.aviv.auth.biometric

import com.russhwolf.settings.PropertiesSettings
import de.westnordost.streetcomplete.aviv.AvivPreferences
import de.westnordost.streetcomplete.aviv.auth.SettingsTdeiSessionStore
import de.westnordost.streetcomplete.aviv.auth.TdeiAuthApi
import de.westnordost.streetcomplete.aviv.auth.TdeiLoginController
import de.westnordost.streetcomplete.aviv.shell.AvivShellNavigator
import de.westnordost.streetcomplete.aviv.shell.AvivShellViewModel
import de.westnordost.streetcomplete.aviv.shell.ShellError
import de.westnordost.streetcomplete.aviv.workspace.CurrentWorkspaceStore
import de.westnordost.streetcomplete.aviv.workspace.Environment
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceDetailsStore
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceRef
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceSwitcher
import de.westnordost.streetcomplete.aviv.workspace.WorkspacesApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/* No request leaves the test: the HttpClient runs on a MockEngine. */
class BiometricLoginTest {

    private class FakeVault : BiometricVault {
        val secrets = mutableMapOf<String, String>()
        var kind: BiometricKind? = BiometricKind.Fingerprint
        /** what the biometric check results in, null = it succeeds */
        var failure: BiometricResult<Nothing>? = null
        override fun getAvailableKind() = kind
        override suspend fun save(key: String, secret: String) =
            failure ?: BiometricResult.Success(Unit).also { secrets[key] = secret }
        override suspend fun load(key: String) =
            failure ?: secrets[key]?.let { BiometricResult.Success(it) } ?: BiometricResult.Invalidated
        override fun delete(key: String) { secrets.remove(key) }
    }

    private var validPassword = "secret"
    private val client = HttpClient(MockEngine { request ->
        when {
            request.url.encodedPath.endsWith("/authenticate") ->
                if ("\"$validPassword\"" !in request.body.toByteArray().decodeToString()) respondError(HttpStatusCode.Unauthorized)
                else respond("""{"access_token":"a","expires_in":3000,"refresh_expires_in":3000,"refresh_token":"r"}""")
            request.url.encodedPath.endsWith("/user-profile") -> respond("""{"id":"user-1"}""")
            else -> respond("[]")
        }
    })

    private val settings = PropertiesSettings(Properties())
    private val vault = FakeVault()
    private val biometricLogin = BiometricLogin(vault, settings)
    private val loginController = TdeiLoginController(SettingsTdeiSessionStore(settings), TdeiAuthApi(client, retryInitialDelayMillis = 1))
    private val workspaceStore = CurrentWorkspaceStore(settings)
    private val viewModel = createViewModel()

    private fun createViewModel() = AvivShellViewModel(
        loginController,
        WorkspacesApi(client),
        WorkspaceDetailsStore(SystemFileSystem, Path("unused")),
        WorkspaceSwitcher(workspaceStore) {},
        AvivShellNavigator(workspaceStore),
        AvivPreferences(settings),
        biometricLogin,
    )

    private fun test(block: suspend () -> Unit): Unit = runBlocking { withTimeout(10_000) { block() } }

    private suspend fun logInWithPassword(email: String = "ann@example.org") {
        viewModel.logIn(email, validPassword)
        viewModel.isLoggingIn.first { !it }
        assertEquals(email, loginController.session?.email)
    }

    private suspend fun saveLogin() {
        logInWithPassword()
        viewModel.acceptBiometricOffer()
        viewModel.savedLoginKind.first { it != null }
    }

    private suspend fun logInWithBiometrics() {
        viewModel.logInWithBiometrics()
        viewModel.isLoggingIn.first { !it }
    }

    @Test fun `an accepted offer lets the user log in with biometrics after logging out`() = test {
        saveLogin()
        loginController.logOut()
        assertEquals(BiometricKind.Fingerprint, viewModel.savedLoginKind.value)

        logInWithBiometrics()
        assertEquals("ann@example.org", loginController.session?.email)
        assertNull(viewModel.biometricOffer.value)
    }

    @Test fun `the offer is still shown after the restart when another user logged in`() = test {
        workspaceStore.set(WorkspaceRef(Environment.PROD, 1), "somebody else")
        logInWithPassword()
        assertNull(viewModel.biometricOffer.value) // the app is restarting

        assertEquals("ann@example.org", createViewModel().biometricOffer.value?.login?.email)
        assertNull(createViewModel().biometricOffer.value) // only once
    }

    @Test fun `the password is only in the vault`() = test {
        saveLogin()
        assertTrue(settings.keys.none { validPassword in settings.getString(it, "") })
        assertFalse(validPassword in SavedLogin("ann@example.org", validPassword).toString())
    }

    @Test fun `a saved login is found again after an app restart`() = test {
        saveLogin()
        assertEquals(mapOf(Environment.PROD to "ann@example.org"), BiometricLogin(vault, settings).savedEmails.value)
    }

    @Test fun `declining is remembered for the environment only`() = test {
        logInWithPassword()
        assertNotNull(viewModel.biometricOffer.value)
        viewModel.declineBiometricOffer()
        loginController.logOut()

        logInWithPassword()
        assertNull(viewModel.biometricOffer.value)
        assertTrue(biometricLogin.shouldOffer(Environment.DEV, "ann@example.org"))
    }

    @Test fun `nothing is offered without biometrics or for the login that is saved`() = test {
        vault.kind = null
        assertFalse(biometricLogin.shouldOffer(Environment.PROD, "ann@example.org"))
        vault.kind = BiometricKind.Face
        saveLogin()
        assertFalse(biometricLogin.shouldOffer(Environment.PROD, "ann@example.org"))
        assertTrue(biometricLogin.shouldOffer(Environment.PROD, "bob@example.org"))
    }

    @Test fun `the button is hidden in environments without a saved login and without biometrics`() = test {
        saveLogin()
        viewModel.environment.value = Environment.DEV
        viewModel.savedLoginKind.first { it == null }
        viewModel.environment.value = Environment.PROD
        viewModel.savedLoginKind.first { it != null }
        vault.kind = null
        viewModel.refreshBiometricAvailability()
        viewModel.savedLoginKind.first { it == null }
    }

    @Test fun `a saved password that was changed is removed`() = test {
        saveLogin()
        loginController.logOut()
        validPassword = "changed"

        logInWithBiometrics()
        assertEquals<ShellError?>(ShellError.SavedPasswordRejected, viewModel.loginError.value)
        assertNull(loginController.session)
        assertTrue(vault.secrets.isEmpty())
        assertTrue(biometricLogin.savedEmails.value.isEmpty())
    }

    @Test fun `changed biometrics remove the saved login`() = test {
        saveLogin()
        loginController.logOut()
        vault.failure = BiometricResult.Invalidated

        logInWithBiometrics()
        assertEquals<ShellError?>(ShellError.BiometricInvalidated, viewModel.loginError.value)
        assertTrue(vault.secrets.isEmpty())
        assertTrue(biometricLogin.savedEmails.value.isEmpty())
    }

    @Test fun `cancelling or failing the check keeps the saved login`() = test {
        saveLogin()
        loginController.logOut()

        vault.failure = BiometricResult.Cancelled
        logInWithBiometrics()
        assertNull(viewModel.loginError.value)

        vault.failure = BiometricResult.Failed("Too many attempts")
        logInWithBiometrics()
        assertEquals<ShellError?>(ShellError.BiometricFailed("Too many attempts"), viewModel.loginError.value)

        assertNull(loginController.session)
        assertEquals(1, vault.secrets.size)
        assertEquals(1, biometricLogin.savedEmails.value.size)
    }

    @Test fun `the profile's switch needs the right password and deletes the login when turned off`() = test {
        logInWithPassword()
        viewModel.declineBiometricOffer()
        val switch = BiometricSwitchViewModel(loginController, biometricLogin)
        val session = loginController.session

        switch.setEnabled(true)
        switch.submitPassword("wrong")
        switch.passwordRequest.first { it?.error != null }
        assertFalse(switch.isEnabled.value)
        assertTrue(vault.secrets.isEmpty())

        switch.submitPassword(validPassword)
        switch.isEnabled.first { it }
        switch.passwordRequest.first { it == null }
        assertEquals(session, loginController.session)

        switch.setEnabled(false)
        switch.isEnabled.first { !it }
        assertTrue(vault.secrets.isEmpty())
    }
}
