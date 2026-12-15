package de.westnordost.streetcomplete.aviv.shell

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import de.westnordost.streetcomplete.BuildConfig
import de.westnordost.streetcomplete.aviv.auth.TdeiAuthException
import de.westnordost.streetcomplete.aviv.auth.biometric.BiometricKind
import de.westnordost.streetcomplete.aviv.auth.biometric.biometricIcon
import de.westnordost.streetcomplete.aviv.auth.biometric.biometricLoginText
import de.westnordost.streetcomplete.aviv.auth.biometric.biometricOfferText
import de.westnordost.streetcomplete.aviv.auth.isLoginLink
import de.westnordost.streetcomplete.aviv.theme.AvivMaterial3Theme
import de.westnordost.streetcomplete.aviv.theme.proximaNovaFontFamily
import de.westnordost.streetcomplete.aviv.ui.AvivProfileScreen
import de.westnordost.streetcomplete.aviv.ui.InitialsAvatar
import de.westnordost.streetcomplete.aviv.update.AppUpdate
import de.westnordost.streetcomplete.aviv.workspace.Environment
import de.westnordost.streetcomplete.aviv.workspace.Workspace
import de.westnordost.streetcomplete.resources.*
import de.westnordost.streetcomplete.screens.settings.SettingsViewModel
import de.westnordost.streetcomplete.ui.common.NonPredictiveBackHandler
import de.westnordost.streetcomplete.ui.common.ToastPopup
import de.westnordost.streetcomplete.ui.common.dialogs.InfoDialog
import de.westnordost.streetcomplete.util.locale.LocalDateFormatter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.maplibre.compose.location.LocationEvent
import org.maplibre.compose.location.LocationPermission
import org.maplibre.compose.location.rememberDefaultLocationProvider
import kotlin.time.Instant
import androidx.compose.material.Text as Material2Text

/** The app shell: shows the login or the workspace list in front of upstream's app ([content])
 *  until the user is logged in and a workspace is open. Replaces the old app's WorkSpaceActivity.
 *  The login and the workspace list look exactly like the old app's (Material 3, its layout).
 *
 *  [uri] is the link the app was opened with: login links are handled here, others are passed on to
 *  [content]. */
