package de.westnordost.streetcomplete.aviv.photos

import androidx.exifinterface.media.ExifInterface
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import de.westnordost.streetcomplete.util.logs.Log

actual fun readExifCameraBearing(imagePath: String, position: LatLon?): Float? = try {
    val exif = ExifInterface(imagePath)
    exifDirectionToTrueNorth(
        direction = exif.getAttributeDouble(ExifInterface.TAG_GPS_IMG_DIRECTION, Double.NaN),
        reference = exif.getAttribute(ExifInterface.TAG_GPS_IMG_DIRECTION_REF),
        magneticDeclination = { position?.let(::magneticDeclinationAt) },
    )
} catch (e: Exception) {
    // not a JPEG ExifInterface can read, or the file is gone: use the compass
    Log.w("ExifCameraBearing", "Could not read the EXIF data of a photo: ${e.message}")
    null
}
