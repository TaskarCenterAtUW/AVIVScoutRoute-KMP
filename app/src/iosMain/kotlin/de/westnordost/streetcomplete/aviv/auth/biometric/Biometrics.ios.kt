package de.westnordost.streetcomplete.aviv.auth.biometric

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import de.westnordost.streetcomplete.resources.*
import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.refTo
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.getString
import org.koin.core.scope.Scope
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.dataUsingEncoding
import platform.LocalAuthentication.LABiometryTypeFaceID
import platform.LocalAuthentication.LABiometryTypeTouchID
import platform.LocalAuthentication.LAContext
import platform.LocalAuthentication.LAErrorAppCancel
import platform.LocalAuthentication.LAErrorBiometryLockout
import platform.LocalAuthentication.LAErrorSystemCancel
import platform.LocalAuthentication.LAErrorUserCancel
import platform.LocalAuthentication.LAErrorUserFallback
import platform.LocalAuthentication.LAPolicyDeviceOwnerAuthenticationWithBiometrics
import platform.Security.SecAccessControlCreateWithFlags
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.errSecUserCanceled
import platform.Security.kSecAccessControlBiometryCurrentSet
import platform.Security.kSecAttrAccessControl
import platform.Security.kSecAttrAccessibleWhenUnlockedThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecReturnData
import platform.Security.kSecUseAuthenticationContext
import platform.Security.kSecValueData
import platform.UIKit.UIImage
import platform.UIKit.UIImagePNGRepresentation
import platform.UIKit.UIImageSymbolConfiguration
import platform.posix.memcpy
import kotlin.coroutines.resume

actual fun Scope.createBiometricVault(): BiometricVault = IosBiometricVault()

/** Apple's own symbols (SF Symbols). They are drawn from the system at runtime because their license
 *  only allows to use them on Apple's platforms. */
@Composable
actual fun biometricIcon(kind: BiometricKind): Painter {
    val symbol = remember(kind) {
        when (kind) {
            BiometricKind.FaceId -> systemSymbolPainter("faceid")
            BiometricKind.TouchId -> systemSymbolPainter("touchid")
            else -> null
        }
    }
    return symbol ?: materialBiometricIcon(kind)
}

private fun systemSymbolPainter(name: String): Painter? {
    val configuration = UIImageSymbolConfiguration.configurationWithPointSize(48.0)
    val image = UIImage.systemImageNamed(name, withConfiguration = configuration) ?: return null
    return UIImagePNGRepresentation(image)?.toByteArray()?.let { BitmapPainter(it.decodeToImageBitmap()) }
}

