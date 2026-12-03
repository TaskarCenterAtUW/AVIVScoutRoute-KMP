package de.westnordost.streetcomplete.aviv.photos

import de.westnordost.streetcomplete.data.ConnectionException
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import de.westnordost.streetcomplete.data.osmnotes.PhotoServiceApiClient
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.readByteArray

/** A photo uploader that needs to know where and when the photos were taken */
interface PositionedPhotoUploader {
    /** Uploads the photos at [imagePaths], taken at [position] around [captureTime] (epoch
     *  milliseconds), and returns their URLs.
     *
     *  @throws ConnectionException if they could not be uploaded (the note is tried again later) */
    suspend fun upload(imagePaths: List<String>, position: LatLon, captureTime: Long): List<String>
}

/** Photos attached to notes go to Panoramax (as in the old app) instead of StreetComplete's photo
 *  service. Upstream's NoteEditsUploader calls [upload] with the note's position (see
 *  [PositionedPhotoUploader]) and puts the returned URLs into the note text. */
class PanoramaxNotePhotos(
    private val panoramaxApiClient: PanoramaxApiClient,
    private val fileSystem: FileSystem,
) : PhotoServiceApiClient, PositionedPhotoUploader {

    override suspend fun upload(imagePaths: List<String>, position: LatLon, captureTime: Long): List<String> {
        val existing = imagePaths.filter { fileSystem.exists(Path(it)) }
        val photos = existing.map { path ->
            // recorded by the note form when the photo was taken (see NotePhotoMetadata)
            val metadata = readNotePhotoMetadata(fileSystem, path)
            PanoramaxPhoto(
                image = fileSystem.source(Path(path)).buffered().use { it.readByteArray() },
                bearing = metadata?.bearing,
                captureTime = metadata?.capturedAt ?: captureTime,
                semantics = emptyMap(),
            )
        }
        if (photos.isEmpty()) return emptyList()
        try {
            val urls = panoramaxApiClient.upload(photos, position)
            // a retry finds the pictures on Panoramax already, with their direction
            existing.forEach { deleteNotePhotoMetadata(fileSystem, it) }
            return urls
        } catch (e: PanoramaxException) {
            // like a failure of StreetComplete's photo service: the note stays unsynced
            throw ConnectionException(e.message, e)
        }
    }

    /** Only reached without a position, which upstream's NoteEditsUploader never does */
    override suspend fun upload(imagePaths: List<String>): List<String> =
        throw UnsupportedOperationException("Panoramax needs the position of the photos")

    /** Panoramax pictures need no activation */
    override suspend fun activate(noteId: Long) {}
}
