package de.westnordost.streetcomplete.aviv.auth.biometric

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.AlertDialog
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.westnordost.streetcomplete.aviv.auth.TdeiAuthException
import de.westnordost.streetcomplete.aviv.auth.TdeiLoginController
import de.westnordost.streetcomplete.aviv.shell.ShellError
import de.westnordost.streetcomplete.aviv.shell.errorText
import de.westnordost.streetcomplete.aviv.ui.SwitchRow
import de.westnordost.streetcomplete.resources.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** Turns logging in with biometrics on (asks for the password, as it isn't stored anywhere else) and
 *  off for the logged in user */
class BiometricSwitchViewModel(
    private val loginController: TdeiLoginController,
    private val biometricLogin: BiometricLogin,
) : ViewModel() {

    data class PasswordRequest(val email: String, val isChecking: Boolean = false, val error: ShellError? = null)

    val availableKind: StateFlow<BiometricKind?> = biometricLogin.availableKind

    /** If it is another user's login that is saved, it is off for this one */
    val isEnabled: StateFlow<Boolean> = biometricLogin.savedEmails
        .map { isSavedIn(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, isSavedIn(biometricLogin.savedEmails.value))

    /** Not null while asking for the password */
    val passwordRequest = MutableStateFlow<PasswordRequest?>(null)
    private var enableJob: Job? = null

    private fun isSavedIn(savedEmails: Map<*, String>): Boolean {
        val session = loginController.session ?: return false
        return savedEmails[session.environment] == session.email
    }

    fun setEnabled(enabled: Boolean) {
        val session = loginController.session ?: return
        if (enabled) passwordRequest.value = PasswordRequest(session.email)
        else biometricLogin.delete(session.environment)
    }

    fun submitPassword(password: String) {
        val session = loginController.session ?: return
        if (password.isEmpty() || enableJob?.isActive == true) return
        passwordRequest.value = PasswordRequest(session.email, isChecking = true)
        enableJob = viewModelScope.launch {
            val error = try {
                loginController.checkPassword(session, password)
                when (val result = biometricLogin.save(session.environment, SavedLogin(session.email, password))) {
                    is BiometricResult.Failed -> ShellError.BiometricFailed(result.message)
                    else -> null
                }
            } catch (e: TdeiAuthException) {
                ShellError.Api(e)
            }
            passwordRequest.value = error?.let { PasswordRequest(session.email, error = it) }
        }
    }

    fun cancel() {
        enableJob?.cancel()
        passwordRequest.value = null
    }
}

/** Not shown if the device has no biometrics (enrolled) */
@Composable
fun BiometricSwitch(viewModel: BiometricSwitchViewModel = koinViewModel()) {
    val kind by viewModel.availableKind.collectAsState()
    val isEnabled by viewModel.isEnabled.collectAsState()
    val passwordRequest by viewModel.passwordRequest.collectAsState()

    kind?.let {
        SwitchRow(
            title = biometricLoginText(it),
            description = stringResource(
                if (isEnabled) Res.string.aviv_biometric_disable_message
                else Res.string.aviv_biometric_enable_message
            ),
            checked = isEnabled,
            onCheckedChange = viewModel::setEnabled,
        )
    }

    passwordRequest?.let {
        PasswordDialog(it, onSubmit = viewModel::submitPassword, onCancel = viewModel::cancel)
    }
}

@Composable
private fun PasswordDialog(
    request: BiometricSwitchViewModel.PasswordRequest,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(Res.string.aviv_password)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.aviv_biometric_enter_password, request.email))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it.trim() },
                    label = { Text(stringResource(Res.string.aviv_password)) },
                    singleLine = true,
                    enabled = !request.isChecking,
                    isError = request.error != null,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onSubmit(password) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (request.isChecking) LinearProgressIndicator(Modifier.fillMaxWidth())
                request.error?.let {
                    Text(
                        text = when {
                            it is ShellError.Api && it.exception is TdeiAuthException.InvalidCredentials ->
                                stringResource(Res.string.aviv_biometric_wrong_password)
                            it is ShellError.BiometricFailed && it.message == null ->
                                stringResource(Res.string.aviv_biometric_save_failed)
                            else -> errorText(it)
                        },
                        color = MaterialTheme.colors.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSubmit(password) }, enabled = password.isNotEmpty() && !request.isChecking) {
                Text(stringResource(Res.string.aviv_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(Res.string.aviv_cancel)) }
        },
    )
}
