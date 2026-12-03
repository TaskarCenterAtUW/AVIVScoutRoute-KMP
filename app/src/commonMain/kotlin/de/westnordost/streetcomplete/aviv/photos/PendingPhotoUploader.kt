package de.westnordost.streetcomplete.aviv.photos

import de.westnordost.streetcomplete.data.osm.edits.ElementEdit
import de.westnordost.streetcomplete.data.osm.edits.ElementEditsDao
import de.westnordost.streetcomplete.data.osm.edits.create.CreateNodeAction
import de.westnordost.streetcomplete.data.osm.mapdata.ElementType
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataUpdates
import kotlinx.coroutines.CancellationException
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapChanges
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryAdd
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryChange
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryDelete
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryModify
import de.westnordost.streetcomplete.data.osm.edits.update_tags.UpdateElementTagsAction
import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.readByteArray

/** Called by upstream's ElementEditsUploader right before an edit is uploaded: if the edit sets
 *  [STREET_IMAGES_TAG] to a pending photo marker (see [PendingPhoto.toTagValue]), uploads the photo
 *  to Panoramax and replaces the marker with the picture URL. Same for the photos of a new feature
 *  (ext:image_url1, 2, ... of a [CreateNodeAction]). The rewritten edit is persisted
 *  BEFORE the local photo is deleted, so a crash in between can't lose the URL or upload twice.
 *
 *  A failed upload throws [PanoramaxException]: the upload run stops there and the edit (and the
 *  ones after it) are tried again on the next sync. (The old app skipped just that edit; upstream's
 *  uploader always continues with the oldest unsynced edit, and later edits may depend on it.) */
