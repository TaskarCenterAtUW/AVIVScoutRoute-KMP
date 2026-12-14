package de.westnordost.streetcomplete.aviv.photos

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import de.westnordost.streetcomplete.aviv.conflicts.editTypeName
import de.westnordost.streetcomplete.aviv.conflicts.elementLabel
import de.westnordost.streetcomplete.data.osm.edits.ElementEdit
import de.westnordost.streetcomplete.data.osm.edits.ElementEditsController
import de.westnordost.streetcomplete.data.osm.edits.ElementEditsSource
import de.westnordost.streetcomplete.resources.Res
import de.westnordost.streetcomplete.resources.aviv_photo_upload_failed_message
import de.westnordost.streetcomplete.resources.aviv_photo_upload_failed_message_new
import de.westnordost.streetcomplete.resources.aviv_photo_upload_failed_title
import de.westnordost.streetcomplete.resources.aviv_photo_upload_keep_trying
import de.westnordost.streetcomplete.resources.aviv_photo_upload_remove_photo
import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.resources.stringResource

/** Photos of edits that could not be uploaded several times in a row: the user decides to keep
 *  trying or to remove the photo and upload the rest of the answer without it (old app's
 *  StuckPhotoUploadNotice). Also keeps the photo folder tidy: the photos of undone or dropped
 *  edits are deleted, and on start photos no edit needs anymore. */
class StuckPhotoUploadsController(
    private val queue: PhotoUploadQueueImpl,
    private val photoUploader: PendingPhotoUploader,
    private val elementEditsController: ElementEditsController,
) {
    /** number of edits whose photo upload is stuck */
    val count: StateFlow<Int> get() = queue.stuckCount

    init {
        elementEditsController.addListener(object : ElementEditsSource.Listener {
            override fun onAddedEdit(edit: ElementEdit) {}
            override fun onSyncedEdit(edit: ElementEdit) {
                queue.forget(listOf(edit.id))
            }
            override fun onDeletedEdits(edits: List<ElementEdit>) {
                queue.forget(edits.map { it.id })
                photoUploader.deletePhotosOf(edits, elementEditsController.getAllUnsynced())
            }
        })
    }

    /** Moves photos of the old shared folder, deletes those no edit needs. Call on start. */
    fun cleanUp() {
        try {
            photoUploader.cleanUp(elementEditsController.getAllUnsynced())
        } catch (e: Exception) {
            Log.w(TAG, "Cleaning up the photos failed", e)
        }
    }

    /** the stuck edit to ask about first, or null */
    fun getOldest(): ElementEdit? {
        for (editId in queue.getStuckEditIds()) {
            val edit = elementEditsController.get(editId)
            if (edit != null && !edit.isSynced && hasPendingPhotos(edit)) return edit
            queue.forget(listOf(editId)) // gone or nothing to upload anymore
        }
        return null
    }

    /** Keep trying: the failures are counted anew, the user is asked again after as many */
    fun keepTrying(edit: ElementEdit) {
        queue.resetAttempts(edit.id)
    }

    /** Removes the photos of [edit]; the rest of the answer is uploaded with the next upload. An
     *  answer that was only the photo is deleted. */
    fun removePhotos(edit: ElementEdit) {
        val current = elementEditsController.get(edit.id) ?: return
        val withoutPhotos = photoUploader.removePendingPhotos(current)
        queue.forget(listOf(edit.id))
        if (withoutPhotos == null) elementEditsController.undo(current)
    }

    private companion object {
        const val TAG = "StuckPhotoUploads"
    }
}

/** The old app's "Photo upload failed" dialog: keep trying or remove the photo */
@Composable
fun StuckPhotoUploadDialog(
    edit: ElementEdit,
    onKeepTrying: () -> Unit,
    onRemovePhoto: () -> Unit,
) {
    val name = editTypeName(edit.type)
    val elementKey = edit.action.elementKeys.firstOrNull()?.takeIf { it.id > 0 }
    val message = if (elementKey != null) {
        stringResource(Res.string.aviv_photo_upload_failed_message, name, elementLabel(elementKey.type, elementKey.id))
    } else {
        stringResource(Res.string.aviv_photo_upload_failed_message_new, name)
    }
    AlertDialog(
        // there is something to decide: it stays until the user did
        onDismissRequest = {},
        title = { Text(stringResource(Res.string.aviv_photo_upload_failed_title)) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onRemovePhoto) { Text(stringResource(Res.string.aviv_photo_upload_remove_photo)) }
        },
        dismissButton = {
            TextButton(onClick = onKeepTrying) { Text(stringResource(Res.string.aviv_photo_upload_keep_trying)) }
        },
    )
}
