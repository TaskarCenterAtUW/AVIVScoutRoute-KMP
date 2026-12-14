package de.westnordost.streetcomplete.aviv.auth.biometric

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import de.westnordost.streetcomplete.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The platform's own icon for this kind of biometrics */
@Composable
expect fun biometricIcon(kind: BiometricKind): Painter

/** Material icons. If there are several kinds, the fingerprint is the most common one. */
@Composable
internal fun materialBiometricIcon(kind: BiometricKind): Painter = painterResource(when (kind) {
    BiometricKind.Face, BiometricKind.FaceId -> Res.drawable.ic_aviv_face_24
    BiometricKind.Fingerprint, BiometricKind.TouchId, BiometricKind.Any -> Res.drawable.ic_aviv_fingerprint_24
})

private val BiometricKind.nameResource: StringResource get() = when (this) {
    BiometricKind.FaceId -> Res.string.aviv_biometric_face_id
    BiometricKind.TouchId -> Res.string.aviv_biometric_touch_id
    BiometricKind.Fingerprint -> Res.string.aviv_biometric_fingerprint
    BiometricKind.Face -> Res.string.aviv_biometric_face
    BiometricKind.Any -> Res.string.aviv_biometric_any
}

/** "Log in with Face ID" */
@Composable
fun biometricLoginText(kind: BiometricKind): String =
    stringResource(Res.string.aviv_biometric_login, stringResource(kind.nameResource))

/** "Log in with Face ID next time?" */
@Composable
fun biometricOfferText(kind: BiometricKind): String =
    stringResource(Res.string.aviv_biometric_offer_title, stringResource(kind.nameResource))