/** Each secret is a Keychain item of this device only, whose access control requires the currently
 *  enrolled Face ID or Touch ID. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private class IosBiometricVault : BiometricVault {

    override fun getAvailableKind(): BiometricKind? = memScoped {
        val context = LAContext()
        val error = alloc<ObjCObjectVar<NSError?>>()
        val isAvailable = context.canEvaluatePolicy(LAPolicyDeviceOwnerAuthenticationWithBiometrics, error.ptr)
        // locked out (too many attempts) is temporary: trying it tells the user about it
        if (!isAvailable && error.value?.code != LAErrorBiometryLockout) return null
        when (context.biometryType) {
            LABiometryTypeFaceID -> BiometricKind.FaceId
            LABiometryTypeTouchID -> BiometricKind.TouchId
            else -> null
        }
    }

    /** iOS doesn't ask for the biometrics when adding an item. We do: it makes sure it works before
     *  the user relies on it, and asks for the permission to use Face ID. */
    override suspend fun save(key: String, secret: String): BiometricResult<Unit> =
        withAuthentication(getString(Res.string.aviv_biometric_save_prompt)) {
            delete(key)
            val accessControl = SecAccessControlCreateWithFlags(
                null, kSecAttrAccessibleWhenUnlockedThisDeviceOnly, kSecAccessControlBiometryCurrentSet, null
            )
            @Suppress("CAST_NEVER_SUCCEEDS")
            val data = (secret as NSString).dataUsingEncoding(NSUTF8StringEncoding)
            val status = withRetained(data) { dataRef ->
                withQuery(key, kSecAttrAccessControl to accessControl, kSecValueData to dataRef) { SecItemAdd(it, null) }
            }
            accessControl?.let { CFRelease(it) }
            if (status == errSecSuccess) BiometricResult.Success(Unit) else keychainFailure("add", status)
        }

    override suspend fun load(key: String): BiometricResult<String> =
        withAuthentication(getString(Res.string.aviv_biometric_login_prompt)) { context ->
            memScoped {
                val item = alloc<CFTypeRefVar>()
                // the context is authenticated already, so this doesn't ask a second time
                val status = withRetained(context) { contextRef ->
                    withQuery(key, kSecUseAuthenticationContext to contextRef, kSecReturnData to kCFBooleanTrue) {
                        SecItemCopyMatching(it, item.ptr)
                    }
                }
                when (status) {
                    errSecSuccess -> {
                        val data = CFBridgingRelease(item.value) as NSData
                        BiometricResult.Success(data.toByteArray().decodeToString())
                    }
                    // iOS removes it when the enrolled biometrics change
                    errSecItemNotFound -> BiometricResult.Invalidated
                    errSecUserCanceled -> BiometricResult.Cancelled
                    else -> keychainFailure("read", status)
                }
            }
        }

    override fun delete(key: String) {
        val status = withQuery(key) { SecItemDelete(it) }
        if (status != errSecSuccess && status != errSecItemNotFound) keychainFailure("delete", status)
    }

    private fun keychainFailure(action: String, status: Int): BiometricResult.Failed {
        Log.w(TAG, "Keychain: could not $action the item, status $status")
        return BiometricResult.Failed(null)
    }

    private suspend fun <T> withAuthentication(
        reason: String,
        block: (LAContext) -> BiometricResult<T>,
    ): BiometricResult<T> {
        val context = LAContext()
        // hides "Enter password", which iOS otherwise offers after a failed attempt
        context.localizedFallbackTitle = ""
        val failure = suspendCancellableCoroutine<BiometricResult<Nothing>?> { continuation ->
            context.evaluatePolicy(LAPolicyDeviceOwnerAuthenticationWithBiometrics, reason) { success, error ->
                if (continuation.isActive) continuation.resume(when {
                    success -> null
                    error?.code in CANCEL_CODES -> BiometricResult.Cancelled
                    else -> BiometricResult.Failed(error?.localizedDescription)
                })
            }
            continuation.invokeOnCancellation { context.invalidate() }
        }
        if (failure != null) return failure
        return withContext(Dispatchers.IO) { block(context) }
    }

    private inline fun <R> withRetained(value: Any?, block: (CFTypeRef?) -> R): R {
        val ref = CFBridgingRetain(value)
        try {
            return block(ref)
        } finally {
            if (ref != null) CFRelease(ref)
        }
    }

    private inline fun <R> withQuery(
        key: String,
        vararg attributes: Pair<CFStringRef?, CFTypeRef?>,
        block: (CFDictionaryRef?) -> R,
    ): R = withRetained(SERVICE) { service ->
        withRetained(key) { account ->
            val query = CFDictionaryCreateMutable(
                null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr
            )
            CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(query, kSecAttrService, service)
            CFDictionaryAddValue(query, kSecAttrAccount, account)
            for ((name, value) in attributes) CFDictionaryAddValue(query, name, value)
            try {
                block(query)
            } finally {
                if (query != null) CFRelease(query)
            }
        }
    }

    private companion object {
        const val TAG = "BiometricVault"
        const val SERVICE = "aviv_biometric_login"
        val CANCEL_CODES = listOf(LAErrorUserCancel, LAErrorSystemCancel, LAErrorAppCancel, LAErrorUserFallback)
    }
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun NSData.toByteArray(): ByteArray {
    val bytes = ByteArray(length.toInt())
    if (bytes.isNotEmpty()) memcpy(bytes.refTo(0), this.bytes, length)
    return bytes
}
