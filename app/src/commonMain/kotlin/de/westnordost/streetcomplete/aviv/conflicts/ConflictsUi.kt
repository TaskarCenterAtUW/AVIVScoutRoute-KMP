package de.westnordost.streetcomplete.aviv.conflicts

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import de.westnordost.streetcomplete.aviv.longform.AddLongForm
import de.westnordost.streetcomplete.aviv.theme.AvivMaterial3Theme
import de.westnordost.streetcomplete.data.osm.edits.ElementEditType
import de.westnordost.streetcomplete.data.osm.mapdata.ElementType
import de.westnordost.streetcomplete.resources.Res
import de.westnordost.streetcomplete.resources.aviv_answer_not_saved_message
import de.westnordost.streetcomplete.resources.aviv_answer_not_saved_message_new
import de.westnordost.streetcomplete.resources.aviv_answer_not_saved_title
import de.westnordost.streetcomplete.resources.aviv_cancel
import de.westnordost.streetcomplete.resources.aviv_confirm
import de.westnordost.streetcomplete.resources.aviv_conflict_existing_value
import de.westnordost.streetcomplete.resources.aviv_conflict_explanation
import de.westnordost.streetcomplete.resources.aviv_conflict_removed
import de.westnordost.streetcomplete.resources.aviv_conflict_your_answer
import de.westnordost.streetcomplete.resources.aviv_discard_reason_deleted
import de.westnordost.streetcomplete.resources.aviv_discard_reason_geometry
import de.westnordost.streetcomplete.resources.aviv_discard_reason_other
import de.westnordost.streetcomplete.resources.aviv_element_node
import de.westnordost.streetcomplete.resources.aviv_element_relation
import de.westnordost.streetcomplete.resources.aviv_element_way
import de.westnordost.streetcomplete.resources.aviv_ok
import de.westnordost.streetcomplete.resources.aviv_resolve_conflicts
import de.westnordost.streetcomplete.resources.ic_check_32
import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** Asks for the conflict sheet again after the user put it off (Cancel), e.g. on a tap on the
 *  upload button, as in the old app */
class ConflictReviewRequests {
    private val _requests = MutableStateFlow(0)
    val requests: StateFlow<Int> = _requests.asStateFlow()
    fun request() { _requests.value++ }
}

/** Shown over the main screen: the "Resolve conflicts" sheet for edits held because of tag
 *  conflicts (one edit at a time, all its conflicting answers together), then notices about
 *  edits that had to be dropped. [onUpload] is called after the user resolved a held edit, to
 *  upload it right away. Like the old app (TagConflictResolutionEffect, DiscardedEditNoticeEffect). */
@Composable
fun AvivConflictNotices(onUpload: () -> Unit) {
    val conflictsController: PendingTagConflictsController = koinInject()
    val noticesController: DiscardedEditNoticesController = koinInject()
    val reviewRequests: ConflictReviewRequests = koinInject()
    val heldEditsCount by conflictsController.heldEditsCount.collectAsState()
    val noticesCount by noticesController.count.collectAsState()
    val stuckPhotos: de.westnordost.streetcomplete.aviv.photos.StuckPhotoUploadsController = koinInject()
    val stuckPhotosCount by stuckPhotos.count.collectAsState()
    val requests by reviewRequests.requests.collectAsState()
    val scope = rememberCoroutineScope()

    var group by remember { mutableStateOf<List<PendingTagConflict>>(emptyList()) }
    // Cancel puts the sheet off until something changes (another held edit, one resolved, a tap
    // on the upload button) or the app is started again
    var postponedAt by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var isResolving by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<DiscardedEditNotice?>(null) }
    var stuckPhotoEdit by remember { mutableStateOf<de.westnordost.streetcomplete.data.osm.edits.ElementEdit?>(null) }

    LaunchedEffect(heldEditsCount, requests, group.isEmpty(), isResolving) {
        if (postponedAt != null && postponedAt != heldEditsCount to requests) postponedAt = null
        if (group.isEmpty() && heldEditsCount > 0 && postponedAt == null && !isResolving) {
            group = withContext(Dispatchers.IO) { conflictsController.getOldestGroup() }
        }
    }
    // on start: move photos of the old shared folder, delete photos no edit needs
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { stuckPhotos.cleanUp() }
    }
    LaunchedEffect(stuckPhotosCount, stuckPhotoEdit == null) {
        if (stuckPhotoEdit == null && stuckPhotosCount > 0) {
            stuckPhotoEdit = withContext(Dispatchers.IO) { stuckPhotos.getOldest() }
        }
    }
    LaunchedEffect(noticesCount, notice == null) {
        if (notice == null && noticesCount > 0) {
            notice = withContext(Dispatchers.IO) { noticesController.getOldest() }
        }
    }

    AvivMaterial3Theme {
        val currentGroup = group
        val currentNotice = notice
        if (currentGroup.isNotEmpty()) {
            TagConflictsSheet(
                conflicts = currentGroup,
                onCancel = {
                    postponedAt = heldEditsCount to requests
                    group = emptyList()
                },
                onConfirm = { decisions ->
                    // closes right away; the decisions are applied, then the edit is uploaded
                    isResolving = true
                    group = emptyList()
                    scope.launch {
                        try {
                            val hasSomethingToUpload = withContext(Dispatchers.IO) {
                                conflictsController.resolve(decisions)
                            }
                            if (hasSomethingToUpload) onUpload()
                        } catch (e: Exception) {
                            Log.w(TAG, "Resolving the conflicts failed, they stay pending", e)
                        } finally {
                            isResolving = false
                        }
                    }
                },
            )
        } else if (currentNotice != null) {
            DiscardedEditNoticeDialog(
                notice = currentNotice,
                onDismiss = {
                    notice = null
                    scope.launch(Dispatchers.IO) { noticesController.dismiss(currentNotice) }
                },
            )
        } else {
            // photos that could not be uploaded several times: keep trying or remove the photo
            val edit = stuckPhotoEdit
            if (edit != null) {
                de.westnordost.streetcomplete.aviv.photos.StuckPhotoUploadDialog(
                    edit = edit,
                    onKeepTrying = {
                        stuckPhotoEdit = null
                        scope.launch(Dispatchers.IO) { stuckPhotos.keepTrying(edit) }
                    },
                    onRemovePhoto = {
                        stuckPhotoEdit = null
                        scope.launch {
                            withContext(Dispatchers.IO) { stuckPhotos.removePhotos(edit) }
                            onUpload() // the rest of the answer
                        }
                    },
                )
            }
        }
    }
}