class PendingPhotoUploader(
    private val panoramaxApiClient: PanoramaxApiClient,
    private val elementEditsDao: ElementEditsDao,
    private val fileSystem: FileSystem,
    private val photosDir: Path,
) {
    suspend fun uploadPendingPhoto(edit: ElementEdit): ElementEdit = when (val action = edit.action) {
        is UpdateElementTagsAction -> uploadStreetImage(edit, action)
        is CreateNodeAction -> uploadNewFeaturePhotos(edit, action)
        else -> edit
    }

    /** The photos of a new feature: all in one upload set, then ext:image_url1..n = their URLs in
     *  the order they were taken (as the old app) */
    private suspend fun uploadNewFeaturePhotos(edit: ElementEdit, action: CreateNodeAction): ElementEdit {
        val markers = action.tags.filterValues(::isPendingPhotoTagValue)
        if (markers.isEmpty()) return edit
        val otherTags = action.tags - markers.keys
        val photos = markers.entries
            .sortedBy { (key, _) -> key.removePrefix(NEW_FEATURE_IMAGE_TAG_PREFIX).toIntOrNull() ?: Int.MAX_VALUE }
            .mapNotNull { (_, marker) ->
                val pending = parsePendingPhotoTagValue(marker) ?: return@mapNotNull null
                val path = Path(photosDir, pending.photo.fileName)
                if (fileSystem.exists(path)) pending to path else null
            }
        if (photos.size < markers.size) {
            Log.w(TAG, "${markers.size - photos.size} photo(s) of edit ${edit.id} are missing, the feature is added without them")
        }
        if (photos.isEmpty()) return persist(edit.copy(action = action.copy(tags = otherTags)))

        val urls = panoramaxApiClient.upload(
            photos.map { (pending, path) ->
                PanoramaxPhoto(
                    image = fileSystem.source(path).buffered().use { it.readByteArray() },
                    bearing = pending.photo.bearing,
                    captureTime = pending.photo.capturedAt ?: edit.createdTimestamp,
                    // the node id is only known after the upload (the old app added it to the
                    // pictures afterwards; not ported)
                    semantics = buildMap {
                        put(PanoramaxApiClient.SOURCE, PanoramaxApiClient.SOURCE_NEW_FEATURE)
                        pending.featureType?.let { put(PanoramaxApiClient.FEATURE_TYPE, it) }
                    },
                )
            },
            edit.position
        )
        val urlTags = urls.mapIndexed { i, url -> "$NEW_FEATURE_IMAGE_TAG_PREFIX${i + 1}" to url }
        val uploaded = persist(edit.copy(action = action.copy(tags = otherTags + urlTags)))
        photos.forEach { (_, path) -> fileSystem.delete(path, mustExist = false) }
        Log.d(TAG, "Uploaded ${urls.size} photo(s) of new feature edit ${edit.id}")
        return uploaded
    }

    private suspend fun uploadStreetImage(edit: ElementEdit, action: UpdateElementTagsAction): ElementEdit {
        val change = action.changes.changes.firstOrNull { it.key == STREET_IMAGES_TAG && it.newValue?.let(::isPendingPhotoTagValue) == true }
            ?: return edit
        val marker = change.newValue!!
        val pending = parsePendingPhotoTagValue(marker)
        val path = pending?.let { Path(photosDir, it.photo.fileName) }

        if (pending == null || path == null || !fileSystem.exists(path)) {
            // nothing to upload (should not happen): never send the marker, drop the photo
            Log.w(TAG, "Photo of edit ${edit.id} is missing, the edit is uploaded without it")
            val changes = action.changes.changes - change
            // an edit without changes is invalid; upstream's uploader drops it on this exception
            require(changes.isNotEmpty()) { "Edit ${edit.id} had only a photo, which is missing" }
            return persist(edit.copy(action = action.copy(changes = StringMapChanges(changes))))
        }

        val image = fileSystem.source(path).buffered().use { it.readByteArray() }
        val element = action.originalElement
        val url = panoramaxApiClient.upload(
            listOf(PanoramaxPhoto(
                image = image,
                bearing = pending.photo.bearing,
                // if unknown, the time the edit was made, right after the photo was taken
                captureTime = pending.photo.capturedAt ?: edit.createdTimestamp,
                semantics = buildMap {
                    put(PanoramaxApiClient.ELEMENT_ID, "${element.type.name.lowercase()}/${element.id}")
                    pending.question?.let { put(PanoramaxApiClient.QUESTION, it) }
                    pending.questId?.let { put(PanoramaxApiClient.QUEST_ID, it.toString()) }
                },
            )),
            edit.position
        ).first()

        val changes = action.changes.changes.map { if (it == change) it.withNewValue(url) else it }
        val uploaded = persist(edit.copy(action = action.copy(changes = StringMapChanges(changes))))
        replaceMarkerInOtherEdits(edit.id, marker, url)
        fileSystem.delete(path, mustExist = false)
        Log.d(TAG, "Uploaded the photo of edit ${edit.id}: $url")
        return uploaded
    }

    /** Called by upstream's ElementEditsUploader after an edit was uploaded: a new feature's node
     *  now has its id, which is added to its photos on Panoramax (semantic "element_id", like the
     *  photos of existing elements get at upload). Best effort, as in the old app: the edit is
     *  uploaded already, so a failure is only logged. */
    suspend fun onUploaded(edit: ElementEdit, updates: MapDataUpdates) {
        val action = edit.action as? CreateNodeAction ?: return
        val urls = action.tags.filterKeys { it.startsWith(NEW_FEATURE_IMAGE_TAG_PREFIX) }.values
            .filterNot(::isPendingPhotoTagValue)
        if (urls.isEmpty()) return
        val nodeId = updates.idUpdates.firstOrNull { it.elementType == ElementType.NODE }?.newElementId ?: return
        val semantics = mapOf(PanoramaxApiClient.ELEMENT_ID to "node/$nodeId")
        for (url in urls) {
            try {
                panoramaxApiClient.addSemantics(url, semantics)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not add the node id to the photo $url of edit ${edit.id}: ${e.message}")
            }
        }
    }

    private fun persist(edit: ElementEdit): ElementEdit {
        elementEditsDao.put(edit)
        return edit
    }

    /** A later edit of the same element (photo retaken or removed before this edit synced) has the
     *  marker as the value before; after this upload, the element has the URL instead, which would
     *  otherwise be a conflict. */
    private fun replaceMarkerInOtherEdits(editId: Long, marker: String, url: String) {
        for (other in elementEditsDao.getAllUnsynced()) {
            if (other.id == editId) continue
            val action = other.action as? UpdateElementTagsAction ?: continue
            if (action.changes.changes.none { it.valueBefore == marker }) continue
            val changes = action.changes.changes.map { change ->
                when {
                    change.valueBefore != marker -> change
                    change is StringMapEntryModify -> StringMapEntryModify(change.key, url, change.value)
                    change is StringMapEntryDelete -> StringMapEntryDelete(change.key, url)
                    else -> change
                }
            }
            elementEditsDao.put(other.copy(action = action.copy(changes = StringMapChanges(changes))))
        }
    }

    private companion object {
        const val TAG = "PendingPhotoUploader"
        const val NEW_FEATURE_IMAGE_TAG_PREFIX = "ext:image_url"
    }
}

private val StringMapEntryChange.newValue: String? get() = when (this) {
    is StringMapEntryAdd -> value
    is StringMapEntryModify -> value
    is StringMapEntryDelete -> null
}

private val StringMapEntryChange.valueBefore: String? get() = when (this) {
    is StringMapEntryAdd -> null
    is StringMapEntryModify -> valueBefore
    is StringMapEntryDelete -> valueBefore
}

private fun StringMapEntryChange.withNewValue(value: String): StringMapEntryChange = when (this) {
    is StringMapEntryAdd -> StringMapEntryAdd(key, value)
    is StringMapEntryModify -> StringMapEntryModify(key, valueBefore, value)
    is StringMapEntryDelete -> this
}
