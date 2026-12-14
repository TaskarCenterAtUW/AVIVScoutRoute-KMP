package de.westnordost.streetcomplete.screens.main.edithistory

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import de.westnordost.streetcomplete.aviv.longform.longFormTitle
import de.westnordost.streetcomplete.resources.Res
import de.westnordost.streetcomplete.resources.aviv_undo_this_edit
import org.jetbrains.compose.resources.stringResource
import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import de.westnordost.streetcomplete.data.edithistory.Edit
import de.westnordost.streetcomplete.data.osm.geometry.ElementPointGeometry
import de.westnordost.streetcomplete.data.osm.mapdata.ElementType
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import de.westnordost.streetcomplete.data.osm.osmquests.OsmQuestHidden
import de.westnordost.streetcomplete.quests.recycling.AddRecyclingType
import de.westnordost.streetcomplete.screens.main.controls.MapButton
import de.westnordost.streetcomplete.ui.common.UndoIcon
import de.westnordost.streetcomplete.ui.ktx.selectionFrame

/** One item in the edit history sidebar list. Selectable and when selected, an undo button is
 *  clickable. AVIV: for screen readers it is one "Undo <name> edit" button. */
@Composable
fun EditHistoryItem(
    selected: Boolean,
    onSelect: () -> Unit,
    onUndo: () -> Unit,
    edit: Edit,
    modifier: Modifier = Modifier,
) {
    // for screen readers, one item per edit: "Undo Sidewalks edit, button" (the name as in Manage
    // Quests), and a double tap asks to undo it right away. Selecting first, as on screen, was
    // a step that seemed to do nothing for screen reader users.
    val name = edit.longFormTitle ?: edit.title?.let { stringResource(it) }.orEmpty()
    val undoLabel = stringResource(Res.string.aviv_undo_this_edit, name).replace("  ", " ")
    val backgroundColor = when {
        edit.isSynced == true -> MaterialTheme.colors.onSurface.copy(alpha = 0.1f)
        else -> MaterialTheme.colors.surface
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .background(backgroundColor)
            .selectionFrame(selected)
            // before the clickable, so that its (and the undo button's) semantics are replaced;
            // touch input is not affected: a tap still selects, then the undo button undoes
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = undoLabel
                onClick {
                    onSelect()
                    onUndo()
                    true
                }
            }
            .clickable(onClick = onSelect),
    ) {
        Box(
            Modifier
                .size(56.dp)
                .padding(4.dp)
        ) {
            EditImage(edit)
            AnimatedVisibility(
                visible = selected,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                MapButton(onClick = onUndo, contentPadding = 8.dp) { UndoIcon() }
            }
        }
    }
}

@Preview
@Composable
private fun PreviewEditsColumnItem() {
    var selected by remember { mutableStateOf(false) }
    EditHistoryItem(
        selected = selected,
        onSelect = { selected = !selected },
        onUndo = {},
        modifier = Modifier.width(80.dp),
        edit = OsmQuestHidden(ElementType.NODE, 1L, AddRecyclingType(), ElementPointGeometry(LatLon(0.0, 0.0)), 1L),
    )
}
