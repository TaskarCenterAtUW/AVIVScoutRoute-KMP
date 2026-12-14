package de.westnordost.streetcomplete.aviv.auth.biometric

import com.russhwolf.settings.Settings
import de.westnordost.streetcomplete.aviv.workspace.Environment
import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class SavedLogin(val email: String, val password: String) {
    // must not end up in a log
    override fun toString() = "SavedLogin"
}

/** The logins (one per environment) saved for logging in with biometrics. Email and password are in
 *  the [vault]; which email is saved is also in the [settings], to know it without asking for the
 *  biometrics. Logging out keeps them: they are there to log in again. */
class BiometricLogin(private val vault: BiometricVault, private val settings: Settings) {

    private val _availableKind = MutableStateFlow(vault.getAvailableKind())
    /** null if biometrics can't be used on this device (now) */
    val availableKind: StateFlow<BiometricKind?> = _availableKind.asStateFlow()

    private val _savedEmails = MutableStateFlow(
        Environment.entries.mapNotNull { env ->
            settings.getStringOrNull(emailKey(env))?.let { env to it }
        }.toMap()
    )
    /** The emails of the saved logins */
    val savedEmails: StateFlow<Map<Environment, String>> = _savedEmails.asStateFlow()

    /** The user may have enrolled or removed biometrics in the device's settings meanwhile */
    fun refreshAvailability() {
        _availableKind.value = vault.getAvailableKind()
    }

    /** Whether to ask the user after logging in with a password: not if they declined that before or
     *  if this login is already saved */
    fun shouldOffer(environment: Environment, email: String): Boolean {
        refreshAvailability()
        return availableKind.value != null
            && !settings.getBoolean(declinedKey(environment), false)
            && savedEmails.value[environment] != email
    }

    /** Don't offer it in this [environment] again. It can still be turned on in the profile. */
    fun decline(environment: Environment) {
        settings.putBoolean(declinedKey(environment), true)
    }

    suspend fun save(environment: Environment, login: SavedLogin): BiometricResult<Unit> {
        val secret = Json.encodeToString(SavedLogin.serializer(), login)
        val result = vault.save(vaultKey(environment), secret)
        if (result is BiometricResult.Success) {
            settings.putString(emailKey(environment), login.email)
            _savedEmails.update { it + (environment to login.email) }
        }
        logResult("Saving", environment, result)
        return result
    }

    suspend fun load(environment: Environment): BiometricResult<SavedLogin> {
        val result = when (val secret = vault.load(vaultKey(environment))) {
            is BiometricResult.Success -> try {
                BiometricResult.Success(Json.decodeFromString(SavedLogin.serializer(), secret.value))
            } catch (_: IllegalArgumentException) {
                BiometricResult.Invalidated
            }
            BiometricResult.Cancelled -> BiometricResult.Cancelled
            BiometricResult.Invalidated -> BiometricResult.Invalidated
            is BiometricResult.Failed -> secret
        }
        if (result is BiometricResult.Invalidated) delete(environment)
        logResult("Loading", environment, result)
        return result
    }

    fun delete(environment: Environment) {
        vault.delete(vaultKey(environment))
        settings.remove(emailKey(environment))
        _savedEmails.update { it - environment }
    }

    private fun logResult(action: String, environment: Environment, result: BiometricResult<*>) {
        Log.i(TAG, "$action the ${environment.name} login: ${result::class.simpleName}")
    }

    private fun vaultKey(environment: Environment) = "aviv_login_${environment.name}"
    private fun emailKey(environment: Environment) = "aviv.biometric_email.${environment.name}"
    private fun declinedKey(environment: Environment) = "aviv.biometric_declined.${environment.name}"

    private companion object {
        const val TAG = "BiometricLogin"
    }
}
