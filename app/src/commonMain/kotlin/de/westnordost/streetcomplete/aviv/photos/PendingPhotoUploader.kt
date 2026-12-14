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
import de.westnordost.streetcomplete.util.ktx.nowAsEpochMilliseconds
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
 *  A failed upload throws [PanoramaxException]: the edit (and later ones that depend on it) are
 *  skipped for this upload run, see [PhotoUploadQueue].
 *
 *  Photos are in [photosDir], one folder per workspace (each workspace has its own database, so
 *  only there it is known which photos are still needed, see [cleanUp]). [legacyPhotosDir]: the
 *  shared folder of before 2026-12-14; its photos are moved on [cleanUp]. */
class PendingPhotoUploader(
    private val panoramaxApiClient: PanoramaxApiClient,
    private val elementEditsDao: ElementEditsDao,
    private val fileSystem: FileSystem,
    private val photosDir: Path,
    private val legacyPhotosDir: Path? = null,
    private val now: () -> Long = ::nowAsEpochMilliseconds,
) {
    /** The user gave up on the photos of [edit] (they could not be uploaded): the rest of the
     *  answer is uploaded without them. Returns the edit without its photos, or null if nothing
     *  else was in it (the caller then deletes the edit). The photo files are deleted. */
    fun removePendingPhotos(edit: ElementEdit): ElementEdit? {
        val markers = pendingMarkers(edit)
        if (markers.isEmpty()) return edit
        val withoutPhotos = when (val action = edit.action) {
            is UpdateElementTagsAction -> {
                val removed = action.changes.changes.filter { it.newValue?.let(::isPendingPhotoTagValue) == true }
                val changes = action.changes.changes - removed.toSet()
                // a later edit of the same element (photo retaken or removed) expects the marker as
                // the value before, which the element now won't get: expect what was there before
                for (change in removed) replaceMarkerInOtherEdits(edit.id, change.newValue!!, change.valueBefore)
                if (changes.isEmpty()) null
                else persist(edit.copy(action = action.copy(changes = StringMapChanges(changes))))
            }
            is CreateNodeAction ->
                persist(edit.copy(action = action.copy(tags = action.tags.filterValues { !isPendingPhotoTagValue(it) })))
            else -> edit
        }
        // a photo answered for several elements at once (multi-select) is shared: those edits
        // still need it (each asks on its own if it can't be uploaded)
        val stillNeeded = elementEditsDao.getAllUnsynced()
            .filter { it.id != edit.id }
            .flatMapTo(HashSet()) { photoFileNames(it) }
        for (marker in markers) {
            val fileName = parsePendingPhotoTagValue(marker)?.photo?.fileName ?: continue
            if (fileName !in stillNeeded) fileSystem.delete(pathOf(fileName), mustExist = false)
        }
        return withoutPhotos
    }

    /** Deletes the photos of [deleted] (undone or dropped edits) that no edit in [remaining]
     *  (the unsynced edits) still needs */
    fun deletePhotosOf(deleted: Collection<ElementEdit>, remaining: Collection<ElementEdit>) {
        val stillNeeded = remaining.flatMapTo(HashSet()) { photoFileNames(it) }
        for (fileName in deleted.flatMap { photoFileNames(it) }) {
            if (fileName !in stillNeeded) fileSystem.delete(pathOf(fileName), mustExist = false)
        }
    }

    /** Moves the photos of [unsynced] from the legacy folder into this workspace's, and deletes
     *  photos no edit needs that are older than [minAgeMillis] (left behind e.g. when the app was
     *  closed while a form with a photo was open). Younger ones may belong to an open form. */
    fun cleanUp(unsynced: Collection<ElementEdit>, minAgeMillis: Long = ORPHAN_MIN_AGE) {
        val needed = unsynced.flatMapTo(HashSet()) { photoFileNames(it) }
        val legacy = legacyPhotosDir
        if (legacy != null && fileSystem.exists(legacy)) {
            for (fileName in needed) {
                val old = Path(legacy, fileName)
                if (!fileSystem.exists(old) || fileSystem.exists(Path(photosDir, fileName))) continue
                fileSystem.createDirectories(photosDir, mustCreate = false)
                fileSystem.atomicMove(old, Path(photosDir, fileName))
                Log.i(TAG, "Moved photo $fileName into the workspace's photo folder")
            }
        }
        if (!fileSystem.exists(photosDir)) return
        for (path in fileSystem.list(photosDir)) {
            val takenAt = photoTimestamp(path.name) ?: continue // not one of ours
            if (path.name in needed || now() - takenAt < minAgeMillis) continue
            fileSystem.delete(path, mustExist = false)
            Log.i(TAG, "Deleted photo ${path.name}, no edit needs it")
        }
    }

    /** where the photo [fileName] is: this workspace's folder, else the legacy folder */
    private fun pathOf(fileName: String): Path {
        val path = Path(photosDir, fileName)
        val legacy = legacyPhotosDir?.let { Path(it, fileName) }
        return if (!fileSystem.exists(path) && legacy != null && fileSystem.exists(legacy)) legacy else path
    }


    private fun photoFileNames(edit: ElementEdit): List<String> =
        pendingMarkers(edit).mapNotNull { parsePendingPhotoTagValue(it)?.photo?.fileName }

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
                val path = pathOf(pending.photo.fileName)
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
        val path = pending?.let { pathOf(it.photo.fileName) }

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
        val shared = shareUploadedPhoto(edit.id, marker, url)
        fileSystem.delete(path, mustExist = false)
        Log.d(TAG, "Uploaded the photo of edit ${edit.id}: $url" + if (shared == 0) "" else ", shared with $shared more")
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

    /** A photo answered for several elements at once (multi-select) is one marker in several edits:
     *  it is uploaded once, by the first of them, and the others get its URL instead of the marker.
     *  The picture's semantics name only the element of the edit that uploaded it (user, 2026-12-14).
     *  Returns the number of those other edits. */
    private fun shareUploadedPhoto(editId: Long, marker: String, url: String): Int {
        var shared = 0
        for (other in elementEditsDao.getAllUnsynced()) {
            if (other.id == editId) continue
            val action = other.action as? UpdateElementTagsAction ?: continue
            if (action.changes.changes.none { it.newValue == marker }) continue
            val changes = action.changes.changes.map { if (it.newValue == marker) it.withNewValue(url) else it }
            elementEditsDao.put(other.copy(action = action.copy(changes = StringMapChanges(changes))))
            shared++
        }
        return shared
    }

    /** A later edit of the same element (photo retaken or removed before this edit synced) has the
     *  marker as the value before; after this upload, the element has the URL instead, which would
     *  otherwise be a conflict. */
    private fun replaceMarkerInOtherEdits(editId: Long, marker: String, url: String?) {
        for (other in elementEditsDao.getAllUnsynced()) {
            if (other.id == editId) continue
            val action = other.action as? UpdateElementTagsAction ?: continue
            if (action.changes.changes.none { it.valueBefore == marker }) continue
            // url null: the element won't have the tag at all (the photo was removed)
            val changes = action.changes.changes.mapNotNull { change ->
                when {
                    change.valueBefore != marker -> change
                    url == null && change is StringMapEntryModify -> StringMapEntryAdd(change.key, change.value)
                    url == null && change is StringMapEntryDelete -> null
                    change is StringMapEntryModify -> StringMapEntryModify(change.key, url!!, change.value)
                    change is StringMapEntryDelete -> StringMapEntryDelete(change.key, url!!)
                    else -> change
                }
            }
            if (changes.isEmpty()) continue // (the photo's own removal: leave it, it fails as a conflict)
            elementEditsDao.put(other.copy(action = action.copy(changes = StringMapChanges(changes))))
        }
    }

    private companion object {
        const val TAG = "PendingPhotoUploader"
        const val NEW_FEATURE_IMAGE_TAG_PREFIX = "ext:image_url"
        /** photos no edit needs are deleted only after this long, they may belong to an open form */
        const val ORPHAN_MIN_AGE = 24L * 60 * 60 * 1000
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

/** Whether [edit] has photos that are still to be uploaded */
fun hasPendingPhotos(edit: ElementEdit): Boolean = pendingMarkers(edit).isNotEmpty()

/** the pending photo markers [edit] sets */
private fun pendingMarkers(edit: ElementEdit): List<String> = when (val action = edit.action) {
    is UpdateElementTagsAction -> action.changes.changes.mapNotNull { it.newValue?.takeIf(::isPendingPhotoTagValue) }
    is CreateNodeAction -> action.tags.values.filter(::isPendingPhotoTagValue)
    else -> emptyList()
}

/** when a photo file of ours was taken ("long_form_photo_<ms>.jpg", see PhotoCapture), else null */
internal fun photoTimestamp(fileName: String): Long? =
    fileName.removePrefix("long_form_photo_").removeSuffix(".jpg")
        .takeIf { fileName.startsWith("long_form_photo_") && fileName.endsWith(".jpg") }
        ?.toLongOrNull()
