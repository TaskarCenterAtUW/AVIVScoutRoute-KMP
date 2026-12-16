package de.westnordost.streetcomplete.aviv.ui

import de.westnordost.streetcomplete.aviv.AvivPreferences

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.ContentAlpha
import androidx.compose.material.Divider
import androidx.compose.material.SwitchDefaults
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.Card
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Switch
import androidx.compose.material.Text
import androidx.compose.material.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.westnordost.streetcomplete.ApplicationConstants.DELETE_OLD_DATA_AFTER
import de.westnordost.streetcomplete.ApplicationConstants.REFRESH_DATA_AFTER
import de.westnordost.streetcomplete.BuildConfig
import de.westnordost.streetcomplete.aviv.auth.TdeiLoginController
import de.westnordost.streetcomplete.aviv.auth.biometric.BiometricSwitch
import de.westnordost.streetcomplete.data.preferences.Theme
import de.westnordost.streetcomplete.resources.*
import de.westnordost.streetcomplete.screens.settings.SettingsViewModel
import de.westnordost.streetcomplete.ui.common.BackIcon
import de.westnordost.streetcomplete.ui.common.NextScreenIcon
import de.westnordost.streetcomplete.ui.common.dialogs.ConfirmationDialog
import de.westnordost.streetcomplete.ui.common.settings.Preference
import de.westnordost.streetcomplete.ui.common.settings.Select
import de.westnordost.streetcomplete.util.locale.NumberFormatter
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** "My Profile", the old app's settings screen: the user, preferences, debug, log out, version.
 *  Uses upstream's [SettingsViewModel] for the preferences that upstream has. */