@Composable
fun AvivShell(
    uri: String?,
    onConsumedUri: () -> Unit,
    viewModel: AvivShellViewModel = koinViewModel(),
    content: @Composable (uri: String?) -> Unit,
) {
    val loginLink = uri?.takeIf { isLoginLink(it) }
    LaunchedEffect(loginLink) {
        if (loginLink != null) {
            viewModel.openLoginLink(loginLink)
            onConsumedUri()
        }
    }

    // the user may come back from enrolling a fingerprint in the device's settings
    // and the force update config is checked each time the app comes to the foreground (like
    // GoInfoGame-iOS), so an update the user left for does not let them go on
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshBiometricAvailability()
        viewModel.checkForAppUpdate()
    }

    val screen by viewModel.screen.collectAsState()
    val isSessionExpiredShown by viewModel.isSessionExpiredShown.collectAsState()
    val isProfileShown by viewModel.isProfileShown.collectAsState()
    val isSwitchingAccount by viewModel.isSwitchingAccount.collectAsState()
    val isCheckingLoginLink by viewModel.isCheckingLoginLink.collectAsState()
    val switchAccountError by viewModel.switchAccountError.collectAsState()
    val biometricOffer by viewModel.biometricOffer.collectAsState()
    val biometricSaveError by viewModel.biometricSaveError.collectAsState()

    when (screen) {
        // like the old app, location permission (and location turned on) first; in the main
        // screen, upstream's own handling takes over
        ShellScreen.Login -> AvivMaterial3Theme { LocationGate { LoginScreen(viewModel) } }
        ShellScreen.WorkspaceList -> AvivMaterial3Theme {
            LocationGate {
                if (isProfileShown) {
                    NonPredictiveBackHandler { viewModel.hideProfile() }
                    AvivProfileScreen(
                        viewModel = koinViewModel<SettingsViewModel>(),
                        onClickShowQuestForms = null,
                        onClickBack = viewModel::hideProfile,
                    )
                } else {
                    WorkspaceListScreen(viewModel)
                }
            }
        }
        ShellScreen.Main -> content(uri.takeIf { loginLink == null })
    }

    if (isSwitchingAccount || isCheckingLoginLink) {
        // not dismissable: the app restarts with the new account, or an error is shown
        Dialog(onDismissRequest = {}) {
            AvivMaterial3Theme {
                Surface(shape = MaterialTheme.shapes.large) {
                    Row(
                        modifier = Modifier.padding(24.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator()
                        Text(stringResource(
                            if (isSwitchingAccount) Res.string.aviv_switching_account
                            else Res.string.aviv_checking_login_link
                        ))
                    }
                }
            }
        }
    }

    switchAccountError?.let { error ->
        InfoDialog(
            onDismissRequest = viewModel::consumeSwitchAccountError,
            title = { Material2Text(stringResource(Res.string.aviv_switch_account_failed_title)) },
            text = { Material2Text(
                errorText(error) + "\n\n" + stringResource(Res.string.aviv_switch_account_failed_message)
            ) },
        )
    }

    biometricOffer?.let { offer ->
        AvivMaterial3Theme {
            BiometricOfferDialog(
                kind = offer.kind,
                onAccept = viewModel::acceptBiometricOffer,
                onDecline = viewModel::declineBiometricOffer,
            )
        }
    }

    biometricSaveError?.let { error ->
        InfoDialog(
            onDismissRequest = viewModel::consumeBiometricSaveError,
            text = { Material2Text(error.message ?: stringResource(Res.string.aviv_biometric_save_failed)) },
        )
    }

    if (isSessionExpiredShown) {
        InfoDialog(
            onDismissRequest = viewModel::consumeSessionExpired,
            title = { Material2Text(stringResource(Res.string.aviv_session_expired_title)) },
            text = { Material2Text(stringResource(Res.string.aviv_error_session_expired)) },
        )
    }

    // last, so that it is in front of everything else
    val appUpdate by viewModel.appUpdate.collectAsState()
    if (appUpdate != AppUpdate.None) {
        val uriHandler = LocalUriHandler.current
        AvivMaterial3Theme {
            AppUpdateDialog(
                isRequired = appUpdate == AppUpdate.Required,
                onUpdate = {
                    try {
                        uriHandler.openUri(viewModel.updateUrl)
                    } catch (e: Exception) {
                        // no app to open the link with: the dialog stays
                    }
                    if (appUpdate == AppUpdate.Optional) viewModel.dismissOptionalUpdate()
                },
                onLater = viewModel::dismissOptionalUpdate,
            )
        }
    }
}

/** The force update (GoInfoGame-iOS' ForceUpdateViewModifier). Only the buttons close it; a
 *  required update can't be closed at all: it stays while the app is open. */
@Composable
private fun AppUpdateDialog(isRequired: Boolean, onUpdate: () -> Unit, onLater: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        title = {
            Text(stringResource(
                if (isRequired) Res.string.aviv_update_required_title else Res.string.aviv_update_available_title
            ))
        },
        text = {
            Text(stringResource(
                if (isRequired) Res.string.aviv_update_required_message else Res.string.aviv_update_available_message
            ))
        },
        confirmButton = {
            Button(onClick = onUpdate) { Text(stringResource(Res.string.aviv_update)) }
        },
        dismissButton = if (isRequired) null else {
            { TextButton(onClick = onLater) { Text(stringResource(Res.string.aviv_update_later)) } }
        },
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    )
}

/* ---------------------------------------- login ---------------------------------------------- */

/** Shown after logging in with a password, in front of the workspace list */
@Composable
private fun BiometricOfferDialog(kind: BiometricKind, onAccept: () -> Unit, onDecline: () -> Unit) {
    AlertDialog(
        // only the buttons are an answer: "not now" is remembered, so it must not be accidental
        onDismissRequest = {},
        icon = { Icon(biometricIcon(kind), null, Modifier.size(32.dp)) },
        title = { Text(biometricOfferText(kind)) },
        text = { Text(stringResource(Res.string.aviv_save_credentials_message)) },
        confirmButton = {
            Button(onClick = onAccept) { Text(stringResource(Res.string.aviv_biometric_offer_enable)) }
        },
        dismissButton = {
            TextButton(onClick = onDecline) { Text(stringResource(Res.string.aviv_biometric_offer_not_now)) }
        },
    )
}

