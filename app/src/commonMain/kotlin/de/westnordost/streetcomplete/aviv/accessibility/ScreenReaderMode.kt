package de.westnordost.streetcomplete.aviv.accessibility

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.westnordost.streetcomplete.aviv.longform.longFormTitle
import de.westnordost.streetcomplete.aviv.theme.AvivMaterial3Theme
import de.westnordost.streetcomplete.data.edithistory.Edit
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import de.westnordost.streetcomplete.data.quest.Quest
import de.westnordost.streetcomplete.data.quest.QuestKey
import de.westnordost.streetcomplete.data.quest.VisibleQuestsSource
import de.westnordost.streetcomplete.data.visiblequests.QuestsHiddenController
import de.westnordost.streetcomplete.resources.*
import de.westnordost.streetcomplete.screens.main.edithistory.EditDescription
import de.westnordost.streetcomplete.screens.main.edithistory.EditHistoryViewModel
import de.westnordost.streetcomplete.screens.main.edithistory.title
import de.westnordost.streetcomplete.ui.common.NonPredictiveBackHandler
import de.westnordost.streetcomplete.util.ktx.toLocalDateTime
import de.westnordost.streetcomplete.util.locale.DateTimeFormatStyle
import de.westnordost.streetcomplete.util.locale.LocalDateFormatter
import de.westnordost.streetcomplete.util.locale.LocalTimeFormatter
import de.westnordost.streetcomplete.util.math.enclosingBoundingBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import kotlin.time.Instant

/** The old app's "Screen Reader Mode" (its FollowModeScreen): instead of the map, a list of the
 *  nearest quests with their distance and direction, to be answered one by one; plus a list of
 *  the edits to undo (its UndoEditsScreen). Covers the map; a quest form opens on top of it. */
@Composable
fun ScreenReaderMode(
    /** the user's current position, null while unknown */
    position: LatLon?,
    editHistoryViewModel: EditHistoryViewModel,
    onClickQuest: (QuestKey) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showUndoEdits by rememberSaveable { mutableStateOf(false) }
    val editItems by editHistoryViewModel.editItems.collectAsState()

    NonPredictiveBackHandler {
        if (showUndoEdits) showUndoEdits = false else onClose()
    }

    AvivMaterial3Theme {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = modifier.fillMaxSize(),
        ) {
            if (showUndoEdits) {
                UndoEditsScreen(
                    edits = editItems.orEmpty().map { it.edit },
                    onUndo = editHistoryViewModel::undo,
                    onClose = { showUndoEdits = false },
                )
            } else {
                NearbyQuestsScreen(
                    position = position,
                    isUndoAvailable = !editItems.isNullOrEmpty(),
                    onClickQuest = onClickQuest,
                    onUndoEdits = { showUndoEdits = true },
                    onClose = onClose,
                )
            }
        }
    }
}

//region Nearby quests (old FollowModeScreen)

@Composable
private fun NearbyQuestsScreen(
    position: LatLon?,
    isUndoAvailable: Boolean,
    onClickQuest: (QuestKey) -> Unit,
    onUndoEdits: () -> Unit,
    onClose: () -> Unit,
) {
    val visibleQuestsSource: VisibleQuestsSource = koinInject()
    val questsHiddenController: QuestsHiddenController = koinInject()
    val scope = rememberCoroutineScope()
    var refreshCounter by remember { mutableIntStateOf(0) }

    // unlike the old app, also up to date when quests were answered, hidden, downloaded...
    DisposableEffect(visibleQuestsSource) {
        val listener = object : VisibleQuestsSource.Listener {
            override fun onUpdated(added: Collection<Quest>, removed: Collection<QuestKey>) { refreshCounter++ }
            override fun onInvalidated() { refreshCounter++ }
        }
        visibleQuestsSource.addListener(listener)
        onDispose { visibleQuestsSource.removeListener(listener) }
    }

    val quests by produceState<List<NearbyQuest>?>(null, position, refreshCounter) {
        if (position == null) return@produceState
        value = withContext(Dispatchers.IO) {
            val bbox = position.enclosingBoundingBox(NEARBY_QUESTS_RADIUS_METERS)
            nearestQuests(visibleQuestsSource.getAll(bbox), position)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(vertical = 12.dp)
        ) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            TitleBar(
                title = stringResource(Res.string.aviv_screen_reader_mode),
                closeDescription = stringResource(Res.string.aviv_close_screen_reader_mode),
                onClose = onClose,
                modifier = Modifier.padding(8.dp),
                titlePadding = 16.dp,
            )
            Spacer(Modifier.height(12.dp))

            val list = quests
            if (list != null && list.isEmpty()) {
                NoQuests(onRefresh = { refreshCounter++ })
            } else if (list != null) {
                QuestList(
                    quests = list,
                    isUndoAvailable = isUndoAvailable,
                    onRefresh = { refreshCounter++ },
                    onClickQuest = onClickQuest,
                    onHideQuest = { key ->
                        scope.launch(Dispatchers.IO) { questsHiddenController.hide(key) }
                    },
                    onUndoEdits = onUndoEdits,
                    onBackToMap = onClose,
                )
            }
        }
        if (quests == null) {
            CircularProgressWithText(stringResource(Res.string.aviv_loading_quests))
        }
    }
}

