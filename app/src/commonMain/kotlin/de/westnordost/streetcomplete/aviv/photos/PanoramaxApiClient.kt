package de.westnordost.streetcomplete.aviv.photos

import de.westnordost.streetcomplete.aviv.workspace.CurrentWorkspaceStore
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import de.westnordost.streetcomplete.util.ktx.nowAsEpochMilliseconds
import de.westnordost.streetcomplete.util.logs.Log
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt
import kotlin.time.Instant

/** A photo to upload: the JPEG [image], the compass [bearing] (0-359 clockwise from true north,
 *  null if unknown), when it was taken ([captureTime], epoch milliseconds) and semantic tags. */
class PanoramaxPhoto(
    val image: ByteArray,
    val bearing: Float?,
    val captureTime: Long,
    val semantics: Map<String, String>,
)

/** Uploads photos to the Panoramax instance of the current workspace's environment via the upload
 *  set API (https://docs.panoramax.fr/backend/api/api/): create an upload set, add the files,
 *  complete it. The server then processes (blurs) the pictures in the background.
 *  Ported from the old app's PanoramaxApiClient. */
class PanoramaxApiClient(
    private val httpClient: HttpClient,
    private val currentWorkspaceStore: CurrentWorkspaceStore,
    /** debug: fail every photo upload as if Panoramax could not be reached, see AvivPreferences */
    private val isSimulatingUnreachable: () -> Boolean = { false },
) {
    /** Uploads [photos] into one new upload set at [position] and returns the HD picture URL of
     *  each, in the same order. The URLs are known right away (they only depend on the picture id),
     *  but only answer with the image once the server processed the picture, usually within seconds.
     *
     *  Every picture gets the semantic tag [WORKSPACE_ID], plus its own semantics. Nothing
     *  identifying the user is sent: the pictures are public.
     *
     *  @throws PanoramaxException naming the step that failed */
    suspend fun upload(photos: List<PanoramaxPhoto>, position: LatLon): List<String> {
        if (isSimulatingUnreachable()) {
            throw PanoramaxException("Could not reach Panoramax (simulated, debug)", isUnreachable = true)
        }
        val workspace = currentWorkspaceStore.current
            ?: throw PanoramaxException("No workspace open, so no Panoramax instance to upload to")
        val baseUrl = workspace.environment.panoramaxBaseUrl
        val token = workspace.environment.panoramaxAccessToken
        val commonSemantics = mapOf(WORKSPACE_ID to workspace.id.toString())
        try {
            val uploadSetId = createUploadSet(baseUrl, token, photos.size)
            val pictureIds = photos.mapIndexed { index, photo ->
                uploadPhoto(baseUrl, token, uploadSetId, index + 1, photo, position, commonSemantics + photo.semantics)
            }
            completeUploadSet(baseUrl, token, uploadSetId)
            return pictureIds.map { "${baseUrl}api/pictures/$it/hd.jpg" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: PanoramaxException) {
            throw e
        } catch (e: Exception) {
            // not answering at all (no connection, DNS, timeout) or answering with something
            // unparseable: a photo upload failure like any error status
            throw PanoramaxException("Could not reach Panoramax: $e", isUnreachable = true)
        }
    }

    /** Adds [semantics] to the picture at [pictureUrl] (as returned by [upload]), e.g. the id of
     *  the node it shows once that node is uploaded. Returns false if [pictureUrl] isn't a picture
     *  of the current workspace's Panoramax instance: nothing to do then.
     *
     *  @throws PanoramaxException if it failed */
    suspend fun addSemantics(pictureUrl: String, semantics: Map<String, String>): Boolean {
        val environment = currentWorkspaceStore.current?.environment ?: return false
        val pictureId = getPictureId(environment.panoramaxBaseUrl, pictureUrl) ?: return false
        val response = try {
            httpClient.patch(environment.panoramaxBaseUrl + "api/pictures/$pictureId") {
                bearerAuth(environment.panoramaxAccessToken)
                setBody(TextContent(
                    json.encodeToString(PatchPictureRequest(semantics.map { (k, v) -> SemanticTag(k, v) })),
                    ContentType.Application.Json
                ))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw PanoramaxException("Could not reach Panoramax: $e", isUnreachable = true)
        }
        if (response.status != HttpStatusCode.OK) {
            throw PanoramaxException("Failed to add semantics to Panoramax picture $pictureId " + response.errorText())
        }
        Log.d(TAG, "Added semantics ${semantics.keys} to picture $pictureId")
        return true
    }

    private suspend fun createUploadSet(baseUrl: String, token: String, fileCount: Int): String {
        val response = httpClient.post(baseUrl + "api/upload_sets") {
            bearerAuth(token)
            setBody(TextContent(
                json.encodeToString(CreateUploadSetRequest(
                    title = "AVIV ScoutRoute ${Instant.fromEpochMilliseconds(nowAsEpochMilliseconds())}",
                    estimatedNbFiles = fileCount,
                )),
                ContentType.Application.Json
            ))
        }
        if (response.status != HttpStatusCode.OK) {
            throw PanoramaxException("Failed to create Panoramax upload set " + response.errorText())
        }
        val id = json.decodeFromString<UploadSet>(response.bodyAsText()).id
        Log.d(TAG, "Upload set created: $id")
        return id
    }

    private suspend fun uploadPhoto(
        baseUrl: String,
        token: String,
        uploadSetId: String,
        index: Int,
        photo: PanoramaxPhoto,
        position: LatLon,
        semantics: Map<String, String>,
    ): String {
        // the (rescaled) photos carry no position and time in their EXIF, so these are given as
        // overrides: Panoramax rejects pictures without. The heading only if known: 0 would claim
        // the photo faces north
        val heading = photo.bearing?.roundToInt()?.mod(360)
        val response = httpClient.post(baseUrl + "api/upload_sets/$uploadSetId/files") {
            bearerAuth(token)
            setBody(MultiPartFormDataContent(formData {
                append("override_latitude", position.latitude.toString())
                append("override_longitude", position.longitude.toString())
                append("override_capture_time", Instant.fromEpochMilliseconds(photo.captureTime).toString())
                if (heading != null) {
                    append("override_Exif.GPSInfo.GPSImgDirection", "$heading/1")
                    append("override_Exif.GPSInfo.GPSImgDirectionRef", "T")
                }
                if (semantics.isNotEmpty()) {
                    // must be a JSON part, see the API docs
                    append(
                        "semantics",
                        json.encodeToString(semantics.map { (k, v) -> SemanticTag(k, v) }),
                        Headers.build { append(HttpHeaders.ContentType, "application/json") }
                    )
                }
                append("file", photo.image, Headers.build {
                    append(HttpHeaders.ContentType, "image/jpeg")
                    append(HttpHeaders.ContentDisposition, "filename=\"asr-$index.jpg\"")
                })
            }))
        }
        if (response.status == HttpStatusCode.Conflict) {
            // the same picture was uploaded before, e.g. by an earlier try whose upload of the edit
            // or note itself failed: that picture is the one wanted, so use it
            val existing = existingPictureId(response.bodyAsText())
            if (existing != null) {
                Log.d(TAG, "Image $index was uploaded before as picture $existing")
                return existing
            }
        }
        if (response.status != HttpStatusCode.Accepted) {
            throw PanoramaxException("Failed to upload image to Panoramax " + response.errorText())
        }
        val file = json.decodeFromString<UploadSetFile>(response.bodyAsText())
        file.rejected?.let { throw PanoramaxException("Panoramax rejected the image (${it.reason}): ${it.message}") }
        val pictureId = file.pictureId
            ?: throw PanoramaxException("Panoramax did not return a picture id for the uploaded image")
        Log.d(TAG, "Image $index uploaded to upload set $uploadSetId as picture $pictureId")
        return pictureId
    }

    private suspend fun completeUploadSet(baseUrl: String, token: String, uploadSetId: String) {
        val response = httpClient.post(baseUrl + "api/upload_sets/$uploadSetId/complete") { bearerAuth(token) }
        if (response.status != HttpStatusCode.OK) {
            throw PanoramaxException("Failed to complete Panoramax upload set " + response.errorText())
        }
        Log.d(TAG, "Upload set $uploadSetId completed")
    }

    private suspend fun HttpResponse.errorText(): String =
        "$status: ${runCatching { bodyAsText().take(500) }.getOrDefault("")}"

    companion object {
        private const val TAG = "PanoramaxApiClient"
        private val json = Json { ignoreUnknownKeys = true }

        /** semantic tag keys put on the uploaded pictures */
        const val WORKSPACE_ID = "workspace_id"
        /** the OSM element the photo is of, e.g. "way/123" */
        const val ELEMENT_ID = "element_id"
        /** the long-form question the photo was taken for */
        const val QUESTION = "question"
        /** the quest_id of that long-form question */
        const val QUEST_ID = "quest_id"
        /** for a photo of a new feature: the name of its preset */
        const val FEATURE_TYPE = "feature_type"
        /** where the photo was taken in the app ([SOURCE_NEW_FEATURE]) */
        const val SOURCE = "source"
        const val SOURCE_NEW_FEATURE = "new_feature"
    }
}

/** The picture id from Panoramax' 409 answer to a picture that was uploaded before, e.g.
 *  `{"message":"The same picture has already been sent in a past upload","status_code":409,
 *  "upload_sets":[{"existing_item_id":"632c…","upload_set_id":"e48e…"}]}`, or null */
internal fun existingPictureId(conflictBody: String): String? = try {
    PanoramaxApiClientJson.decodeFromString<DuplicatePicture>(conflictBody)
        .uploadSets.firstNotNullOfOrNull { it.existingItemId }
} catch (e: IllegalArgumentException) {
    null
}

private val PanoramaxApiClientJson = Json { ignoreUnknownKeys = true }

@Serializable
private data class DuplicatePicture(@SerialName("upload_sets") val uploadSets: List<DuplicateIn> = emptyList())

@Serializable
private data class DuplicateIn(@SerialName("existing_item_id") val existingItemId: String? = null)

/** @property isUnreachable Panoramax didn't answer at all (no connection, timeout, ...) */
class PanoramaxException(message: String, val isUnreachable: Boolean = false) : RuntimeException(message)

/** Body of POST /api/upload_sets. The flags must always be sent (the server's defaults made it drop
 *  every photo after the first of an edit as a duplicate). */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
private data class CreateUploadSetRequest(
    val title: String,
    @SerialName("estimated_nb_files") val estimatedNbFiles: Int,
    @SerialName("no_split") @EncodeDefault val noSplit: Boolean = true,
    @SerialName("no_deduplication") @EncodeDefault val noDeduplication: Boolean = true,
)

@Serializable
private data class UploadSet(val id: String)

@Serializable
private data class UploadSetFile(
    @SerialName("picture_id") val pictureId: String? = null,
    val rejected: FileRejection? = null,
)

@Serializable
private data class FileRejection(val reason: String, val message: String? = null)

@Serializable
private data class SemanticTag(val key: String, val value: String)

@Serializable
private data class PatchPictureRequest(val semantics: List<SemanticTag>)

/** The id of the picture at [pictureUrl] if it is one of the Panoramax instance at [baseUrl] */
internal fun getPictureId(baseUrl: String, pictureUrl: String): String? {
    val prefix = baseUrl + "api/pictures/"
    if (!pictureUrl.startsWith(prefix)) return null
    return pictureUrl.removePrefix(prefix).substringBefore('/').takeIf { it.isNotEmpty() }
}
