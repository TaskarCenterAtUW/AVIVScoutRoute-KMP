package de.westnordost.streetcomplete.aviv.longform

/** The camera that measures a sidewalk for an `AutoCapture` long-form question (iOS: the
 *  PointNMap SDK, see iosApp/iosApp/PointNMapAutoCaptureLauncher.swift).
 *
 *  PointNMap is a Swift SDK, which Kotlin can't call. So the iOS app implements this interface in
 *  Swift and hands it over at startup (`initKoin(autoCaptureLauncher:)`). Android and desktop
 *  have none, so AutoCapture questions are not shown there (like on iPhones without LiDAR). */
interface AutoCaptureLauncher {
    /** Whether this device can measure at all (iOS: it has a LiDAR sensor). */
    val isSupported: Boolean

    /** Opens the camera. [attributes] maps PointNMap attribute keys (e.g. "ac_width") to the OSM
     *  tags to write (e.g. "width"), as in the question's `auto_capture_attributes`.
     *
     *  Calls exactly one of the callbacks, on the main thread:
     *  [onResult] with OSM tag → measured value of one capture, or null if the camera was closed
     *  without capturing; or [onError] with a message for the user. */
    fun capture(
        attributes: Map<String, String>,
        onResult: (Map<String, String>?) -> Unit,
        onError: (String) -> Unit,
    )
}

/** Set once by the iOS app at startup (see iosMain's initKoin), null on the other platforms. */
var autoCaptureLauncher: AutoCaptureLauncher? = null
    internal set

/** Whether AutoCapture questions are shown and count as unanswered on this device. */
val isAutoCaptureSupported: Boolean get() = autoCaptureLauncher?.isSupported == true

/* One capture is stored in [LongFormAnswers] as one string "tag=value|tag=value" (tags sorted),
 * so an AutoCapture question's answer is the list of its captures. Same format as the iOS app's
 * capture blocks. */

internal fun encodeCapture(tags: Map<String, String>): String =
    tags.entries.sortedBy { it.key }.joinToString("|") { "${it.key}=${it.value}" }

internal fun decodeCapture(capture: String): Map<String, String> =
    capture.split("|").mapNotNull { pair ->
        val i = pair.indexOf('=')
        if (i <= 0) null else pair.substring(0, i).trim() to pair.substring(i + 1).trim()
    }.toMap()

/** Whether the user skipped ("yes") or used ("no") AutoCapture, same tag as the iOS app. */
internal const val AUTO_CAPTURE_IGNORED_TAG = "ext:autoCapture:ignored"