@Composable
private fun TitleBar(
    title: String,
    closeDescription: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    titlePadding: androidx.compose.ui.unit.Dp = 0.dp,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier
                .weight(1f)
                .padding(start = titlePadding)
        )
        IconButton(onClick = onClose) {
            Icon(painterResource(Res.drawable.ic_aviv_close_24), contentDescription = closeDescription)
        }
    }
}

@Composable
private fun NoQuests(onRefresh: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        CenteredIconMessage(
            icon = { Icon(painterResource(Res.drawable.ic_aviv_not_listed_location_24), null, Modifier.size(80.dp), Color.White) },
            title = stringResource(Res.string.aviv_no_quests_found),
            text = stringResource(Res.string.aviv_no_quests_found_hint),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            DottedDivider(Modifier.padding(bottom = 18.dp))
            OutlinedButton(
                onClick = onRefresh,
                shape = RoundedCornerShape(28.dp),
                border = PrimaryBorder(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 4.dp)
            ) {
                Icon(painterResource(Res.drawable.ic_aviv_refresh_24), null, Modifier.size(20.dp), MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(Res.string.aviv_refresh_list),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                )
            }
        }
    }
}

@Composable
private fun QuestList(
    quests: List<NearbyQuest>,
    isUndoAvailable: Boolean,
    onRefresh: () -> Unit,
    onClickQuest: (QuestKey) -> Unit,
    onHideQuest: (QuestKey) -> Unit,
    onUndoEdits: () -> Unit,
    onBackToMap: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(Res.string.aviv_nearest_quests, quests.size.toString().padStart(2, '0')),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(Res.string.aviv_select_quest_to_answer),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Spacer(Modifier.width(12.dp))
            FilledTonalButton(
                onClick = onRefresh,
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(painterResource(Res.drawable.ic_aviv_refresh_24), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.aviv_refresh_list))
            }
        }

        DottedDivider(Modifier.padding(top = 16.dp, bottom = 8.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp)
        ) {
            quests.forEachIndexed { index, quest ->
                if (index > 0) Spacer(Modifier.height(12.dp))
                QuestCard(quest, onClickQuest, onHideQuest)
            }
        }

        Spacer(Modifier.height(16.dp))
        DottedDivider(Modifier.padding(vertical = 16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onUndoEdits,
                enabled = isUndoAvailable,
                modifier = Modifier.weight(0.65f),
                shape = RoundedCornerShape(50),
                border = PrimaryBorder(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
            ) {
                Icon(painterResource(Res.drawable.ic_undo_24), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.aviv_undo_edits), textAlign = TextAlign.Center)
            }
            OutlinedButton(
                onClick = onBackToMap,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(50),
                border = PrimaryBorder(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
            ) {
                Icon(painterResource(Res.drawable.ic_arrow_back_24), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.aviv_go_back_to_map), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun QuestCard(
    quest: NearbyQuest,
    onClickQuest: (QuestKey) -> Unit,
    onHideQuest: (QuestKey) -> Unit,
) {
    var showSheet by remember { mutableStateOf(false) }

    Surface(
        onClick = { showSheet = true },
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        color = MaterialTheme.colorScheme.primary,
        shape = RoundedCornerShape(24.dp),
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondary),
                contentAlignment = Alignment.Center
            ) {
                Icon(painterResource(Res.drawable.ic_aviv_navigation_24), null, tint = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(
                    Res.string.aviv_nearby_quest,
                    quest.distanceMeters,
                    quest.name,
                    stringResource(quest.direction.text),
                ),
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onPrimary,
                    lineHeight = 20.sp
                )
            )
        }
    }

    if (showSheet) {
        QuestSheet(
            questName = quest.name,
            onStartAnswering = {
                showSheet = false
                onClickQuest(quest.key)
            },
            onHideQuest = {
                showSheet = false
                onHideQuest(quest.key)
            },
            onDismiss = { showSheet = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuestSheet(
    questName: String,
    onStartAnswering: () -> Unit,
    onHideQuest: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { HiddenDragHandle() },
    ) {
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(Res.string.aviv_selected_type),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = questName,
                        fontWeight = FontWeight.Medium,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(painterResource(Res.drawable.ic_aviv_close_24), stringResource(Res.string.aviv_close_dialog))
                }
            }

            DottedDivider(Modifier.padding(vertical = 12.dp))

            Button(
                onClick = onStartAnswering,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                shape = RoundedCornerShape(26.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text(stringResource(Res.string.aviv_start_answering), fontSize = 16.sp)
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onHideQuest,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                shape = RoundedCornerShape(26.dp),
                border = PrimaryBorder(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
            ) {
                Text(stringResource(Res.string.aviv_hide_this_quest), fontSize = 16.sp)
            }
            Spacer(Modifier.height(20.dp))
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(Res.string.aviv_not_now),
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

private val CompassDirection.text get() = when (this) {
    CompassDirection.North -> Res.string.aviv_direction_north
    CompassDirection.NorthEast -> Res.string.aviv_direction_north_east
    CompassDirection.East -> Res.string.aviv_direction_east
    CompassDirection.SouthEast -> Res.string.aviv_direction_south_east
    CompassDirection.South -> Res.string.aviv_direction_south
    CompassDirection.SouthWest -> Res.string.aviv_direction_south_west
    CompassDirection.West -> Res.string.aviv_direction_west
    CompassDirection.NorthWest -> Res.string.aviv_direction_north_west
}

//endregion

//region Undo edits (old UndoEditsScreen + UndoChangesBottomSheet)

@Composable
private fun UndoEditsScreen(
    edits: List<Edit>,
    onUndo: (de.westnordost.streetcomplete.data.edithistory.EditKey) -> Unit,
    onClose: () -> Unit,
) {
    val dateFormatter = remember { LocalDateFormatter(style = DateTimeFormatStyle.Long) }
    val timeFormatter = remember { LocalTimeFormatter(style = DateTimeFormatStyle.Short) }
    // by day, newest first
    val sections = remember(edits) {
        edits
            .sortedByDescending { it.createdTimestamp }
            .groupBy { Instant.fromEpochMilliseconds(it.createdTimestamp).toLocalDateTime().date }
            .toList()
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            TitleBar(
                title = stringResource(Res.string.aviv_undo_edits),
                closeDescription = stringResource(Res.string.aviv_close_undo_edits),
                onClose = onClose,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(Res.string.aviv_undo_recent_changes),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(text = stringResource(Res.string.aviv_undo_select_hint), fontSize = 14.sp)
            DottedDivider(Modifier.padding(vertical = 16.dp))

            if (sections.isEmpty()) {
                Box(Modifier.weight(1f)) {
                    CenteredIconMessage(
                        icon = { Icon(painterResource(Res.drawable.ic_undo_24), null, Modifier.size(80.dp), Color.White) },
                        title = stringResource(Res.string.aviv_no_edits_found),
                        text = stringResource(Res.string.aviv_no_edits_hint),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    sections.forEach { (date, dayEdits) ->
                        val dateLabel = dateFormatter.format(date)
                        item(key = "header_$date") {
                            Text(
                                text = dateLabel,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                        items(dayEdits, key = { it.key.toString() }) { edit ->
                            val time = Instant.fromEpochMilliseconds(edit.createdTimestamp).toLocalDateTime().time
                            UndoItemCard(
                                edit = edit,
                                timeLabel = timeFormatter.format(time),
                                dateLabel = dateLabel,
                                onUndo = { onUndo(edit.key) },
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                        item(key = "footer_$date") { Spacer(Modifier.height(8.dp)) }
                    }
                }
            }

            DottedDivider(Modifier.padding(vertical = 16.dp))
            OutlinedButton(
                onClick = onClose,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .height(54.dp),
                shape = RoundedCornerShape(30.dp),
                border = PrimaryBorder(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
            ) {
                Icon(painterResource(Res.drawable.ic_arrow_back_24), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.aviv_go_back_previous), textAlign = TextAlign.Center, fontSize = 15.sp)
            }
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UndoItemCard(
    edit: Edit,
    timeLabel: String,
    dateLabel: String,
    onUndo: () -> Unit,
) {
    var showSheet by remember { mutableStateOf(false) }
    val label = edit.longFormTitle ?: edit.title?.let { stringResource(it) }.orEmpty()

    Surface(
        onClick = { showSheet = true },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = if (showSheet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, Color.White),
        shadowElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(text = timeLabel, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(Res.string.aviv_edit_type, label),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Icon(painterResource(Res.drawable.ic_chevron_next_24), null)
        }
    }

    if (showSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            dragHandle = { HiddenDragHandle() },
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        ) {
            UndoChangesSheetContent(
                edit = edit,
                type = label,
                dateTime = "$dateLabel $timeLabel",
                onRevert = {
                    showSheet = false
                    onUndo()
                },
                onDismiss = { showSheet = false },
            )
        }
    }
}

@Composable
private fun UndoChangesSheetContent(
    edit: Edit,
    type: String,
    dateTime: String,
    onRevert: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(Res.string.aviv_undo_following_changes),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss) {
                Icon(painterResource(Res.drawable.ic_aviv_close_24), stringResource(Res.string.aviv_close_dialog))
            }
        }
        Spacer(Modifier.height(8.dp))
        DottedDivider(color = Color(0xFFE0E0E0), interval = 12f, gap = 8f)
        Spacer(Modifier.height(12.dp))

        val typeText = stringResource(Res.string.aviv_edit_type, type)
        LabeledText(typeText, labelEnd = typeText.length - type.length)
        Spacer(Modifier.height(4.dp))
        val dateText = stringResource(Res.string.aviv_date_and_time, dateTime)
        LabeledText(dateText, labelEnd = dateText.length - dateTime.length)

        Spacer(Modifier.height(16.dp))
        DottedDivider(color = Color(0xFFE0E0E0), interval = 12f, gap = 8f)
        SelectionContainer {
            EditDescription(edit, modifier = Modifier.padding(24.dp))
        }
        DottedDivider(color = Color(0xFFE0E0E0), interval = 12f, gap = 8f)
        Spacer(Modifier.height(16.dp))

        Button(
            onClick = onRevert,
            enabled = edit.isUndoable,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(26.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
        ) {
            Text(stringResource(Res.string.aviv_revert_changes), fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = onDismiss,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(26.dp),
            border = PrimaryBorder(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
        ) {
            Text(stringResource(Res.string.aviv_cancel), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** "Label: value" with the label part bold; read out by screen readers as plain text */
@Composable
private fun LabeledText(text: String, labelEnd: Int) {
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(text.take(labelEnd)) }
            append(text.drop(labelEnd))
        },
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.semantics { contentDescription = text },
    )
}

//endregion

//region Shared pieces

@Composable
private fun PrimaryBorder() = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HiddenDragHandle() {
    Box(Modifier.semantics(mergeDescendants = true) { hideFromAccessibility() }) {
        BottomSheetDefaults.DragHandle(width = 64.dp)
    }
}

/** A big icon in a circle with a title and a text, in the middle */
@Composable
private fun CenteredIconMessage(icon: @Composable () -> Unit, title: String, text: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(106.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center
        ) { icon() }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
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

/** The old app's dotted line */
@Composable
private fun DottedDivider(
    modifier: Modifier = Modifier,
    color: Color = Color.Gray,
    interval: Float = 10f,
    gap: Float = interval,
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
    ) {
        drawLine(
            color = color,
            start = Offset(0f, 0f),
            end = Offset(size.width, 0f),
            strokeWidth = 2f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(interval, gap), 0f)
        )
    }
}

//endregion
