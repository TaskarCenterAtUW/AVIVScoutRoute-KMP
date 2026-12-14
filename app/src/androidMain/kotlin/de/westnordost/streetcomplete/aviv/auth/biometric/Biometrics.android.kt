package de.westnordost.streetcomplete.aviv.auth.biometric

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.russhwolf.settings.Settings
import de.westnordost.streetcomplete.resources.*
import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.koin.android.ext.koin.androidContext
import org.koin.core.qualifier.named
import org.koin.core.scope.Scope
import java.lang.ref.WeakReference
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlin.io.encoding.Base64

actual fun Scope.createBiometricVault(): BiometricVault =
    AndroidBiometricVault(androidContext(), get(named("avivSettings")))

@Composable
actual fun biometricIcon(kind: BiometricKind): Painter = materialBiometricIcon(kind)

/** The activity that shows the biometric prompt; set by the main activity when it is resumed */
object BiometricPromptActivity {
    private var reference = WeakReference<FragmentActivity>(null)

    var current: FragmentActivity?
        get() = reference.get()
        set(value) { reference = WeakReference(value) }
}

/** Each secret is encrypted with its own Android Keystore key, which the system only lets us use for
 *  the one operation that a strong ("class 3") biometric check has just unlocked. The encrypted
 *  secret is in the [settings]. */
private class AndroidBiometricVault(
    private val context: Context,
    private val settings: Settings,
) : BiometricVault {

    private val keyStore by lazy { KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) } }

    override fun getAvailableKind(): BiometricKind? {
        if (BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG) != BiometricManager.BIOMETRIC_SUCCESS) {
            return null
        }
        val hasFingerprint = context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
        val hasFace = context.packageManager.hasSystemFeature(FEATURE_FACE)
        return when {
            hasFingerprint && !hasFace -> BiometricKind.Fingerprint
            hasFace && !hasFingerprint -> BiometricKind.Face
            else -> BiometricKind.Any
        }
    }

    override suspend fun save(key: String, secret: String): BiometricResult<Unit> = catchCryptoErrors {
        val cipher = withContext(Dispatchers.Default) { createEncryptCipher(key) }
        authenticate(cipher, getString(Res.string.aviv_biometric_save_prompt)).map {
            val encrypted = it.doFinal(secret.encodeToByteArray())
            settings.putString(key, Base64.encode(it.iv) + SEPARATOR + Base64.encode(encrypted))
        }
    }

    override suspend fun load(key: String): BiometricResult<String> = catchCryptoErrors {
        val (iv, encrypted) = settings.getStringOrNull(key)?.split(SEPARATOR)
            ?.takeIf { it.size == 2 }?.map { Base64.decode(it) }
            ?: return@catchCryptoErrors BiometricResult.Invalidated
        val cipher = withContext(Dispatchers.Default) {
            getKey(key)?.let {
                Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, it, GCMParameterSpec(TAG_BITS, iv)) }
            }
        } ?: return@catchCryptoErrors BiometricResult.Invalidated
        authenticate(cipher, getString(Res.string.aviv_biometric_login_prompt)).map {
            it.doFinal(encrypted).decodeToString()
        }
    }

    override fun delete(key: String) {
        settings.remove(key)
        try {
            keyStore.deleteEntry(key)
        } catch (e: GeneralSecurityException) {
            Log.w(TAG, "Could not delete key", e) // useless without the encrypted secret
        }
    }

    private inline fun <T> catchCryptoErrors(block: () -> BiometricResult<T>): BiometricResult<T> =
        try {
            block()
        } catch (_: KeyPermanentlyInvalidatedException) {
            BiometricResult.Invalidated
        } catch (_: UnrecoverableKeyException) {
            BiometricResult.Invalidated
        } catch (_: AEADBadTagException) {
            BiometricResult.Invalidated // encrypted with a previous key
        } catch (e: GeneralSecurityException) {
            Log.w(TAG, "Keystore error", e)
            BiometricResult.Failed(null)
        } catch (e: ProviderException) {
            Log.w(TAG, "Keystore error", e)
            BiometricResult.Failed(null)
        }

    private fun getKey(alias: String): SecretKey? = keyStore.getKey(alias, null) as SecretKey?

    /** Keeps using an existing key, so that the previous secret is still readable if the user
     *  cancels saving the new one */
    private fun createEncryptCipher(alias: String): Cipher {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        try {
            getKey(alias)?.let {
                cipher.init(Cipher.ENCRYPT_MODE, it)
                return cipher
            }
        } catch (_: KeyPermanentlyInvalidatedException) {
            keyStore.deleteEntry(alias)
        } catch (_: UnrecoverableKeyException) {
            keyStore.deleteEntry(alias)
        }
        cipher.init(Cipher.ENCRYPT_MODE, createKey(alias))
        return cipher
    }

    private fun createKey(alias: String): SecretKey {
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        val spec = KeyGenParameterSpec.Builder(alias, purposes)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            // for every single use. Before Android 11, this is always biometrics only
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                }
            }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE).run {
            init(spec)
            generateKey()
        }
    }

    /** Shows the system's biometric prompt. Returns [cipher], unlocked for one use. */
    private suspend fun authenticate(cipher: Cipher, title: String): BiometricResult<Cipher> {
        val cancel = getString(Res.string.aviv_cancel)
        return withContext(Dispatchers.Main) {
            val activity = BiometricPromptActivity.current
            // in these cases BiometricPrompt would neither show anything nor ever call back
            if (activity == null || activity.isDestroyed || activity.supportFragmentManager.isStateSaved) {
                return@withContext BiometricResult.Cancelled
            }
            suspendCancellableCoroutine<BiometricResult<Cipher>> { continuation ->
                val callback = object : BiometricPrompt.AuthenticationCallback() {
                    // not overridden: onAuthenticationFailed. It is one attempt that didn't match, the
                    // prompt stays open for the next one
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        val unlocked = result.cryptoObject?.cipher
                        if (continuation.isActive) continuation.resume(
                            if (unlocked != null) BiometricResult.Success(unlocked) else BiometricResult.Failed(null)
                        )
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (continuation.isActive) continuation.resume(when (errorCode) {
                            BiometricPrompt.ERROR_CANCELED,
                            BiometricPrompt.ERROR_USER_CANCELED,
                            BiometricPrompt.ERROR_NEGATIVE_BUTTON -> BiometricResult.Cancelled
                            else -> BiometricResult.Failed(errString.toString())
                        })
                    }
                }
                val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(context), callback)
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle(title)
                    .setNegativeButtonText(cancel)
                    .setAllowedAuthenticators(BIOMETRIC_STRONG)
                    // face recognition works without a tap: no need to confirm it with another one
                    .setConfirmationRequired(false)
                    .build()
                prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
                continuation.invokeOnCancellation {
                    ContextCompat.getMainExecutor(context).execute { prompt.cancelAuthentication() }
                }
            }
        }
    }

    private inline fun <T, R> BiometricResult<T>.map(transform: (T) -> R): BiometricResult<R> = when (this) {
        is BiometricResult.Success -> BiometricResult.Success(transform(value))
        BiometricResult.Cancelled -> BiometricResult.Cancelled
        BiometricResult.Invalidated -> BiometricResult.Invalidated
        is BiometricResult.Failed -> this
    }

    private companion object {
        const val TAG = "BiometricVault"
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val SEPARATOR = ":"
        /** PackageManager.FEATURE_FACE, which is only available since API level 29 */
        const val FEATURE_FACE = "android.hardware.biometrics.face"
    }
}
