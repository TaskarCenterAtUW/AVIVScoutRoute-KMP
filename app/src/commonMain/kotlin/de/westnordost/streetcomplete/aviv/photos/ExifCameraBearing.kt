package de.westnordost.streetcomplete.aviv.photos

import de.westnordost.streetcomplete.data.osm.mapdata.LatLon

/* Like the old app on Android: if the camera app wrote the direction the camera faced into the
   photo (EXIF GPSImgDirection), that is used instead of our own compass reading. The camera app
   measured it at the moment of the shot, while our reading is taken only once control is back in
   the app. Few camera apps write it (some Samsung and Pixel ones do, with location tags on). */

/** The direction the camera faced, as the camera app wrote it into the EXIF data of the photo at
 *  [imagePath], in degrees clockwise from true north; null if there is none or the file can't be
 *  read. Must be read before the photo is scaled down: that drops the EXIF data. [position] is
 *  used to correct a direction relative to magnetic north to true north. */
expect fun readExifCameraBearing(imagePath: String, position: LatLon?): Float?

/** [direction] = EXIF GPSImgDirection (0-359.99), [reference] = GPSImgDirectionRef ("T" = true
 *  north, "M" = magnetic north). Magnetic directions are corrected by [magneticDeclination]; if
 *  that is unknown, the magnetic direction is used as it is (as the old app did: off by the
 *  declination, which is mostly a few degrees, is still better than the compass reading we would
 *  take a few seconds after the shot). */
internal fun exifDirectionToTrueNorth(
    direction: Double,
    reference: String?,
    magneticDeclination: () -> Float?,
): Float? {
    if (!direction.isFinite() || direction < 0.0 || direction > 360.0) return null
    val declination = if (reference.equals("M", ignoreCase = true)) magneticDeclination() ?: 0f else 0f
    return (direction.toFloat() + declination).mod(360f)
}