/** The old app's LoginScreen + LoginCard */
@Composable
private fun LoginScreen(viewModel: AvivShellViewModel) {
    val isLoggingIn by viewModel.isLoggingIn.collectAsState()
    val error by viewModel.loginError.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val errorText = error?.let { errorText(it) }

    Surface(Modifier.fillMaxSize()) {
        // like the old app: only the navigation bar is kept clear here; the header, the form and
        // the version each get the status bar height as top padding (its Scaffold's innerPadding)
        Box(Modifier.fillMaxSize().windowInsetsPadding(
            WindowInsets.navigationBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
        )) {
            LoginCard(viewModel)

            if (isLoggingIn) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = MaterialTheme.colorScheme.secondary,
                )
            }

            if (errorText != null) {
                LaunchedEffect(snackbarHostState, errorText) {
                    snackbarHostState.showSnackbar(
                        errorText,
                        duration = SnackbarDuration.Indefinite,
                        withDismissAction = true,
                    )
                    viewModel.consumeLoginError()
                }
            }
            SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun LoginCard(viewModel: AvivShellViewModel) {
    val environment by viewModel.environment.collectAsState()
    val debugMode by viewModel.debugMode.collectAsState()
    val savedLoginKind by viewModel.savedLoginKind.collectAsState()
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    val focusManager = LocalFocusManager.current
    val uriHandler = LocalUriHandler.current
    val statusBarPadding = Modifier.padding(WindowInsets.statusBars.asPaddingValues())
    val screenDescription = stringResource(Res.string.aviv_login_screen_description)
    val enterEmailAndPassword = stringResource(Res.string.aviv_enter_email_and_password)
    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedLabelColor = MaterialTheme.colorScheme.onSurface,
        unfocusedLabelColor = MaterialTheme.colorScheme.onSurface,
        focusedTextColor = MaterialTheme.colorScheme.onSurface,
        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    )

    Column(
        verticalArrangement = Arrangement.SpaceEvenly,
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = { focusManager.clearFocus() },
            ),
    ) {
        // header: logo + word mark
        Column(
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = statusBarPadding
                .fillMaxWidth()
                .weight(0.3f)
                .clearAndSetSemantics {}
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Row(Modifier.padding(all = 32.dp)) {
                Image(
                    painter = painterResource(Res.drawable.aviv_logo),
                    contentDescription = null,
                    modifier = Modifier
                        .padding(bottom = 16.dp, end = 16.dp)
                        .size(100.dp)
                        .clip(CircleShape),
                    contentScale = ContentScale.Fit,
                )
                Column(Modifier.padding(bottom = 16.dp)) {
                    Text(
                        text = "AVIV",
                        style = MaterialTheme.typography.displayMedium,
                        fontWeight = FontWeight.Bold,
                        fontFamily = proximaNovaFontFamily(),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "ScoutRoute",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        fontFamily = proximaNovaFontFamily(),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = statusBarPadding
                .weight(0.7f)
                .fillMaxWidth()
                .imePadding(),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 36.dp)
                    .semantics { contentDescription = screenDescription },
            ) {
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it.trim() },
                    label = { Text(stringResource(Res.string.aviv_email), color = MaterialTheme.colorScheme.onSurface) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    colors = textFieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it.trim() },
                    label = { Text(stringResource(Res.string.aviv_password), color = MaterialTheme.colorScheme.onSurface) },
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                painter = painterResource(
                                    if (passwordVisible) Res.drawable.ic_aviv_visibility_24
                                    else Res.drawable.ic_aviv_visibility_off_24
                                ),
                                contentDescription = stringResource(Res.string.aviv_toggle_password_visibility),
                            )
                        }
                    },
                    colors = textFieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (debugMode) {
                    EnvironmentDropdownMenu(environment, onSelect = { viewModel.environment.value = it })
                }
                Spacer(Modifier.height(8.dp))

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = {
                            if (email.isEmpty() || password.isEmpty()) {
                                toast = enterEmailAndPassword
                            } else {
                                viewModel.logIn(email, password)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(Res.string.aviv_login),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                    savedLoginKind?.let { kind ->
                        OutlinedButton(
                            onClick = {
                                focusManager.clearFocus()
                                viewModel.logInWithBiometrics()
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(biometricIcon(kind), null, Modifier.size(24.dp))
                            Text(
                                text = biometricLoginText(kind),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        TextButton(onClick = { uriHandler.openUri(environment.tdeiWebUrl + "/ForgotPassword") }) {
                            Text(
                                text = stringResource(Res.string.aviv_forgot_password),
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                UserInfoLinks(onToast = { toast = it })
                Spacer(Modifier.weight(1f))
            }

            DebugModeAndVersion(
                debugMode = debugMode,
                onSetDebugMode = viewModel::setDebugMode,
                modifier = statusBarPadding,
            )
        }
    }

    toast?.let { ToastPopup(onDismissRequest = { toast = null }, text = it) }
}

/** The old app's UserInfoComponent: "I'm a new user", "Questions? Contact Us", AccessMap */
@Composable
private fun UserInfoLinks(onToast: (String) -> Unit) {
    val uriHandler = LocalUriHandler.current
    val noEmailApp = stringResource(Res.string.aviv_no_email_app)
    val linkStyle = MaterialTheme.typography.bodyLarge.copy(
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
    )
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = stringResource(Res.string.aviv_new_user),
            style = linkStyle,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clickable { uriHandler.openUri(NEW_USER_URL) },
        )
        Text(
            text = stringResource(Res.string.aviv_contact_us),
            style = linkStyle,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clickable {
                    try {
                        uriHandler.openUri("mailto:$HELPDESK_EMAIL")
                    } catch (e: Exception) {
                        onToast(noEmailApp)
                    }
                }
                .padding(top = 16.dp),
        )
        Text(
            text = stringResource(Res.string.aviv_accessmap_route),
            style = linkStyle,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clickable { uriHandler.openUri(ACCESSMAP_URL) },
        )
    }
}

/** The old app's DebuggableBuild: "Exit debug mode" and the version, which enables debug mode
 *  when tapped 7 times */
@Composable
private fun DebugModeAndVersion(
    debugMode: Boolean,
    onSetDebugMode: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showDialog by remember { mutableStateOf(false) }
    var clickCount by remember { mutableIntStateOf(0) }
    val versionText = stringResource(Res.string.aviv_version, BuildConfig.VERSION_NAME)

    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (debugMode) {
                Text(
                    text = stringResource(Res.string.aviv_exit_debug_mode),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(8.dp).clickable { showDialog = true },
                )
            }
            Text(
                text = versionText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .padding(8.dp)
                    // plain text for screen readers: the 7 taps are a hidden debug trigger
                    .clearAndSetSemantics { contentDescription = versionText }
                    .clickable {
                        clickCount++
                        if (clickCount == 7) showDialog = true
                    },
            )
        }
    }

    if (showDialog) {
        val enable = !debugMode
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(if (enable) Res.string.aviv_enable_debug_mode else Res.string.aviv_disable_debug_mode)) },
            text = { Text(stringResource(if (enable) Res.string.aviv_enable_debug_mode_message else Res.string.aviv_disable_debug_mode_message)) },
            confirmButton = {
                Button(onClick = {
                    onSetDebugMode(enable)
                    clickCount = 0
                    showDialog = false
                }) { Text(stringResource(Res.string.aviv_confirm)) }
            },
            dismissButton = {
                Button(onClick = {
                    clickCount = 0
                    showDialog = false
                }) { Text(stringResource(Res.string.aviv_cancel)) }
            },
        )
    }
}

