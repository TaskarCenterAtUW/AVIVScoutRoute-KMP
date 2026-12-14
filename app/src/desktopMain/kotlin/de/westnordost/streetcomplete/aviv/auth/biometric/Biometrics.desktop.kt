package de.westnordost.streetcomplete.aviv.auth.biometric

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import org.koin.core.scope.Scope

actual fun Scope.createBiometricVault(): BiometricVault = NoBiometricVault

@Composable
actual fun biometricIcon(kind: BiometricKind): Painter = materialBiometricIcon(kind)
