package de.westnordost.streetcomplete.aviv.photos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import de.westnordost.streetcomplete.ui.util.photo.rememberTakePhotoLauncher
import de.westnordost.streetcomplete.util.ktx.nowAsEpochMilliseconds
import de.westnordost.streetcomplete.util.logs.Log
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.compressImage
import io.github.vinceglb.filekit.write
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import org.koin.compose.koinInject
import org.koin.core.qualifier.named

/* Long form photos go to Panoramax, often over a weak mobile connection while surveying. Like the
   old app: at most 1600px on each side, JPEG quality 60 (~360 KB for a street photo). */
private const val PHOTO_MAX_SIZE = 1600
private const val PHOTO_QUALITY = 60

private const val TAG = "PhotoCapture"

/** The direction the back camera faces, see the platform implementations */
interface CameraBearingSensor {
    /** Call right before the camera opens. Where the platform can tell when the shutter is pressed
     *  (iOS), the direction is tracked while the camera is open and the one at the shutter press is
     *  kept for [awaitBearing]: not the one after the user confirmed the photo and lowered the
     *  device. */
    fun onCameraOpening() {}

    /** Call when the camera was closed without a photo: stops what [onCameraOpening] started */
    fun onCameraCancelled() {}

    /** Returns the direction the back camera faced when the shutter was pressed, if known (see
     *  [onCameraOpening]), else waits shortly for a fresh reading. In degrees clockwise from true
     *  north, or null if unknown (no sensor, no reading in time, the camera pointing (almost)
     *  straight up or down). [position] is used to correct magnetic north to true north. Also ends
     *  what [onCameraOpening] started. */
    suspend fun awaitBearing(position: LatLon?): Float?
}

@Composable
expect fun rememberCameraBearingSensor(): CameraBearingSensor

/** Returns a function that opens the camera. Once a photo is taken, it is scaled down, and the
 *  time and the direction of the camera are recorded; then [onCaptured] is called with it.
 *
 *  The direction is the one the camera app wrote into the photo's EXIF data, if any (like the old
 *  app on Android, see [readExifCameraBearing]), else where the back camera pointed when the
 *  shutter was pressed (iOS, like GoInfoGame-iOS) or right after the shot (Android: the user is
 *  usually still aiming then), see [CameraBearingSensor].
 *
 *  @param position where the photo is taken (roughly), to correct magnetic to true north */
@Composable
fun rememberPhotoCapture(
    position: LatLon,
    onCaptured: (CapturedPhoto) -> Unit,
): () -> Unit {
    val photosDir: Path = koinInject(named("avivPhotosDir"))
    val fileSystem: FileSystem = koinInject()
    val bearingSensor = rememberCameraBearingSensor()
    val scope = rememberCoroutineScope()
    // saved: the app may be killed while the camera app is open
    var pendingFileName by rememberSaveable { mutableStateOf<String?>(null) }

    val launcher = rememberTakePhotoLauncher { result ->
        val fileName = pendingFileName
        if (fileName == null) {
            bearingSensor.onCameraCancelled()
            return@rememberTakePhotoLauncher
        }
        pendingFileName = null
        val path = Path(photosDir, fileName)
        if (result == null) {
            bearingSensor.onCameraCancelled()
            fileSystem.delete(path, mustExist = false)
            return@rememberTakePhotoLauncher
        }
        // control only comes back once the photo is taken, so this is when it was taken
        val capturedAt = nowAsEpochMilliseconds()
        scope.launch {
            val sensorBearing = async { bearingSensor.awaitBearing(position) }
            val exifBearing = try {
                // decoding, scaling and re-encoding the full camera photo takes long enough to
                // freeze the UI visibly when done on the main thread
                withContext(Dispatchers.IO) {
                    // before scaling down: the scaled photo has no EXIF data anymore
                    val exifBearing = readExifCameraBearing(path.toString(), position)
                    val file = PlatformFile(path)
                    file.write(
                        FileKit.compressImage(
                            file = file,
                            quality = PHOTO_QUALITY,
                            maxWidth = PHOTO_MAX_SIZE,
                            maxHeight = PHOTO_MAX_SIZE,
                        )
                    )
                    exifBearing
                }
            } catch (e: CancellationException) {
                // the form was closed meanwhile: nobody takes ownership of the file
                fileSystem.delete(path, mustExist = false)
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Unable to process photo", e)
                sensorBearing.cancel()
                fileSystem.delete(path, mustExist = false)
                return@launch
            }
            val bearing = exifBearing?.also { sensorBearing.cancel() } ?: sensorBearing.await()
            onCaptured(CapturedPhoto(fileName, bearing, capturedAt))
        }
    }

    return {
        fileSystem.createDirectories(photosDir)
        val fileName = "long_form_photo_${nowAsEpochMilliseconds()}.jpg"
        pendingFileName = fileName
        bearingSensor.onCameraOpening()
        launcher(PlatformFile(Path(photosDir, fileName)))
    }
}