/** The old app's "Resolve Conflicts" sheet: Cancel / title / Confirm, a card that says which
 *  element and why, then per conflicting answer the question and two choices: the user's answer
 *  (selected at first) and the value someone else set. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TagConflictsSheet(
    conflicts: List<PendingTagConflict>,
    onCancel: () -> Unit,
    onConfirm: (Map<PendingTagConflict, Boolean>) -> Unit,
) {
    val keepMine = remember(conflicts) { mutableStateMapOf<Long, Boolean>() }
    val first = conflicts.first()
    val editType = first.editType

    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        // the default handle is too small a touch target for its accessibility actions
        dragHandle = { BottomSheetDefaults.DragHandle(Modifier.padding(horizontal = 8.dp)) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
        ) {
            // a Row, so that with large fonts the title wraps between the buttons
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onCancel) {
                    Text(stringResource(Res.string.aviv_cancel))
                }
                Text(
                    text = stringResource(Res.string.aviv_resolve_conflicts),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                TextButton(onClick = {
                    onConfirm(conflicts.associateWith { keepMine[it.id] ?: true })
                }) {
                    Text(stringResource(Res.string.aviv_confirm), fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(12.dp))

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        de.westnordost.streetcomplete.aviv.icons.QuestTypeIcon(editType, editType.icon, null, Modifier.size(40.dp))
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(
                                text = editTypeName(editType),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            )
                            Text(
                                text = elementLabel(first.elementType, first.elementId),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 12.dp))
                    Text(
                        text = stringResource(Res.string.aviv_conflict_explanation),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            for (conflict in conflicts) {
                Spacer(Modifier.height(20.dp))
                // the question reads better than the OSM key; the key below it, to find it in OSM
                val question = (conflict.editType as? AddLongForm)?.questionTitle(conflict.tagKey)
                Text(
                    text = question ?: conflict.tagKey,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() },
                )
                if (question != null) {
                    Text(
                        text = conflict.tagKey,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))
                val mine = keepMine[conflict.id] ?: true
                val removed = stringResource(Res.string.aviv_conflict_removed)
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    ),
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                ) {
                    ConflictChoiceRow(
                        label = stringResource(Res.string.aviv_conflict_your_answer),
                        value = conflict.mineValue ?: removed,
                        selected = mine,
                        onClick = { keepMine[conflict.id] = true },
                    )
                    HorizontalDivider(Modifier.padding(start = 16.dp))
                    ConflictChoiceRow(
                        label = stringResource(Res.string.aviv_conflict_existing_value),
                        value = conflict.theirsValue ?: removed,
                        selected = !mine,
                        onClick = { keepMine[conflict.id] = false },
                    )
                }
            }
        }
    }
}

@Composable
private fun ConflictChoiceRow(label: String, value: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            // one of two choices: read as a radio button with whether it is selected
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                    append(label)
                    append(" ")
                }
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)) {
                    append(value)
                }
            },
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                painter = painterResource(Res.drawable.ic_check_32),
                contentDescription = null, // the row says whether it is selected
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/** The old app's "Answer could not be saved" dialog, nothing to decide */
@Composable
private fun DiscardedEditNoticeDialog(notice: DiscardedEditNotice, onDismiss: () -> Unit) {
    val reason = when (notice.discardReason) {
        DiscardReason.ElementDeleted -> stringResource(Res.string.aviv_discard_reason_deleted)
        DiscardReason.GeometryChanged -> stringResource(Res.string.aviv_discard_reason_geometry)
        DiscardReason.Other -> stringResource(Res.string.aviv_discard_reason_other, notice.reason)
    }
    val name = editTypeName(notice.editType)
    val message = if (notice.elementType != null && notice.elementId != null) {
        stringResource(Res.string.aviv_answer_not_saved_message, name, elementLabel(notice.elementType, notice.elementId), reason)
    } else {
        stringResource(Res.string.aviv_answer_not_saved_message_new, name, reason)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.aviv_answer_not_saved_title)) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.aviv_ok)) }
        },
    )
}

/** as Manage Quests names it, e.g. "Sidewalks" */
@Composable
internal fun editTypeName(editType: ElementEditType): String =
    (editType as? AddLongForm)?.name ?: stringResource(editType.title)

/** e.g. "Way #123", like the old app */
@Composable
internal fun elementLabel(type: ElementType, id: Long): String = stringResource(
    when (type) {
        ElementType.NODE -> Res.string.aviv_element_node
        ElementType.WAY -> Res.string.aviv_element_way
        ElementType.RELATION -> Res.string.aviv_element_relation
    },
    id.toString()
)

private const val TAG = "AvivConflictNotices"
