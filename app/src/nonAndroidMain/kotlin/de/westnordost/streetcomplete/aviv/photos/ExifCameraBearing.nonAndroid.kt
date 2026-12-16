package de.westnordost.streetcomplete.aviv.photos

import de.westnordost.streetcomplete.data.osm.mapdata.LatLon

/** iOS: the camera (UIImagePickerController via FileKit) gives an image without location data,
 *  and FileKit writes it as a new JPEG: there is never a GPSImgDirection to read, so the compass
 *  reading (CameraBearingSensor) is used. Desktop has no camera. */
actual fun readExifCameraBearing(imagePath: String, position: LatLon?): Float? = null