@Composable
private fun EnvironmentDropdownMenu(selected: Environment, onSelect: (Environment) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        Row {
            OutlinedButton(
                onClick = { expanded = true },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) {
                Text(stringResource(Res.string.aviv_environment_value, selected.name))
                Spacer(Modifier.padding(horizontal = 8.dp))
                Icon(painterResource(Res.drawable.ic_arrow_drop_down_24), contentDescription = null)
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            offset = DpOffset(x = 300.dp, y = 0.dp),
        ) {
            Environment.entries.forEach { environment ->
                DropdownMenuItem(
                    text = { Text(environment.name) },
                    onClick = {
                        onSelect(environment)
                        expanded = false
                    },
                )
            }
        }
    }
}

/* ------------------------------------- workspace list ---------------------------------------- */

/** The old app's WorkSpaceListScreen */
@Composable
private fun WorkspaceListScreen(viewModel: AvivShellViewModel) {
    val state by viewModel.workspaces.collectAsState()
    val openingId by viewModel.openingWorkspaceId.collectAsState()
    val openError by viewModel.openWorkspaceError.collectAsState()
    val projectGroupsError by viewModel.projectGroupsError.collectAsState()
    val session by viewModel.currentSession.collectAsState()
    val locationProvider = rememberDefaultLocationProvider()
    val permission by locationProvider.permission.collectAsState()
    var locationRequest by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }
    var lastOpened by remember { mutableStateOf<Workspace?>(null) }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedProjectGroup by rememberSaveable { mutableStateOf<String?>(null) }

    val refresh = { if (!viewModel.refreshWorkspaces()) locationRequest++ }

    if (viewModel.canDismissWorkspaceList) {
        NonPredictiveBackHandler { viewModel.dismissWorkspaceList() }
    }

    // the user's position, to find workspaces nearby
    if (permission is LocationPermission.Granted) {
        LaunchedEffect(locationRequest) {
            if (state !is WorkspacesState.WaitingForLocation && locationRequest == 0) return@LaunchedEffect
            viewModel.workspaces.value = WorkspacesState.WaitingForLocation
            val update = locationProvider.updates().filterIsInstance<LocationEvent.Update>().first()
            val position = update.measurement.position
            viewModel.loadWorkspaces(position.latitude, position.longitude)
        }
    }

    val loaded = state as? WorkspacesState.Loaded
    val hasWorkspaces = !loaded?.workspaces.isNullOrEmpty()

    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
            // the toolbar (and its avatar → profile → logout) stays in every state
            Column(Modifier.fillMaxSize()) {
                WorkspaceToolbar(
                    userName = session?.let { it.userName ?: it.email },
                    onProfileClick = viewModel::showProfile,
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                    showSearch = hasWorkspaces,
                )
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        permission is LocationPermission.NotGranted || permission is LocationPermission.NotDetermined ->
                            CenteredMessage(
                                text = stringResource(Res.string.aviv_location_needed),
                                buttonText = stringResource(Res.string.aviv_grant_location),
                                onClick = locationProvider::requestPermission,
                            )
                        else -> when (val s = state) {
                            is WorkspacesState.Loaded ->
                                if (s.workspaces.isEmpty()) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = stringResource(Res.string.aviv_no_workspaces_in_area),
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                    }
                                } else {
                                    val projectGroups = remember(s.workspaces) {
                                        s.workspaces.mapNotNull { it.tdeiProjectGroupId }.distinct().sorted()
                                    }
                                    val visible = remember(s.workspaces, selectedProjectGroup, searchQuery) {
                                        s.workspaces
                                            .filter { selectedProjectGroup == null || it.tdeiProjectGroupId == selectedProjectGroup }
                                            .filter { searchQuery.isBlank() || it.title.contains(searchQuery, ignoreCase = true) }
                                    }
                                    Column(Modifier.fillMaxSize().padding(16.dp)) {
                                        WorkspaceList(
                                            items = visible,
                                            onClick = {
                                                lastOpened = it
                                                viewModel.openWorkspace(it)
                                            },
                                            onRefresh = refresh,
                                            projectGroups = projectGroups,
                                            projectGroupNames = s.projectGroupNames,
                                            selectedProjectGroup = selectedProjectGroup,
                                            onProjectGroupSelected = { selectedProjectGroup = it },
                                        )
                                    }
                                }
                            is WorkspacesState.Failed ->
                                CenteredMessage(errorText(s.error), stringResource(Res.string.aviv_retry), onClick = refresh)
                            WorkspacesState.WaitingForLocation, WorkspacesState.Loading -> Unit
                        }
                    }
                }
            }

            // same order as the old app: opening a workspace, loading (project groups first)
            when {
                openingId != null ->
                    CircularProgressWithText(stringResource(Res.string.aviv_loading_workspace_details))
                state is WorkspacesState.Loading ->
                    CircularProgressWithText(stringResource(Res.string.aviv_loading_project_groups))
                state is WorkspacesState.WaitingForLocation && permission is LocationPermission.Granted ->
                    CircularProgressWithText(stringResource(Res.string.aviv_getting_location))
            }

            val snackbarError = openError ?: projectGroupsError
            if (snackbarError != null) {
                val message = stringResource(Res.string.aviv_error_message, errorText(snackbarError))
                val retryLabel = stringResource(Res.string.aviv_retry)
                LaunchedEffect(snackbarHostState, snackbarError) {
                    val result = snackbarHostState.showSnackbar(message, actionLabel = retryLabel)
                    if (openError != null) {
                        viewModel.consumeOpenWorkspaceError()
                        if (result == SnackbarResult.ActionPerformed) lastOpened?.let { viewModel.openWorkspace(it) }
                    } else {
                        viewModel.consumeProjectGroupsError()
                        if (result == SnackbarResult.ActionPerformed) refresh()
                    }
                }
            }
            SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** The old app's WorkspaceToolbar: avatar, "AVIV ScoutRoute" word mark, search */