@Composable
fun AvivProfileScreen(
    viewModel: SettingsViewModel,
    /** null: no "Show Quest Forms" entry (the profile opened from the workspace list) */
    onClickShowQuestForms: (() -> Unit)?,
    onClickBack: () -> Unit,
) {
    val loginController: TdeiLoginController = koinInject()
    val session = loginController.session
    val theme by viewModel.theme.collectAsState()
    val keepScreenOn by viewModel.keepScreenOn.collectAsState()
    val showZoomButtons by viewModel.showZoomButtons.collectAsState()
    val avivPreferences: AvivPreferences = koinInject()
    val lowBandwidthMode by avivPreferences.lowBandwidthMode.collectAsState()
    // val simulatePanoramaxUnreachable by avivPreferences.simulatePanoramaxUnreachable.collectAsState()
    var showThemeSelect by remember { mutableStateOf(false) }
    var showDeleteCacheConfirmation by remember { mutableStateOf(false) }

    val headerColor = MaterialTheme.colors.primary.copy(alpha = 0.08f).compositeOver(MaterialTheme.colors.surface)

    Column(Modifier.fillMaxSize()) {
        Surface(color = headerColor) {
            Column(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TopAppBar(
                    title = { Text(stringResource(Res.string.aviv_my_profile)) },
                    navigationIcon = { IconButton(onClick = onClickBack) { BackIcon() } },
                    backgroundColor = headerColor,
                    elevation = 0.dp,
                )
                InitialsAvatar(name = session?.userName ?: session?.email, size = 96.dp)
                Spacer(Modifier.height(16.dp))
                val description = listOfNotNull(session?.email, session?.userName).joinToString(", ")
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    // the description once, not also the email and name it is made of
                    modifier = Modifier.clearAndSetSemantics { contentDescription = description },
                ) {
                    session?.email?.let { Text(it, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
                    session?.userName?.takeIf { it != session.email }?.let {
                        Text(it, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(16.dp)
        ) {
            Card(shape = RoundedCornerShape(16.dp), elevation = 0.dp, backgroundColor = headerColor) {
                Column {
                    SectionTitle(stringResource(Res.string.aviv_preferences).uppercase())
                    Column {
                        BiometricSwitch()
                        SwitchRow(
                            title = stringResource(Res.string.aviv_low_bandwidth),
                            description = stringResource(Res.string.aviv_low_bandwidth_message),
                            checked = lowBandwidthMode,
                            onCheckedChange = { avivPreferences.setLowBandwidthMode(it) },
                        )
                        SwitchRow(
                            title = stringResource(Res.string.pref_title_zoom_buttons),
                            description = stringResource(Res.string.aviv_zoom_buttons_message),
                            checked = showZoomButtons,
                            onCheckedChange = { viewModel.setShowZoomButtons(it) },
                        )
                        SwitchRow(
                            title = stringResource(Res.string.pref_title_keep_screen_on),
                            description = stringResource(Res.string.aviv_keep_screen_on_message),
                            checked = keepScreenOn,
                            onCheckedChange = { viewModel.setKeepScreenOn(it) },
                        )
                        Preference(
                            name = stringResource(Res.string.pref_title_delete_cache),
                            description = stringResource(Res.string.pref_title_delete_cache_summary),
                            onClick = { showDeleteCacheConfirmation = true },
                        )
                        Preference(
                            name = stringResource(Res.string.pref_title_theme_select),
                            onClick = { showThemeSelect = true },
                        ) {
                            Select(
                                items = Theme.entries,
                                selectedItem = theme,
                                onSelected = { viewModel.setTheme(it) },
                                expanded = showThemeSelect,
                                onDismissRequest = { showThemeSelect = false },
                            ) { Text(stringResource(it.title)) }
                        }
                    }
                    // shown whether the debug mode is on or not (user, 2026-12-16). Not on the
                    // workspace list's profile: there are no quest forms to show there
                    if (onClickShowQuestForms != null) {
                        Divider()
                        SectionTitle(stringResource(Res.string.aviv_debug))
                        Preference(name = "Show Quest Forms", onClick = onClickShowQuestForms) {
                            NextScreenIcon()
                        }
                        // Hidden for now (user, 2026-12-16), may be used again: to test answers
                        // whose photo can't be uploaded (skipped, "Photo upload failed"). While
                        // hidden, it is not in effect either (AvivModule).
                        // SwitchRow(
                        //     title = "Simulate Panoramax unreachable",
                        //     description = "Photo uploads fail as if there was no connection to Panoramax. Answers without photos still upload.",
                        //     checked = simulatePanoramaxUnreachable,
                        //     onCheckedChange = { avivPreferences.setSimulatePanoramaxUnreachable(it) },
                        // )
                    }
                    DashedDivider(Modifier.padding(horizontal = 16.dp, vertical = 24.dp))
                    Button(
                        onClick = loginController::logOut,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Icon(painterResource(Res.drawable.ic_aviv_logout_24), null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.aviv_logout_button), fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(24.dp))
                    Text(
                        text = stringResource(Res.string.aviv_version, BuildConfig.VERSION_NAME),
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    if (showDeleteCacheConfirmation) {
        ConfirmationDialog(
            onDismissRequest = { showDeleteCacheConfirmation = false },
            onConfirmed = { viewModel.deleteCache() },
            text = {
                val numberFormatter = NumberFormatter(maxFractionDigits = 1)
                Text(stringResource(
                    Res.string.delete_cache_dialog_message,
                    numberFormatter.format(1.0 * REFRESH_DATA_AFTER / (24 * 60 * 60 * 1000)),
                    numberFormatter.format(1.0 * DELETE_OLD_DATA_AFTER / (24 * 60 * 60 * 1000))
                ))
            },
            confirmButtonText = stringResource(Res.string.delete_confirmation)
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colors.onSurface.copy(alpha = ContentAlpha.medium),
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
    )
}

/** A compact setting with a switch, like in the old app: title, small description, switch */
@Composable
internal fun SwitchRow(title: String, description: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.body1)
            Text(description, style = MaterialTheme.typography.body2)
        }
        Spacer(Modifier.width(16.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colors.primary,
                checkedTrackColor = MaterialTheme.colors.primary,
            ),
        )
    }
}

@Composable
private fun DashedDivider(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colors.onSurface.copy(alpha = 0.3f)
    Canvas(modifier.fillMaxWidth().height(1.dp)) {
        drawLine(
            color = color,
            start = Offset(0f, 0f),
            end = Offset(size.width, 0f),
            strokeWidth = size.height,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)),
        )
    }
}

private val Theme.title: StringResource get() = when (this) {
    Theme.LIGHT -> Res.string.theme_light
    Theme.DARK -> Res.string.theme_dark
    Theme.SYSTEM -> Res.string.theme_system_default
}
