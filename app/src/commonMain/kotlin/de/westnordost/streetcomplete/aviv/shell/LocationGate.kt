package de.westnordost.streetcomplete.aviv.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import de.westnordost.streetcomplete.resources.*
import org.jetbrains.compose.resources.stringResource
import org.maplibre.compose.location.LocationEvent
import org.maplibre.compose.location.LocationPermission
import org.maplibre.compose.location.LocationUnavailableReason
import org.maplibre.compose.location.rememberDefaultLocationProvider
import org.maplibre.compose.location.rememberSystemSettingsLauncher

/** As the old app's WorkSpaceActivity + PermissionHandler: before anything else, the app asks for
 *  the location permission (once per app start, on its own) and, if it is refused, shows "Access
 *  denied" with a button to ask again or, if the system doesn't ask any more, to open the app's
 *  settings. With location turned off, it asks to turn it on (on Android with a button to the
 *  location settings; iOS has none, so it says where to find it). Checked again
 *  whenever the app comes back to the foreground. Material 3 (call inside AvivMaterial3Theme). */
@Composable
fun LocationGate(content: @Composable () -> Unit) {
    val locationProvider = rememberDefaultLocationProvider()
    val settingsLauncher = rememberSystemSettingsLauncher()
    val permission by locationProvider.permission.collectAsState()
    var askedOnStart by rememberSaveable { mutableStateOf(false) }
    // while the system dialog asked for on start is up: until the permission changes or the app is
    // active again (on iOS, "not asked yet" is a NotGranted too, so Access denied would show behind it)
    var waitingForAnswer by remember { mutableStateOf(false) }
    var askedFrom by remember { mutableStateOf<LocationPermission?>(null) }
    var servicesDisabled by remember { mutableStateOf(false) }
    var resumeCount by remember { mutableIntStateOf(0) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        resumeCount++
        waitingForAnswer = false
    }

    // ask by itself once per app start, like the old app
    LaunchedEffect(permission) {
        val p = permission
        val canAsk = p is LocationPermission.NotDetermined ||
            (p is LocationPermission.NotGranted && p.canRequest != false)
        if (!askedOnStart && canAsk) {
            askedOnStart = true
            askedFrom = p
            waitingForAnswer = true
            locationProvider.requestPermission()
        }
    }

    // whether location is turned off: from the location updates, restarted on each resume as the
    // updates may end when location is unavailable. Also without the permission: iOS reports the
    // permission as denied while location services are off, the updates tell the two apart
    LaunchedEffect(resumeCount, permission) {
        locationProvider.updates().collect { event ->
            servicesDisabled = event is LocationEvent.Unavailable &&
                event.reason == LocationUnavailableReason.ServicesDisabled
        }
    }

    val p = permission
    when {
        servicesDisabled && p !is LocationPermission.NotDetermined ->
            LocationServicesOff(
                onEnable = settingsLauncher::openLocationServicesSettings,
                canEnable = settingsLauncher.canOpenLocationServicesSettings,
            )
        p is LocationPermission.Granted -> content()
        p is LocationPermission.NotGranted && !(waitingForAnswer && p == askedFrom) ->
            AccessDenied(onGrant = {
                if (p.canRequest == false) {
                    if (settingsLauncher.canOpenApplicationSettings) settingsLauncher.openApplicationSettings()
                } else {
                    locationProvider.requestPermission()
                }
            })
        // not decided yet / while the system asks
        else -> Surface(Modifier.fillMaxSize()) {}
    }
}

/** The old app's PermissionHandler rationale */
@Composable
private fun AccessDenied(onGrant: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(32.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(Res.string.aviv_access_denied),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.padding(vertical = 4.dp))
            Text(
                text = "1) " + stringResource(Res.string.aviv_location_rationale),
                modifier = Modifier.padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.padding(vertical = 4.dp))
            Button(
                onClick = onGrant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
            ) {
                Text(stringResource(Res.string.aviv_grant_permission), Modifier.padding(vertical = 4.dp))
            }
        }
    }
}

/** The old app's ShowLocationEnableUI */
@Composable
private fun LocationServicesOff(onEnable: () -> Unit, canEnable: Boolean) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Text(
                text = stringResource(Res.string.aviv_location_services_off, stringResource(Res.string.aviv_app_name)),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = TextStyle(fontSize = 20.sp)
            )
            if (canEnable) {
                Button(onClick = onEnable) {
                    Text(stringResource(Res.string.aviv_enable_location))
                }
            } else {
                // iOS: no app may open the Location Services settings
                Text(
                    text = stringResource(Res.string.aviv_location_services_off_hint),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}
