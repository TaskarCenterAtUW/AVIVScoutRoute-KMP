package de.westnordost.streetcomplete.aviv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.Divider
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.westnordost.streetcomplete.data.quest.OsmNoteQuestKey
import de.westnordost.streetcomplete.data.quest.OsmQuestKey
import de.westnordost.streetcomplete.data.quest.QuestKey
import de.westnordost.streetcomplete.data.visiblequests.QuestsHiddenController
import de.westnordost.streetcomplete.data.visiblequests.QuestsHiddenSource
import de.westnordost.streetcomplete.resources.*
import de.westnordost.streetcomplete.ui.common.dialogs.ConfirmationDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The quests the user hid one by one (newest first), kept up to date */
@Composable
fun rememberHiddenQuests(controller: QuestsHiddenController): State<List<QuestKey>> {
    val hidden = remember { mutableStateOf<List<QuestKey>>(emptyList()) }
    val scope = rememberCoroutineScope()
    DisposableEffect(controller) {
        fun update() {
            scope.launch {
                hidden.value = withContext(Dispatchers.IO) {
                    controller.getAllNewerThan(0L).sortedByDescending { it.second }.map { it.first }
                }
            }
        }
        val listener = object : QuestsHiddenSource.Listener {
            override fun onHid(key: QuestKey, timestamp: Long) = update()
            override fun onUnhid(key: QuestKey, timestamp: Long) = update()
            override fun onUnhidAll() = update()
        }
        controller.addListener(listener)
        update()
        onDispose { controller.removeListener(listener) }
    }
    return hidden
}

/** The old app's "Hidden Elements" section of Manage Quests: each hidden quest ("ID: 123" and its
 *  quest type) with a restore button, and "Restore All". Nothing if no quest is hidden. */
@Composable
fun HiddenQuestsSection(
    items: List<QuestKey>,
    onUnhide: (QuestKey) -> Unit,
    onUnhideAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return

    var showUnhideAllConfirmation by remember { mutableStateOf(false) }

    Column(modifier) {
        Divider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.aviv_hidden_elements),
                style = MaterialTheme.typography.subtitle2,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colors.primary,
                modifier = Modifier.padding(top = 4.dp).weight(1f).semantics { heading() },
            )
            Button(onClick = { showUnhideAllConfirmation = true }, shape = RoundedCornerShape(50)) {
                Text(stringResource(Res.string.aviv_restore_all))
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 8.dp)) {
            items(items, key = { it.listKey() }) { key ->
                HiddenQuestRow(key, onUnhide = { onUnhide(key) })
            }
        }
    }

    if (showUnhideAllConfirmation) {
        ConfirmationDialog(
            onDismissRequest = { showUnhideAllConfirmation = false },
            onConfirmed = onUnhideAll,
            title = { Text(stringResource(Res.string.restore_dialog_message)) },
            confirmButtonText = stringResource(Res.string.restore_confirmation),
        )
    }
}

@Composable
private fun HiddenQuestRow(key: QuestKey, onUnhide: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = key.idLabel, style = MaterialTheme.typography.body1, fontWeight = FontWeight.Bold)
                Text(text = key.title, style = MaterialTheme.typography.body1)
            }
            IconButton(onClick = onUnhide) {
                Icon(
                    painter = painterResource(Res.drawable.ic_undo_24),
                    contentDescription = stringResource(Res.string.restore_confirmation),
                    tint = MaterialTheme.colors.primary,
                )
            }
        }
        Divider()
    }
}

/** The quest type, i.e. the long form's element type (= its quest type name), like the old app */
private val QuestKey.title: String get() = when (this) {
    is OsmQuestKey -> questTypeName
    is OsmNoteQuestKey -> "Create Note"
}

private val QuestKey.idLabel: String get() = when (this) {
    is OsmQuestKey -> "ID: $elementId"
    is OsmNoteQuestKey -> "ID: $noteId"
}

private fun QuestKey.listKey(): String = when (this) {
    is OsmQuestKey -> "osm_${elementType}_${elementId}_$questTypeName"
    is OsmNoteQuestKey -> "note_$noteId"
}
