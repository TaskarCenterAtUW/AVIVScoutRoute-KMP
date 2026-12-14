package de.westnordost.streetcomplete.data.osm.edits.upload

import de.westnordost.streetcomplete.aviv.conflicts.HeldForConflictResolutionException
import de.westnordost.streetcomplete.aviv.photos.PhotoUploadQueue
import de.westnordost.streetcomplete.data.ConflictException
import de.westnordost.streetcomplete.data.osm.edits.ElementEdit
import de.westnordost.streetcomplete.data.osm.edits.ElementEditsController
import de.westnordost.streetcomplete.data.osm.edits.ElementIdProvider
import de.westnordost.streetcomplete.data.osm.edits.IsRevertAction
import de.westnordost.streetcomplete.data.osm.mapdata.Element
import de.westnordost.streetcomplete.data.osm.mapdata.ElementKey
import de.westnordost.streetcomplete.data.osm.mapdata.ElementType
import de.westnordost.streetcomplete.data.osm.mapdata.MapData
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataApiClient
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataController
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataUpdates
import de.westnordost.streetcomplete.data.osm.mapdata.MutableMapData
import de.westnordost.streetcomplete.data.osmnotes.edits.NoteEditsController
import de.westnordost.streetcomplete.data.upload.OnUploadedChangeListener
import de.westnordost.streetcomplete.data.user.statistics.StatisticsController
import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class ElementEditsUploader(
    private val elementEditsController: ElementEditsController,
    private val noteEditsController: NoteEditsController,
    private val mapDataController: MapDataController,
    private val singleUploader: ElementEditUploader,
    private val mapDataApi: MapDataApiClient,
    private val statisticsController: StatisticsController,
    // AVIV: uploads a long-form photo to Panoramax and puts its URL into the edit first, see
    // PendingPhotoUploader (a function with a no-op default, so upstream's tests stay unchanged)
    private val uploadPendingPhoto: suspend (ElementEdit) -> ElementEdit = { it },
    // AVIV: after an edit was uploaded, e.g. to add a new node's id to its photos (best effort)
    private val onUploadedEdit: suspend (ElementEdit, MapDataUpdates) -> Unit = { _, _ -> },
    // AVIV (F6): an edit was dropped (with the reason), to tell the user, see DiscardedEditNotices
    private val onDiscardedEdit: (ElementEdit, String?) -> Unit = { _, _ -> },
    // AVIV: an edit whose photo cannot be uploaded does not stop the others, see PhotoUploadQueue
    private val photoUploadQueue: PhotoUploadQueue? = null,
) {
    var uploadedChangeListener: OnUploadedChangeListener? = null

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + CoroutineName("ElementEditsUploader"))

    suspend fun upload() = mutex.withLock { withContext(Dispatchers.IO) {
        photoUploadQueue?.onRunStarted() // AVIV
        while (true) {
            currentCoroutineContext().ensureActive()
            val edit = elementEditsController.getOldestUnsynced() ?: break
            // AVIV: waits for a skipped edit (it is skipped, too, i.e. not the oldest anymore)
            if (photoUploadQueue?.mustWait(edit) == true) continue
            val getIdProvider: () -> ElementIdProvider = { elementEditsController.getIdProvider(edit.id) }
            /* the sync of local change -> API and its response should not be cancellable because
             * otherwise an inconsistency in the data would occur. E.g. no "star" for an uploaded
             * change, a change could be uploaded twice etc */
            withContext(NonCancellable) { uploadEdit(edit, getIdProvider) }
        }
    } }

    private suspend fun uploadEdit(edit: ElementEdit, getIdProvider: () -> ElementIdProvider) {
        val editActionClassName = edit.action::class.simpleName!!

        try {
            // AVIV: a failed photo upload skips the edit (and those that depend on it) for this
            // run, see PhotoUploadQueue; it is tried again on the next sync
            @Suppress("NAME_SHADOWING")
            val edit = try {
                uploadPendingPhoto(edit)
            } catch (e: Exception) {
                if (e is CancellationException || photoUploadQueue?.onPhotoUploadFailed(edit, e) != true) throw e
                return
            }
            val updates = singleUploader.upload(edit, getIdProvider)

            Log.d(TAG, "Uploaded a $editActionClassName")
            uploadedChangeListener?.onUploaded(edit.type.name, edit.position)

            elementEditsController.markSynced(edit, updates)
            mapDataController.updateAll(updates)
            noteEditsController.updateElementIds(updates.idUpdates)
            onUploadedEdit(edit, updates) // AVIV

            if (edit.action is IsRevertAction) {
                statisticsController.subtractOne(edit.type.name, edit.position)
            } else {
                statisticsController.addOne(edit.type.name, edit.position)
            }
        } catch (e: HeldForConflictResolutionException) {
            // AVIV (F6): nothing uploaded, nothing dropped: the edit waits (skipped by the upload
            // queue) until the user has resolved its tag conflicts. The local data is updated
            // to the element as it is on the server, which the conflicts were found against.
            Log.d(TAG, "Held a $editActionClassName for conflict resolution")
            mapDataController.updateAll(MapDataUpdates(updated = listOf(e.currentElement)))
        } catch (e: ConflictException) {
            Log.d(TAG, "Dropped a $editActionClassName: ${e.message}")
            uploadedChangeListener?.onDiscarded(edit.type.name, edit.position)

            elementEditsController.markSyncFailed(edit)
            onDiscardedEdit(edit, e.message) // AVIV

            /* fetching the current version of the element(s) edited on conflict and persisting
               them is not really optional, as when the edit has been deleted due to the conflict,
               the quests etc. would otherwise just be displayed again as if the user didn't solve
               them */
            val updated = mutableListOf<Element>()
            val deleted = mutableListOf<ElementKey>()

            for (elementKey in edit.action.elementKeys) {
                val mapData = fetchElementComplete(elementKey.type, elementKey.id)
                if (mapData != null) {
                    updated.addAll(mapData)
                } else {
                    deleted.add(elementKey)
                }
            }
            if (updated.isNotEmpty() || deleted.isNotEmpty()) {
                mapDataController.updateAll(MapDataUpdates(updated = updated, deleted = deleted))
            }
        } catch (e: IllegalArgumentException) {
            Log.d(TAG, "Dropped a $editActionClassName: ${e.message}")
            uploadedChangeListener?.onDiscarded(edit.type.name, edit.position)

            elementEditsController.markSyncFailed(edit)
            onDiscardedEdit(edit, e.message) // AVIV
        }
    }

    private suspend fun fetchElementComplete(elementType: ElementType, elementId: Long): MapData? =
        when (elementType) {
            ElementType.NODE -> mapDataApi.getNode(elementId)?.let { MutableMapData(listOf(it)) }
            ElementType.WAY -> mapDataApi.getWayComplete(elementId)
            ElementType.RELATION -> mapDataApi.getRelationComplete(elementId)
        }

    companion object {
        private const val TAG = "ElementEditsUploader"
    }
}
