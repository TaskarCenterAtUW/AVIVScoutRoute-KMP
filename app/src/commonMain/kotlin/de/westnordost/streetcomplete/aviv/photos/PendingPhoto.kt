package de.westnordost.streetcomplete.aviv.photos

import de.westnordost.streetcomplete.aviv.workspace.Environment
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** URL of the (Panoramax) photo attached to an element */
const val STREET_IMAGES_TAG = "ext:street_images"
/** where the photo URL went before the switch from KartaView to Panoramax: still read, and
 *  removed along with the photo */
const val KARTAVIEW_URL_TAG = "ext:kartaview_url"

/** A photo taken with the camera, saved in the photos directory as [fileName] (a name, not a path:
 *  on iOS the app's directory path changes with app updates), not uploaded yet. [bearing] is the
 *  compass direction the camera faced (0-359, clockwise from true north, null if unknown),
 *  [capturedAt] when it was taken (epoch milliseconds). */
@Serializable
data class CapturedPhoto(
    val fileName: String,
    val bearing: Float? = null,
    val capturedAt: Long? = null,
)

/** A photo waiting to be uploaded with its edit, with the long-form question it was taken for. */
@Serializable
data class PendingPhoto(
    val photo: CapturedPhoto,
    val question: String? = null,
    val questId: Int? = null,
    /** for a photo of a new feature: the name of its preset (Panoramax semantic "feature_type") */
    val featureType: String? = null,
)

/* How a photo travels with its edit: the answer sets STREET_IMAGES_TAG to a marker
 * "aviv-pending-photo:{json}" (never sent to the server). Right before the edit is uploaded,
 * PendingPhotoUploader uploads the photo to Panoramax and replaces the marker with the picture URL.
 * (The old app kept a separate photos table keyed by edit id instead.) */
private const val PENDING_PHOTO_PREFIX = "aviv-pending-photo:"

private val json = Json { ignoreUnknownKeys = true }

fun PendingPhoto.toTagValue(): String = PENDING_PHOTO_PREFIX + json.encodeToString(this)

/** The pending photo encoded in this tag value, or null if it is not one */
fun parsePendingPhotoTagValue(value: String): PendingPhoto? {
    if (!value.startsWith(PENDING_PHOTO_PREFIX)) return null
    return try {
        json.decodeFromString<PendingPhoto>(value.removePrefix(PENDING_PHOTO_PREFIX))
    } catch (e: Exception) {
        null
    }
}

fun isPendingPhotoTagValue(value: String): Boolean = value.startsWith(PENDING_PHOTO_PREFIX)

/** The photo already attached to an element with [tags], if any: a URL, or (answered but not
 *  uploaded yet) a pending photo marker */
fun getAttachedPhoto(tags: Map<String, String>): String? =
    tags[STREET_IMAGES_TAG] ?: tags[KARTAVIEW_URL_TAG]

/** The URL to show the attached photo at [url] with in a small preview: for a picture of our
 *  Panoramax instances its thumbnail (~500px wide) instead of the HD image. Any other URL is
 *  returned as is. */
fun getPhotoPreviewUrl(url: String): String {
    val isPanoramaxHd = url.endsWith(PANORAMAX_HD_SUFFIX) &&
        Environment.entries.any { url.startsWith(it.panoramaxBaseUrl + "api/pictures/") }
    return if (isPanoramaxHd) url.removeSuffix(PANORAMAX_HD_SUFFIX) + "/thumb.jpg" else url
}

private const val PANORAMAX_HD_SUFFIX = "/hd.jpg"
