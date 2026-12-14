package de.westnordost.streetcomplete.aviv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Checkbox
import androidx.compose.material.CheckboxDefaults
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.ContentAlpha
import androidx.compose.material.Divider
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.LocalContentAlpha
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import de.westnordost.streetcomplete.data.visiblequests.QuestsHiddenController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.westnordost.streetcomplete.aviv.auth.TdeiLoginController
import de.westnordost.streetcomplete.aviv.imagery.Imagery
import de.westnordost.streetcomplete.aviv.imagery.ImageryListSheet
import de.westnordost.streetcomplete.aviv.imagery.SelectedImageryController
import de.westnordost.streetcomplete.aviv.imagery.availableAt
import de.westnordost.streetcomplete.aviv.imagery.parseImageryList
import de.westnordost.streetcomplete.aviv.shell.AvivShellNavigator
import de.westnordost.streetcomplete.aviv.workspace.CurrentWorkspaceStore
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceDetailsStore
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import de.westnordost.streetcomplete.data.quest.QuestTypeRegistry
import de.westnordost.streetcomplete.data.visiblequests.VisibleEditTypeController
import de.westnordost.streetcomplete.resources.*
import de.westnordost.streetcomplete.screens.main.controls.MapButton
import de.westnordost.streetcomplete.ui.common.DownloadIcon
import de.westnordost.streetcomplete.ui.common.ToastPopup
import de.westnordost.streetcomplete.ui.common.dialogs.ConfirmationDialog
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** The top of the main screen, like the old app: a bar with the profile (= settings) button, the
 *  current workspace (tap: switch workspace), upload and "manage quests", and below it on the
 *  right the imagery list button (F8) and the download button.
 *
 *  Not yet (the feature isn't ported yet): the screen reader mode button (F10). */
@Composable
fun AvivTopControls(
    unsyncedEditsCount: Int,
    isUploadingOrDownloading: Boolean,
    onClickProfile: () -> Unit,
    onClickUpload: () -> Unit,
    onClickDownload: () -> Unit,
    onClickScreenReaderMode: () -> Unit,
    /** the position in the middle of the map, for the imagery available there */
    mapCenter: () -> LatLon,
    modifier: Modifier = Modifier,
) {
    val loginController: TdeiLoginController = koinInject()
    val workspaceStore: CurrentWorkspaceStore = koinInject()
    val detailsStore: WorkspaceDetailsStore = koinInject()
    val shellNavigator: AvivShellNavigator = koinInject()
    val conflictReviewRequests: de.westnordost.streetcomplete.aviv.conflicts.ConflictReviewRequests = koinInject()
    val session = loginController.session
    // read again when the details were fetched again (on each open of a workspace)
    val detailsChanges by detailsStore.changes.collectAsState()
    val workspaceTitle = remember(workspaceStore.current, detailsChanges) {
        workspaceStore.current?.let { detailsStore.get(it)?.title }.orEmpty()
    }
    val profileDescription = stringResource(Res.string.aviv_profile_icon)
    val workspaceDescription = stringResource(Res.string.aviv_current_workspace, workspaceTitle)
    var showSwitchWorkspace by remember { mutableStateOf(false) }
    var showManageQuests by remember { mutableStateOf(false) }
    val imageryController: SelectedImageryController = koinInject()
    val selectedImagery by imageryController.selected.collectAsState()
    var imageryPickerList by remember { mutableStateOf<List<Imagery>?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    var selectedImageryToast by remember { mutableStateOf<String?>(null) }
    val failedToLoadImagery = stringResource(Res.string.aviv_failed_to_load_imagery_list)
    val defaultImagery = stringResource(Res.string.aviv_default_imagery)

    Column(modifier.fillMaxWidth()) {
        Surface(color = MaterialTheme.colors.surface, elevation = 2.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InitialsAvatar(
                    name = session?.userName ?: session?.email,
                    size = 48.dp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onClickProfile)
                        .semantics { contentDescription = profileDescription },
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { showSwitchWorkspace = true }
                        // only "Current workspace: X", not also the visible "Workspace" and "X"
                        // (after the clickable, so that its click action is kept)
                        .clearAndSetSemantics { contentDescription = workspaceDescription }
                        .padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    CompositionLocalProvider(LocalContentAlpha provides ContentAlpha.medium) {
                        Text(stringResource(Res.string.aviv_workspace), fontSize = 12.sp)
                    }
                    Text(
                        text = workspaceTitle,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                RoundBarButton(
                    onClick = {
                        // also shows the conflict sheet again if the user put it off (F6)
                        conflictReviewRequests.request()
                        onClickUpload()
                    },
                    contentDescription = stringResource(Res.string.aviv_upload_answers),
                    badgeCount = unsyncedEditsCount,
                ) {
                    if (isUploadingOrDownloading) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(painterResource(Res.drawable.ic_aviv_sync_24), null)
                    }
                }
                Spacer(Modifier.width(8.dp))
                // old app: between upload and manage quests
                RoundBarButton(
                    onClick = onClickScreenReaderMode,
                    contentDescription = stringResource(Res.string.aviv_open_screen_reader_mode),
                ) {
                    Icon(painterResource(Res.drawable.ic_aviv_accessibility_24), null)
                }
                Spacer(Modifier.width(8.dp))
                RoundBarButton(
                    onClick = { showManageQuests = true },
                    contentDescription = stringResource(Res.string.aviv_manage_quests),
                ) {
                    Icon(painterResource(Res.drawable.ic_aviv_tune_24), null)
                }
            }
        }
        // below the bar, on the right
        Column(
            modifier = Modifier
                .align(Alignment.End)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val imageryListDescription = stringResource(Res.string.aviv_action_imagery_list)
            MapButton(
                onClick = {
                    // as the old app: the workspace's imagery that covers the middle of the map
                    val list = workspaceStore.current?.let { detailsStore.get(it) }?.let {
                        it.parseImageryList()
                    }
                    if (list == null) toast = failedToLoadImagery
                    else imageryPickerList = list.availableAt(mapCenter())
                },
                modifier = Modifier.semantics { contentDescription = imageryListDescription },
            ) {
                Icon(painterResource(Res.drawable.ic_aviv_layers_24), null)
            }
            val fetch = stringResource(Res.string.aviv_fetch_quests)
            MapButton(
                onClick = onClickDownload,
                modifier = Modifier.semantics { contentDescription = fetch },
            ) {
                DownloadIcon()
            }
        }
    }

    if (showSwitchWorkspace) {
        ConfirmationDialog(
            onDismissRequest = { showSwitchWorkspace = false },
            onConfirmed = shellNavigator::showWorkspaceList,
            title = { Text(stringResource(Res.string.aviv_confirmation_switch_workspace_title)) },
            text = { Text(stringResource(Res.string.aviv_confirmation_switch_workspace_message, workspaceTitle)) },
            confirmButtonText = stringResource(Res.string.aviv_confirmation_switch_workspace_confirm),
        )
    }
    if (showManageQuests) {
        ManageQuestsSheet(onDismissRequest = { showManageQuests = false })
    }
    imageryPickerList?.let { list ->
        ImageryListSheet(
            imageryList = list,
            selected = selectedImagery,
            onSelect = { imagery ->
                imageryController.select(imagery)
                imageryPickerList = null
                selectedImageryToast = imagery?.name ?: defaultImagery
            },
            onDismissRequest = { imageryPickerList = null },
        )
    }
    toast?.let { text ->
        ToastPopup(onDismissRequest = { toast = null }, text = text)
    }
    selectedImageryToast?.let { name ->
        ToastPopup(
            onDismissRequest = { selectedImageryToast = null },
            text = stringResource(Res.string.aviv_selected, name),
        )
    }
}

/** A round button in the top bar: light primary background, primary icon (like the old app's
 *  RoundPurpleButton) */
@Composable
private fun RoundBarButton(
    onClick: () -> Unit,
    contentDescription: String,
    badgeCount: Int = 0,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    val background = MaterialTheme.colors.primary.copy(alpha = 0.12f).compositeOver(MaterialTheme.colors.surface)
    // the badge sits outside the (clipped) circle, over its top right edge, as in the old app
    Box(contentAlignment = Alignment.TopEnd) {
    Surface(
        shape = CircleShape,
        color = background,
        contentColor = MaterialTheme.colors.primary,
        elevation = 4.dp,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
    ) {
        Box(contentAlignment = Alignment.Center, content = content)
    }
    if (badgeCount > 0) {
        // old app: 20dp red circle, offset 6dp up and right, 11sp bold white text
        Box(
            modifier = Modifier
                .offset(x = 6.dp, y = (-6).dp)
                .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
                .background(Color.Red, CircleShape)
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = badgeCount.toString(),
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                lineHeight = 11.sp,
            )
        }
    }
    }
}

