package de.westnordost.streetcomplete.aviv.photos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import de.westnordost.streetcomplete.aviv.AvivFeatures
import de.westnordost.streetcomplete.data.preferences.Preferences
import de.westnordost.streetcomplete.util.ktx.nowAsEpochMilliseconds
import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.readString
import kotlinx.io.writeString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.koin.compose.koinInject

/* Upstream's note form keeps only the paths of its photos. Where the camera pointed and when the
   photo was taken are kept next to the photo in "<photo>.aviv.json", read when the note's photos
   are uploaded to Panoramax (PanoramaxNotePhotos). */

/** Where the camera pointed when a note photo was taken ([bearing], clockwise from true north, null
 *  if unknown) and when ([capturedAt], epoch milliseconds) */
@Serializable
data class NotePhotoMetadata(val bearing: Float? = null, val capturedAt: Long? = null)

private val json = Json { ignoreUnknownKeys = true }

private fun metadataPath(imagePath: String) = Path("$imagePath.aviv.json")

/** Records the camera direction and the time of note photos. Does nothing where AVIV's features
 *  are off (upstream builds). */
class NotePhotoMetadataRecorder internal constructor(
    private val bearingSensor: CameraBearingSensor,
    private val fileSystem: FileSystem,
    private val preferences: Preferences,
) {
    private val isEnabled get() = AvivFeatures.hideUpstreamFeatures

    /** Call right before the camera opens, see [CameraBearingSensor.onCameraOpening] */
    fun onCameraOpening() {
        if (isEnabled) bearingSensor.onCameraOpening()
    }

    /** Call when the camera was closed without a photo */
    fun onCameraCancelled() {
        if (isEnabled) bearingSensor.onCameraCancelled()
    }

    /** Call right after a note photo was taken, before it is scaled down: records the camera
     *  direction (from the photo's EXIF data if the camera app wrote it, else the compass) and the
     *  time for the photo at the given path. Never throws. */
    suspend fun record(imagePath: String) {
        if (!isEnabled) return
        val capturedAt = nowAsEpochMilliseconds()
        try {
            // the map position is close enough to correct magnetic to true north. The note form
            // calls this before it scales the photo down, so the EXIF data is still there
            val position = preferences.mapPosition
            val exifBearing = readExifCameraBearing(imagePath, position)
            // the sensor is not needed then: end what onCameraOpening started
            if (exifBearing != null) bearingSensor.onCameraCancelled()
            val bearing = exifBearing ?: bearingSensor.awaitBearing(position)
            fileSystem.sink(metadataPath(imagePath)).buffered().use {
                it.writeString(json.encodeToString(NotePhotoMetadata(bearing, capturedAt)))
            }
        } catch (e: Exception) {
            bearingSensor.onCameraCancelled()
            Log.w(TAG, "Could not record the camera direction of a note photo", e)
        }
    }
}

@Composable
fun rememberNotePhotoMetadataRecorder(): NotePhotoMetadataRecorder {
    val bearingSensor = rememberCameraBearingSensor()
    val fileSystem: FileSystem = koinInject()
    val preferences: Preferences = koinInject()
    return remember(bearingSensor) { NotePhotoMetadataRecorder(bearingSensor, fileSystem, preferences) }
}

/** The recorded metadata of the note photo at [imagePath], or null if there is none */
fun readNotePhotoMetadata(fileSystem: FileSystem, imagePath: String): NotePhotoMetadata? = try {
    val path = metadataPath(imagePath)
    if (!fileSystem.exists(path)) null
    else json.decodeFromString<NotePhotoMetadata>(fileSystem.source(path).buffered().use { it.readString() })
} catch (e: Exception) {
    null
}

fun deleteNotePhotoMetadata(fileSystem: FileSystem, imagePath: String) {
    fileSystem.delete(metadataPath(imagePath), mustExist = false)
}

private const val TAG = "NotePhotoMetadata"
