package de.westnordost.streetcomplete.aviv.auth.biometric

import org.koin.core.scope.Scope

/** What the device checks biometrics with: decides on the icon and the name shown to the user */
enum class BiometricKind {
    FaceId,
    TouchId,
    /** Android: only a fingerprint sensor */
    Fingerprint,
    /** Android: only face recognition */
    Face,
    /** Android: several. It doesn't tell apps which one the user is going to use. */
    Any,
}

sealed interface BiometricResult<out T> {
    data class Success<T>(val value: T) : BiometricResult<T>
    /** The user dismissed the prompt (or it was dismissed for them, e.g. by leaving the app) */
    data object Cancelled : BiometricResult<Nothing>
    /** The secret is gone: the fingerprints or faces enrolled on the device have changed */
    data object Invalidated : BiometricResult<Nothing>
    /** [message] is from the system, in the user's language (e.g. "Too many attempts") */
    data class Failed(val message: String?) : BiometricResult<Nothing>
}

/** Keeps secrets that the system only hands out after a biometric check. The secrets are bound to
 *  the biometrics: it is not merely the app that asks for a fingerprint before reading them, and
 *  they are lost when another fingerprint or face is enrolled. The device's PIN is no substitute. */
interface BiometricVault {
    /** null if the device has no (sufficiently secure) biometrics or none are enrolled */
    fun getAvailableKind(): BiometricKind?
    /** Asks for the biometrics and stores [secret], replacing the previous one */
    suspend fun save(key: String, secret: String): BiometricResult<Unit>
    /** Asks for the biometrics and returns the secret */
    suspend fun load(key: String): BiometricResult<String>
    fun delete(key: String)
}

/** For platforms without support for it */
object NoBiometricVault : BiometricVault {
    override fun getAvailableKind(): BiometricKind? = null
    override suspend fun save(key: String, secret: String) = BiometricResult.Failed(null)
    override suspend fun load(key: String) = BiometricResult.Failed(null)
    override fun delete(key: String) {}
}

expect fun Scope.createBiometricVault(): BiometricVault