/** A circle with the initials of [name] (e.g. "Rajesh K" → "RK"), as in the old app */
@Composable
fun InitialsAvatar(name: String?, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(size)
            .background(MaterialTheme.colors.primary, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initials(name),
            color = MaterialTheme.colors.onPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.36f).sp,
            // not read out: "R K" means nothing; where the avatar is a button, its label says
            // what it does (and is then not followed by the initials again)
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

internal fun initials(name: String?): String {
    val words = name?.trim()?.substringBefore('@')?.split(' ', '.', '_', '-')?.filter { it.isNotBlank() }.orEmpty()
    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> words[0].take(1).uppercase()
        else -> (words.first().take(1) + words.last().take(1)).uppercase()
    }
}

/** "Manage Quests" like the old app: show or hide each quest type of the workspace */
@Composable
private fun ManageQuestsSheet(onDismissRequest: () -> Unit) {
    val registry: QuestTypeRegistry = koinInject()
    val visibilityController: VisibleEditTypeController = koinInject()
    val hiddenQuestsController: QuestsHiddenController = koinInject()
    val hiddenQuests by rememberHiddenQuests(hiddenQuestsController)
    val scope = rememberCoroutineScope()
    val visibilities = remember {
        mutableStateMapOf<String, Boolean>().apply {
            registry.forEach { put(it.name, visibilityController.isVisible(it)) }
        }
    }
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, onClick = onDismissRequest)) {
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.85f)
                    .clickable(interactionSource = null, indication = null) {},
            ) {
                Column(Modifier.padding(top = 16.dp)) {
                    // drag handle (decorative, like the old app's bottom sheet)
                    Box(
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .size(width = 32.dp, height = 4.dp)
                            .background(MaterialTheme.colors.primary, RoundedCornerShape(2.dp))
                    )
                    Spacer(Modifier.size(16.dp))
                    Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(Res.string.aviv_manage_quests),
                            style = MaterialTheme.typography.h5,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colors.primary,
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                        IconButton(onClick = onDismissRequest) {
                            Icon(painterResource(Res.drawable.ic_aviv_close_24), stringResource(Res.string.aviv_action_close), tint = MaterialTheme.colors.primary)
                        }
                    }
                    Text(
                        text = stringResource(Res.string.aviv_manage_quests_description),
                        color = MaterialTheme.colors.primary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                    )
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(stringResource(Res.string.aviv_quest_type), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(stringResource(Res.string.aviv_enabled), fontWeight = FontWeight.Bold)
                    }
                    Divider()
                    LazyColumn(Modifier.weight(1f)) {
                        items(registry.toList(), key = { it.name }) { questType ->
                            val visible = visibilities[questType.name] ?: true
                            // one control for screen readers: "<quest type>, checkbox, checked"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .toggleable(value = visible, role = Role.Checkbox) {
                                        visibilities[questType.name] = it
                                        visibilityController.setVisibility(questType, it)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                de.westnordost.streetcomplete.aviv.icons.QuestTypeIcon(questType, questType.icon, null, Modifier.size(56.dp))
                                Text(questType.name, Modifier.weight(1f).padding(horizontal = 16.dp))
                                Checkbox(
                                    colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colors.primary),
                                    checked = visible,
                                    onCheckedChange = null,
                                )
                            }
                        }
                    }
                    // like the old app: the quests hidden one by one, to restore them
                    HiddenQuestsSection(
                        items = hiddenQuests,
                        onUnhide = { key -> scope.launch(Dispatchers.IO) { hiddenQuestsController.unhide(key) } },
                        onUnhideAll = { scope.launch(Dispatchers.IO) { hiddenQuestsController.unhideAll() } },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