@Composable
private fun WorkspaceToolbar(
    userName: String?,
    onProfileClick: () -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    showSearch: Boolean,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(expanded) {
        if (expanded) focusRequester.requestFocus()
    }
    // nothing to search (empty / loading / error): back to the plain word mark
    LaunchedEffect(showSearch) {
        if (!showSearch) expanded = false
    }
    val profileDescription = stringResource(Res.string.aviv_navigate_to_profile)

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 20.dp),
        ) {
            InitialsAvatar(
                name = userName,
                size = 48.dp,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onProfileClick() }
                    .semantics { contentDescription = profileDescription },
            )

            if (showSearch && expanded) {
                TextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = {
                        Text(stringResource(Res.string.aviv_search_workspaces), style = MaterialTheme.typography.titleMedium)
                    },
                    textStyle = MaterialTheme.typography.titleMedium,
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        unfocusedContainerColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(start = 16.dp)
                        .focusRequester(focusRequester),
                )
            } else {
                val titleStyle = MaterialTheme.typography.headlineSmall
                val scoutRouteSize = (MaterialTheme.typography.titleLarge.fontSize.value / titleStyle.fontSize.value).em
                // one line, shrinking to fit on narrow screens / large font scales
                BasicText(
                    text = buildAnnotatedString {
                        append("AVIV")
                        withStyle(SpanStyle(fontSize = scoutRouteSize)) { append(" ScoutRoute") }
                    },
                    style = titleStyle.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = proximaNovaFontFamily(),
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = titleStyle.fontSize),
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 16.dp)
                        .clearAndSetSemantics {},
                )
            }

            if (showSearch) {
                IconButton(
                    onClick = {
                        if (expanded) {
                            expanded = false
                            onSearchQueryChange("")
                        } else {
                            expanded = true
                        }
                    },
                    modifier = Modifier.size(52.dp),
                ) {
                    Icon(
                        painter = painterResource(if (expanded) Res.drawable.ic_aviv_close_24 else Res.drawable.ic_search_24),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        contentDescription = stringResource(
                            if (expanded) Res.string.aviv_close_search else Res.string.aviv_search_workspaces
                        ),
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkspaceList(
    items: List<Workspace>,
    onClick: (Workspace) -> Unit,
    onRefresh: () -> Unit,
    projectGroups: List<String>,
    projectGroupNames: Map<String, String>,
    selectedProjectGroup: String?,
    onProjectGroupSelected: (String?) -> Unit,
) {
    // like the old app: the pull indicator goes away at once, the loading text shows instead
    PullToRefreshBox(
        isRefreshing = false,
        onRefresh = onRefresh,
        state = rememberPullToRefreshState(),
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxSize()) {
            Text(
                text = stringResource(Res.string.aviv_select_workspace_to_continue),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(8.dp),
            )
            if (projectGroups.isNotEmpty()) {
                ProjectGroupFilter(
                    projectGroups = projectGroups,
                    projectGroupNames = projectGroupNames,
                    selectedProjectGroup = selectedProjectGroup,
                    onProjectGroupSelected = onProjectGroupSelected,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            if (items.isEmpty()) {
                Text(
                    text = stringResource(Res.string.aviv_nothing_found),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 32.dp),
                )
            } else {
                LazyColumn {
                    items(items = items, key = { it.id }) { workspace ->
                        WorkspaceListItem(workspace, onClick)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProjectGroupFilter(
    projectGroups: List<String>,
    projectGroupNames: Map<String, String>,
    selectedProjectGroup: String?,
    onProjectGroupSelected: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val all = stringResource(Res.string.aviv_all)
    Column(modifier.fillMaxWidth()) {
        Text(
            text = stringResource(Res.string.aviv_filter_by_project_group),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        var expanded by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth()
                    .clip(OutlinedTextFieldDefaults.shape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, OutlinedTextFieldDefaults.shape)
                    .padding(16.dp),
            ) {
                Text(
                    text = selectedProjectGroup?.let { projectGroupNames[it] ?: it } ?: all,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.size(8.dp))
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            }
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem(
                    text = { Text(all) },
                    onClick = {
                        onProjectGroupSelected(null)
                        expanded = false
                    },
                )
                projectGroups.forEach { group ->
                    DropdownMenuItem(
                        text = { Text(projectGroupNames[group] ?: group) },
                        onClick = {
                            onProjectGroupSelected(group)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkspaceListItem(workspace: Workspace, onClick: (Workspace) -> Unit) {
    val created = formatWorkspaceCreatedAt(workspace.createdAt) ?: stringResource(Res.string.aviv_date_unknown)
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .padding(vertical = 4.dp)
            .fillMaxWidth()
            .clickable { onClick(workspace) },
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = workspace.title,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            Text(
                text = stringResource(Res.string.aviv_workspace_created, created),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** e.g. "Dec 7, 2026" in the user's time zone. The server sends ISO times with or without an
 *  offset; one without is UTC (like the old app). null if missing, the raw text if unparseable. */
@Composable
private fun formatWorkspaceCreatedAt(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val formatter = remember { LocalDateFormatter() }
    val instant = try {
        Instant.parse(raw)
    } catch (e: IllegalArgumentException) {
        try {
            LocalDateTime.parse(raw).toInstant(TimeZone.UTC)
        } catch (e: IllegalArgumentException) {
            null
        }
    }
    return instant?.let { formatter.format(it.toLocalDateTime(TimeZone.currentSystemDefault()).date) } ?: raw
}

@Composable
private fun CircularProgressWithText(text: String) {
    Column(
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize(),
    ) {
        CircularProgressIndicator(Modifier.size(30.dp), color = MaterialTheme.colorScheme.secondary)
        Spacer(Modifier.size(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.secondary,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** A message with a button in the middle (errors with "Retry", location permission) */
@Composable
private fun CenteredMessage(text: String, buttonText: String, onClick: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
            Button(onClick = onClick, modifier = Modifier.padding(top = 16.dp)) {
                Text(buttonText)
            }
        }
    }
}

@Composable
internal fun errorText(error: ShellError): String = when (error) {
    is ShellError.BiometricFailed -> error.message ?: stringResource(Res.string.aviv_biometric_failed)
    ShellError.BiometricInvalidated -> stringResource(Res.string.aviv_biometric_invalidated)
    ShellError.SavedPasswordRejected -> stringResource(Res.string.aviv_biometric_password_rejected)
    ShellError.NoLongForm -> stringResource(Res.string.aviv_workspace_no_long_form)
    ShellError.InvalidLoginLink -> stringResource(Res.string.aviv_error_invalid_login_link)
    ShellError.LoginLinkFailed -> stringResource(Res.string.aviv_error_login_link_failed)
    is ShellError.Api -> when (val e = error.exception) {
        is TdeiAuthException.InvalidCredentials -> stringResource(Res.string.aviv_error_invalid_credentials)
        is TdeiAuthException.NoConnection -> stringResource(Res.string.aviv_error_no_connection)
        is TdeiAuthException.Unavailable -> stringResource(Res.string.aviv_error_unavailable)
        is TdeiAuthException.UnexpectedResponse -> stringResource(Res.string.aviv_error_unexpected_response)
        is TdeiAuthException.Rejected -> stringResource(Res.string.aviv_error_session_expired)
        is TdeiAuthException.HttpError -> when (e.status) {
            403 -> stringResource(Res.string.aviv_error_forbidden)
            404 -> stringResource(Res.string.aviv_error_not_found)
            else -> stringResource(Res.string.aviv_error_generic, e.status)
        }
    }
}

private const val NEW_USER_URL = "http://tinyurl.com/OTP2026Walk"
private const val HELPDESK_EMAIL = "helpdesk@tdei.us"
private const val ACCESSMAP_URL =
    "https://www.accessmap.app/dir?wp=-122.3346457_47.6059712%27-122.3310313_47.6062336&region=wa.seattle&lon=-122.3331631&lat=47.6070952&z=15.6&sa=1&mu=0.12&md=0.15&ab=1&aps=0"
