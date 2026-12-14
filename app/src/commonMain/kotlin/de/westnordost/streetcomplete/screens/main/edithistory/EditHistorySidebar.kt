package de.westnordost.streetcomplete.screens.main.edithistory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.ContentAlpha
import androidx.compose.material.Divider
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.LocalContentAlpha
import androidx.compose.material.LocalTextStyle
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.westnordost.streetcomplete.data.edithistory.Edit
import de.westnordost.streetcomplete.data.osm.mapdata.Element
import de.westnordost.streetcomplete.resources.*
import de.westnordost.streetcomplete.ui.common.ToastPopup
import de.westnordost.streetcomplete.ui.common.rememberPredictiveBackProgress
import de.westnordost.streetcomplete.ui.ktx.dir
import de.westnordost.streetcomplete.ui.ktx.isItemAtIndexFullyVisible
import de.westnordost.streetcomplete.ui.ktx.plus
import de.westnordost.streetcomplete.ui.theme.titleSmall
import de.westnordost.streetcomplete.ui.util.rememberSerializable
import de.westnordost.streetcomplete.util.ktx.toLocalDateTime
import de.westnordost.streetcomplete.util.locale.DateTimeFormatStyle
import de.westnordost.streetcomplete.util.locale.LocalDateFormatter
import de.westnordost.streetcomplete.util.locale.LocalTimeFormatter
import de.westnordost.streetcomplete.aviv.AvivFeatures.hideUpstreamFeatures
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Instant

/** Shows the edit history in a sidebar. The edit history is grouped by time and date, ordered by
 *  the most recent edit at the bottom. The list always scrolls to the currently selected edit. */
@Composable
fun EditHistorySidebar(
    editItems: List<EditItem>,
    selectedEdit: Edit?,
    onSelectEdit: (Edit) -> Unit,
    onUndoEdit: (Edit) -> Unit,
    onDismissRequest: () -> Unit,
    getEditElement: suspend (Edit) -> Element?,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()

    var showUndoDialog by remember { mutableStateOf(false) }
    // AVIV: the edit to undo, not whichever is selected when the dialog shows: a screen reader's
    // double tap on an item selects it and asks to undo it at once
    var undoEdit by remember { mutableStateOf<Edit?>(null) }
    var editElement by rememberSerializable { mutableStateOf<Element?>(null) }
    var showUndoNotAvailable by remember { mutableStateOf(false) }

    // scrolling to selected item
    val selectedIndex = remember(selectedEdit) {
        if (selectedEdit != null) editItems
            .indexOfLast { it.edit == selectedEdit }
            .takeUnless { it < 0 }
        else null
    }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selectedIndex ?: editItems.lastIndex)
    LaunchedEffect(selectedEdit) {
        // except for first scroll, only scroll if not fully visible
        if (selectedIndex != null && !state.isItemAtIndexFullyVisible(selectedIndex)) {
            state.animateScrollToItem(selectedIndex)
        }
    }

    // close on back, following the back gesture towards the edge
    val backProgress by rememberPredictiveBackProgress(onBackCompleted = onDismissRequest)
    val dir = LocalLayoutDirection.current.dir

    fun onClickUndoEdit(edit: Edit) {
        if (edit.isUndoable) {
            undoEdit = edit
            scope.launch {
                editElement = getEditElement(edit)
                showUndoDialog = true
            }
        } else {
            showUndoNotAvailable = true
        }
    }

    val paneTitle = stringResource(Res.string.aviv_undo_edits)
    Surface(
        modifier = modifier
            // AVIV: announced like a dialog when it opens ("Undo Edits"), see MainScreen
            .then(if (hideUpstreamFeatures) Modifier.semantics { this.paneTitle = paneTitle } else Modifier)
            .graphicsLayer {
                translationX = -backProgress * size.width * dir
                alpha = 1f - backProgress
            }
            .fillMaxHeight()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End))
            .shadow(16.dp),
        // not using surface's elevation here because we don't want it to change its background
        // color to gray in dark mode
    ) {
        val verticalInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical)
        // AVIV: a close button at the bottom, where the thumb is, so that the sidebar is easy to
        // dismiss (also for screen reader users: it is the last item, right after the edits)
        val showCloseButton = hideUpstreamFeatures
        Column(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                .width(80.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .consumeWindowInsets(verticalInsets),
            state = state,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Bottom,
            // bottom 24 dp to align with undo button
            contentPadding = if (showCloseButton) {
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top).asPaddingValues() + PaddingValues(bottom = 8.dp)
            } else {
                verticalInsets.asPaddingValues() + PaddingValues(bottom = 56.dp)
            }
        ) {
            items(
                items = editItems,
                // NOTE: unfortunately, keys must be parcelable on Android. I wonder how they solved
                //       that in Compose multiplatform
                key = { Json.encodeToString(it.edit.key) }
            ) { editItem ->
                Column {
                    DateTimeHeader(
                        timestamp = editItem.edit.createdTimestamp,
                        showDate = editItem.showDate,
                        showTime = editItem.showTime
                    )
                    EditHistoryItem(
                        selected = selectedEdit == editItem.edit,
                        onSelect = { onSelectEdit(editItem.edit) },
                        onUndo = { onClickUndoEdit(editItem.edit) },
                        edit = editItem.edit,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        if (showCloseButton) {
            Divider()
            IconButton(
                onClick = onDismissRequest,
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                    .padding(vertical = 8.dp)
                    .size(56.dp),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_aviv_close_24),
                    contentDescription = stringResource(Res.string.aviv_close_edit_history),
                )
            }
        }
        }
    }

    val editToUndo = undoEdit ?: selectedEdit
    if (showUndoDialog && editToUndo != null) {
        UndoDialog(
            edit = editToUndo,
            element = editElement,
            onDismissRequest = {
                showUndoDialog = false
                editElement = null
                undoEdit = null
            },
            onConfirmed = { onUndoEdit(editToUndo) }
        )
    }

    if (showUndoNotAvailable) {
        ToastPopup(
            onDismissRequest = { showUndoNotAvailable = false },
            text = stringResource(Res.string.toast_undo_unavailable)
        )
    }
}

@Composable
private fun DateTimeHeader(
    timestamp: Long,
    showDate: Boolean,
    showTime: Boolean,
    modifier: Modifier = Modifier
) {
    val dateTime = Instant.fromEpochMilliseconds(timestamp).toLocalDateTime()
    val dateFormatter = LocalDateFormatter(style = DateTimeFormatStyle.Short)
    val timeFormatter = LocalTimeFormatter(style = DateTimeFormatStyle.Short)

    CompositionLocalProvider(
        LocalTextStyle provides MaterialTheme.typography.titleSmall,
        LocalContentAlpha provides ContentAlpha.medium
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = modifier,
        ) {
            // divider to demarcate time boundary
            if (showDate || showTime) {
                Divider()
            }
            if (showDate) {
                // locale-dependent, e.g. 13/8/24
                Text(dateFormatter.format(dateTime.date))
            }
            if (showTime) {
                // locale-dependent, e.g. 12:30 PM
                Text(timeFormatter.format(dateTime.time))
            }
        }
    }
}
