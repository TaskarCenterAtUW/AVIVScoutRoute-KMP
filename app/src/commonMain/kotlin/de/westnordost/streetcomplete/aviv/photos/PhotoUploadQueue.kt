package de.westnordost.streetcomplete.aviv.photos

import de.westnordost.streetcomplete.aviv.photos.PhotoUploadFailuresTable.Columns.ATTEMPTS
import de.westnordost.streetcomplete.aviv.photos.PhotoUploadFailuresTable.Columns.EDIT_ID
import de.westnordost.streetcomplete.aviv.photos.PhotoUploadFailuresTable.NAME
import de.westnordost.streetcomplete.data.Database
import de.westnordost.streetcomplete.data.osm.edits.ElementEdit
import de.westnordost.streetcomplete.data.osm.mapdata.ElementKey
import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.atomicfu.locks.ReentrantLock
import kotlinx.atomicfu.locks.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What upstream's ElementEditsUploader asks so that an edit whose photo cannot be uploaded does
 *  not stop all the others (upstream's queue always takes the oldest unsynced edit). Like the old
 *  app: such an edit is skipped for the rest of the upload run (tried again on the next one), and
 *  after [STUCK_PHOTO_UPLOAD_ATTEMPTS] failures in a row the user is asked (see
 *  [StuckPhotoUploadsController]).
 *
 *  Unlike the old app, later edits that depend on a skipped one wait too: those of the same
 *  element (their changes are based on the skipped one's) and those that refer to an element
 *  created by a not yet uploaded edit (a negative id, which only becomes the real id when that
 *  edit is uploaded). */
interface PhotoUploadQueue {
    /** an upload run starts: nothing is skipped */
    fun onRunStarted()

    /** Whether [edit] has to wait in this run because of a skipped edit (or because Panoramax
     *  could not be reached and [edit] has photos). Then it is skipped, too. */
    fun mustWait(edit: ElementEdit): Boolean

    /** Uploading the photos of [edit] failed with [e]. Returns true if this was a photo upload
     *  failure: [edit] is then skipped for this run. Otherwise, [e] is for the caller. */
    fun onPhotoUploadFailed(edit: ElementEdit, e: Exception): Boolean

    /** SQL condition on upstream's edits table for the next edit of the queue (skipped excluded) */
    fun queueCondition(): String?
}

class PhotoUploadQueueImpl(
    private val failuresDao: PhotoUploadFailuresDao,
) : PhotoUploadQueue {
    // in memory, for one upload run only, as in the old app
    private val skippedEditIds = LinkedHashSet<Long>()
    private val skippedElementKeys = HashSet<ElementKey>()
    private var isPhotoServiceUnreachable = false

    private val _stuckCount = MutableStateFlow(failuresDao.getStuckCount())
    /** number of edits whose photos failed [STUCK_PHOTO_UPLOAD_ATTEMPTS] times in a row */
    val stuckCount: StateFlow<Int> = _stuckCount.asStateFlow()

    // the upload runs on another thread than e.g. the queue condition's reader
    private val lock = ReentrantLock()

    override fun onRunStarted() = lock.withLock {
        skippedEditIds.clear()
        skippedElementKeys.clear()
        isPhotoServiceUnreachable = false
    }

    override fun mustWait(edit: ElementEdit): Boolean = lock.withLock {
        val keys = edit.action.elementKeys
        val mustWait =
            // once Panoramax could not be reached, don't try every other photo too: each would
            // wait for its timeouts while holding the sync lock (as in the old app)
            (isPhotoServiceUnreachable && hasPendingPhotos(edit))
            || keys.any { it in skippedElementKeys }
            || (skippedEditIds.isNotEmpty() && keys.any { it.id < 0 })
        if (mustWait) skip(edit)
        mustWait
    }

    override fun onPhotoUploadFailed(edit: ElementEdit, e: Exception): Boolean = lock.withLock {
        if (e !is PanoramaxException) return@withLock false
        Log.w(TAG, "Photo of edit ${edit.id} could not be uploaded, trying again on the next sync: ${e.message}")
        skip(edit)
        if (e.isUnreachable) isPhotoServiceUnreachable = true
        failuresDao.increment(edit.id)
        updateCount()
        true
    }

    override fun queueCondition(): String? = lock.withLock {
        if (skippedEditIds.isEmpty()) null else "id NOT IN (${skippedEditIds.joinToString(",")})"
    }

    /** the photos of these edits uploaded, were removed or the edits are gone */
    fun forget(editIds: Collection<Long>) {
        if (failuresDao.delete(editIds) > 0) updateCount()
    }

    /** the user wants to keep trying: start counting anew */
    fun resetAttempts(editId: Long) {
        failuresDao.delete(listOf(editId))
        updateCount()
    }

    fun getStuckEditIds(): List<Long> = failuresDao.getStuckEditIds()

    private fun skip(edit: ElementEdit) {
        skippedEditIds += edit.id
        skippedElementKeys += edit.action.elementKeys
    }

    private fun updateCount() {
        _stuckCount.value = failuresDao.getStuckCount()
    }

    private companion object {
        const val TAG = "PhotoUploadQueue"
    }
}

/** consecutive Panoramax upload failures of the same edit before the user is asked (old app) */
const val STUCK_PHOTO_UPLOAD_ATTEMPTS = 3

object PhotoUploadFailuresTable {
    const val NAME = "aviv_photo_upload_failures"

    object Columns {
        const val EDIT_ID = "edit_id"
        const val ATTEMPTS = "attempts"
    }

    const val CREATE = """
        CREATE TABLE $NAME (
            ${Columns.EDIT_ID} INTEGER PRIMARY KEY,
            ${Columns.ATTEMPTS} int NOT NULL
        );
    """
}

/** Failed photo uploads in a row per edit; kept across app starts, so that "3 times" counts
 *  syncs, not app starts */
class PhotoUploadFailuresDao(private val db: Database) {
    fun increment(editId: Long) {
        db.exec(
            "INSERT INTO $NAME ($EDIT_ID, $ATTEMPTS) VALUES (?, 1) " +
            "ON CONFLICT($EDIT_ID) DO UPDATE SET $ATTEMPTS = $ATTEMPTS + 1",
            arrayOf(editId)
        )
    }

    fun getAttempts(editId: Long): Int =
        db.queryOne(NAME, arrayOf(ATTEMPTS), "$EDIT_ID = $editId") { it.getInt(ATTEMPTS) } ?: 0

    fun getStuckCount(): Int = getStuckEditIds().size

    fun getStuckEditIds(): List<Long> =
        db.query(NAME, arrayOf(EDIT_ID), "$ATTEMPTS >= $STUCK_PHOTO_UPLOAD_ATTEMPTS", orderBy = EDIT_ID) {
            it.getLong(EDIT_ID)
        }

    fun delete(editIds: Collection<Long>): Int {
        if (editIds.isEmpty()) return 0
        return db.delete(NAME, "$EDIT_ID IN (${editIds.joinToString(",")})")
    }
}
