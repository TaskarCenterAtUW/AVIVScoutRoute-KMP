package de.westnordost.streetcomplete.aviv.shell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.Card
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.ContentAlpha
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.material.IconButton
import androidx.compose.material.LocalContentAlpha
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.westnordost.streetcomplete.aviv.auth.TdeiAuthException
import de.westnordost.streetcomplete.aviv.workspace.Environment
import de.westnordost.streetcomplete.aviv.workspace.Workspace
import de.westnordost.streetcomplete.resources.*
import de.westnordost.streetcomplete.ui.common.BackIcon
import de.westnordost.streetcomplete.ui.common.TextField2
import de.westnordost.streetcomplete.ui.common.dialogs.InfoDialog
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.qualifier.named
import org.maplibre.compose.location.LocationEvent
import org.maplibre.compose.location.LocationPermission
import org.maplibre.compose.location.rememberDefaultLocationProvider

/** The app shell: shows the login or the workspace list in front of upstream's app ([content])
 *  until the user is logged in and a workspace is open. Replaces the old app's WorkSpaceActivity. */
@Composable
fun AvivShell(
    viewModel: AvivShellViewModel = koinViewModel(),
    content: @Composable () -> Unit,
) {
    val screen by viewModel.screen.collectAsState()
    val sessionExpired by viewModel.sessionExpired.collectAsState(initial = null)

    when (screen) {
        ShellScreen.Login -> LoginScreen(viewModel)
        ShellScreen.WorkspaceList -> WorkspaceListScreen(viewModel)
        ShellScreen.Main -> content()
    }

    if (sessionExpired != null) {
        InfoDialog(
            onDismissRequest = viewModel::consumeSessionExpired,
            title = { Text(stringResource(Res.string.aviv_session_expired_title)) },
            text = { Text(stringResource(Res.string.aviv_error_session_expired)) },
        )
    }
}

@Composable
private fun LoginScreen(viewModel: AvivShellViewModel) {
    val environment by viewModel.environment.collectAsState()
    val isLoggingIn by viewModel.isLoggingIn.collectAsState()
    val error by viewModel.loginError.collectAsState()
    val showEnvironments: Boolean = koinInject(named("avivDebuggable"))
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    val uriHandler = LocalUriHandler.current
    val canLogIn = !isLoggingIn && username.isNotBlank() && password.isNotBlank()

    Surface(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(32.dp))
            androidx.compose.foundation.Image(
                painter = painterResource(Res.drawable.aviv_logo),
                contentDescription = null,
                modifier = Modifier.size(96.dp),
            )
            Text(
                text = stringResource(Res.string.aviv_app_name),
                style = MaterialTheme.typography.h5,
                modifier = Modifier.semantics { heading() },
            )
            Column(Modifier.widthIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                TextField2(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(stringResource(Res.string.aviv_email)) },
                    singleLine = true,
                    enabled = !isLoggingIn,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                TextField2(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(Res.string.aviv_password)) },
                    singleLine = true,
                    enabled = !isLoggingIn,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (canLogIn) viewModel.logIn(username, password) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (showEnvironments) {
                    EnvironmentSelect(environment, { viewModel.environment.value = it }, enabled = !isLoggingIn)
                }
                error?.let {
                    Text(errorText(it), color = MaterialTheme.colors.error)
                }
                Button(
                    onClick = { viewModel.logIn(username, password) },
                    enabled = canLogIn,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (isLoggingIn) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Text(stringResource(Res.string.aviv_log_in))
                }
                TextButton(
                    onClick = { uriHandler.openUri(environment.tdeiWebUrl + "/ForgotPassword") },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(stringResource(Res.string.aviv_forgot_password))
                }
            }
        }
    }
}

@Composable
private fun EnvironmentSelect(selected: Environment, onSelect: (Environment) -> Unit, enabled: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }, enabled = enabled) {
            Text(stringResource(Res.string.aviv_environment) + ": " + selected.name)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (environment in Environment.entries) {
                DropdownMenuItem(onClick = { onSelect(environment); expanded = false }) {
                    Text(environment.name)
                }
            }
        }
    }
}

@Composable
private fun WorkspaceListScreen(viewModel: AvivShellViewModel) {
    val state by viewModel.workspaces.collectAsState()
    val openingId by viewModel.openingWorkspaceId.collectAsState()
    val openError by viewModel.openWorkspaceError.collectAsState()
    val session by viewModel.currentSession.collectAsState()
    val locationProvider = rememberDefaultLocationProvider()
    val permission by locationProvider.permission.collectAsState()
    var locationRequest by remember { mutableStateOf(0) }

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

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
            TopAppBar(
                title = { Text(stringResource(Res.string.aviv_workspaces)) },
                navigationIcon = if (viewModel.canDismissWorkspaceList) {
                    { IconButton(onClick = viewModel::dismissWorkspaceList) { BackIcon() } }
                } else null,
                actions = {
                    TextButton(onClick = viewModel::logOut) {
                        Text(stringResource(Res.string.aviv_log_out), color = MaterialTheme.colors.onPrimary)
                    }
                },
            )
            session?.let {
                CompositionLocalProvider(LocalContentAlpha provides ContentAlpha.medium) {
                    Text(
                        text = stringResource(Res.string.aviv_logged_in_as, it.userName ?: it.email) +
                            if (it.environment != Environment.PROD) " (${it.environment.name})" else "",
                        style = MaterialTheme.typography.body2,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            openError?.let {
                Text(errorText(it), color = MaterialTheme.colors.error, modifier = Modifier.padding(16.dp))
            }
            Box(Modifier.fillMaxSize()) {
                when {
                    permission is LocationPermission.NotGranted || permission is LocationPermission.NotDetermined ->
                        Message(
                            text = stringResource(Res.string.aviv_location_needed),
                            buttonText = stringResource(Res.string.aviv_grant_location),
                            onClick = locationProvider::requestPermission,
                        )
                    else -> when (val s = state) {
                        WorkspacesState.WaitingForLocation ->
                            Progress(stringResource(Res.string.aviv_getting_location))
                        WorkspacesState.Loading ->
                            Progress(null)
                        is WorkspacesState.Failed ->
                            Message(errorText(s.error), stringResource(Res.string.aviv_retry)) { locationRequest++ }
                        is WorkspacesState.Loaded ->
                            if (s.workspaces.isEmpty()) {
                                Message(stringResource(Res.string.aviv_no_workspaces), stringResource(Res.string.aviv_retry)) { locationRequest++ }
                            } else {
                                WorkspaceList(s.workspaces, openingId, viewModel::openWorkspace)
                            }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkspaceList(workspaces: List<Workspace>, openingId: Long?, onClick: (Workspace) -> Unit) {
    LazyColumn(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(workspaces, key = { it.id }) { workspace ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = openingId == null) { onClick(workspace) },
                elevation = 2.dp,
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(workspace.title, style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.Bold)
                        workspace.createdByName?.let {
                            CompositionLocalProvider(LocalContentAlpha provides ContentAlpha.medium) {
                                Text(it, style = MaterialTheme.typography.body2)
                            }
                        }
                    }
                    if (openingId == workspace.id) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Progress(text: String?) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        if (text != null) {
            Spacer(Modifier.height(16.dp))
            Text(text, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun Message(text: String, buttonText: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onClick) { Text(buttonText) }
    }
}

@Composable
private fun errorText(error: ShellError): String = when (error) {
    ShellError.NoLongForm -> stringResource(Res.string.aviv_workspace_no_long_form)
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
